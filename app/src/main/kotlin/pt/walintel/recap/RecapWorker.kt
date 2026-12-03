package pt.walintel.recap

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pt.walintel.analysis.toMovement
import pt.walintel.analysis.toMovements
import pt.walintel.core.analysis.lastCoveredDate
import pt.walintel.core.analysis.monthRecap
import pt.walintel.data.CategoryRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TransactionRepository
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** The daily and the immediate check may run together: one at a time, so only one notifies. */
private val checking = Mutex()

/** The recap only goes out in the first days of the month. */
private const val LAST_RECAP_DAY = 3

/**
 * The daily check for the month recap (scheduled by [RecapScheduler]). On days 1 to 3 it notifies
 * last month's recap, at most once per month. Without anything to sum up, or while notifications
 * are not allowed, it leaves the month for the next check.
 *
 * It never fails: an error is logged and, since the month was not recorded, the next day's check
 * tries again.
 */
@HiltWorker
class RecapWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val transactions: TransactionRepository,
    private val categories: CategoryRepository,
    private val notifier: RecapNotifier,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            checking.withLock { notifyOnce() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Month recap failed", e)
        }
        return Result.success()
    }

    private suspend fun notifyOnce() {
        val today = LocalDate.now(clock)
        if (today.dayOfMonth > LAST_RECAP_DAY || !notifier.canNotify()) return
        val month = YearMonth.from(today).minusMonths(1)
        // Read strictly: an unreadable file must not look like "never notified".
        val status = settings.readRecapStatus()
        if (!status.enabled || status.lastMonth == month) return

        val all = transactions.observeAll().first()
        if (all.isEmpty()) return
        val byId = categories.observeAll(includeArchived = true).first().associateBy { it.id }
        val coverage = all.map { it.toMovement(byId) }
        // Up to date as far as the checking account is: a later card import does not close the month.
        val recap = monthRecap(all.toMovements(byId), month, lastCoveredDate(coverage), coverage)
        // Nothing dated that month, and not for lack of an import: there is nothing to sum up.
        if (!recap.needsImport && all.none { YearMonth.from(it.bookingDate) == month }) return

        // Recorded first, so a write that fails can never lead to a second notification; undone
        // if the notification itself fails. Stopping the work meanwhile does not split the two.
        withContext(NonCancellable) {
            settings.setLastRecapMonth(month)
            try {
                notifier.notify(recap, byId)
            } catch (e: Exception) {
                settings.setLastRecapMonth(status.lastMonth)
                throw e
            }
        }
    }
}
