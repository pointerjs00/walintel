package pt.walintel.wishlist

import kotlinx.coroutines.delay
import java.time.Duration

/**
 * When the screens re-sync on their own: every [every] while a shown product is still being
 * looked for in other stores, or for [afterKick] after the server accepted an add or a refresh
 * ([kick]); never for more than [limit] since the screen started or the last kick.
 * [now] is epoch millis.
 */
class SyncPolling(
    private val now: () -> Long,
    private val every: Duration = Duration.ofSeconds(5),
    private val afterKick: Duration = Duration.ofSeconds(60),
    private val limit: Duration = Duration.ofMinutes(3),
) {
    @Volatile
    private var kickedAt: Long? = null

    /** The server answered 202 to an add or a refresh: its work shows up over the next minute. */
    fun kick() {
        kickedAt = now()
    }

    /**
     * Calls [sync] every [every] while [running] says a shown product is being looked for (or a
     * kick is recent), within the limits above. Returns only when cancelled; the screen runs it
     * while it is started.
     */
    suspend fun run(running: () -> Boolean, sync: suspend () -> Unit) {
        var since = now()
        while (true) {
            delay(every.toMillis())
            val t = now()
            val kick = kickedAt
            if (kick != null && kick > since) since = kick
            if (shouldSync(t, since, kick, running())) sync()
        }
    }

    /** Pure rule: within [limit] of [since], and a product running or a kick within [afterKick]. */
    internal fun shouldSync(now: Long, since: Long, kickedAt: Long?, running: Boolean): Boolean =
        now - since < limit.toMillis() && (running || (kickedAt != null && now - kickedAt < afterKick.toMillis()))
}
