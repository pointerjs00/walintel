package pt.walintel.wishlist

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.data.SettingsRepository
import java.time.Clock

/** The hourly and the on-demand sync may run together: one at a time, so events notify once. */
private val syncing = Mutex()

/** The server sends at most this many events per request, oldest first. */
private const val PAGE_SIZE = 500

/** Pages read per run, so a runaway never spins; the rest waits for the next run. */
private const val MAX_PAGES = 20

/** The phone-read reminder repeats more than this long after the last one. */
private const val REMINDER_GAP_MS = 24L * 60 * 60 * 1000

/**
 * Syncs the wishlist from the user's server, then notices what happened since the last cursor:
 * one notification per event. The first time (no cursor) it only jumps the cursor to the last
 * event, so old events never notify. Without notification permission the cursor still advances.
 *
 * An unreachable server retries; a wrong code or version, or any other answer, does not (the UI
 * shows it), and never touches the cursor.
 */
@HiltWorker
class WishlistSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: WishlistRepository,
    private val settings: SettingsRepository,
    private val notifier: WishlistNotifier,
    private val clock: Clock,
    private val purchaseLinker: PurchaseLinker,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (settings.wishlistServer.first() == null) return Result.success()
        return try {
            syncing.withLock { syncAndNotify() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Wishlist sync failed", e)
            Result.success()
        }
    }

    private suspend fun syncAndNotify(): Result {
        repository.sync().exceptionOrNull()?.let { return outcome(it) }
        remindPhoneDue()
        val stored = settings.wishlistEventCursor.first()
        val names = repository.state.first().products.associate { it.id to it.name }
        val canNotify = stored != null && notifier.canNotify()
        var since = stored
        var newest = stored
        repeat(MAX_PAGES) {
            val page = repository.events(since).getOrElse { return outcome(it) }
            val fresh = page.filter { since == null || it.id > since!! }.sortedBy { it.id }
            if (stored != null && fresh.isNotEmpty()) {
                if (canNotify) {
                    for (event in fresh) {
                        try {
                            notifier.notify(event, event.productId?.let(names::get), clock.zone)
                        } catch (e: Exception) {
                            Log.e("WalIntel", "Wishlist notice failed", e)
                        }
                    }
                }
                // After each page, so a later failure never replays what was already said.
                settings.setWishlistEventCursor(fresh.last().id)
            }
            fresh.lastOrNull()?.let { newest = it.id; since = it.id }
            if (page.size < PAGE_SIZE) return finish(stored, newest)
        }
        return finish(stored, newest)
    }

    /** At most one reminder a day, and only while something is due and the switch is on. */
    private suspend fun remindPhoneDue() {
        try {
            if (!settings.wishlistPhoneReminder.first()) return
            val due = repository.phoneTargets(emptyList()).size
            if (due < 1) return
            val now = clock.millis()
            val last = settings.wishlistPhoneRemindedAt.first()
            if (last != null && now - last <= REMINDER_GAP_MS) return
            if (!notifier.canNotify()) return
            if (notifier.notifyPhoneDue(due)) settings.setWishlistPhoneRemindedAt(now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Phone reminder failed", e)
        }
    }

    /** First run: only now, once the last event is known, the cursor jumps there (0 when there are none). */
    private suspend fun finish(stored: Long?, newest: Long?): Result {
        if (stored == null) settings.setWishlistEventCursor(newest ?: 0L)
        linkPurchases()
        return Result.success()
    }

    /** A product marked as bought elsewhere may already have its debit; a failure never fails the sync. */
    private suspend fun linkPurchases() {
        try {
            purchaseLinker.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Purchase linking failed", e)
        }
    }

    private fun outcome(error: Throwable): Result =
        if (error is ApiError.Unreachable) Result.retry() else Result.success()
}
