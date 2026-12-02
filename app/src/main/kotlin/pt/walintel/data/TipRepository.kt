package pt.walintel.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pt.walintel.data.db.DismissedTipDao
import pt.walintel.data.db.DismissedTipEntity
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** The tips the user dismissed, by their stable keys. */
@Singleton
class TipRepository @Inject constructor(
    private val dao: DismissedTipDao,
    private val clock: Clock,
) {
    fun observeDismissed(): Flow<Set<String>> = dao.observeAll().map { tips -> tips.mapTo(HashSet()) { it.key } }

    /** Dismisses tip [key] now (per the injected [Clock]). */
    suspend fun dismiss(key: String) = dao.upsert(DismissedTipEntity(key, clock.millis()))

    /** How many tips are dismissed. The recap's card is stored with them but is not a tip. */
    fun observeDismissedCount(): Flow<Int> = observeDismissed().map { keys -> keys.count { it != RECAP_CARD_KEY } }

    /**
     * Brings every dismissed tip back. The recap's permission card stays away: it is not a tip,
     * the user said no to it, and the recap can be turned on in Definições.
     */
    suspend fun resetAll() = dao.deleteAllExcept(RECAP_CARD_KEY)

    companion object {
        /** The key the recap's dismissed permission card is stored under, next to the tips'. */
        const val RECAP_CARD_KEY = "recap-permission"
    }
}
