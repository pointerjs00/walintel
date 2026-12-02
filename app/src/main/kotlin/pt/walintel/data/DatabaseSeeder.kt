package pt.walintel.data

import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.core.rules.PRIORITY_DEFAULT
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.defaultCategories
import pt.walintel.core.rules.defaultRules
import pt.walintel.core.text.normalize
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.WalIntelDatabase
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Remembers that the defaults were created once, so they never come back on their own. */
interface SeedMarker {
    suspend fun isSeeded(): Boolean

    suspend fun markSeeded()
}

@Singleton
class DatabaseSeeder @Inject constructor(
    private val db: WalIntelDatabase,
    private val marker: SeedMarker,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    @Volatile private var done = false

    /**
     * Creates the default categories and rules once in the app's life: only on a database that
     * was never seeded and has no categories. A user who later deletes every category does not
     * get them back. A database that already has categories (e.g. from before the marker
     * existed) counts as seeded. Calls are serialized, so concurrent calls seed only once.
     */
    suspend fun seedIfEmpty() {
        if (done) return
        mutex.withLock {
            if (done) return
            if (!marker.isSeeded()) {
                seedWhenNoCategories()
                marker.markSeeded()
            }
            done = true
        }
    }

    /**
     * Returns once the defaults exist: waits for the start-up seeding if it is running, or seeds
     * now if it has not run (or failed). Call it before reading the rules.
     */
    suspend fun awaitSeeded() = seedIfEmpty()

    /** The check and the inserts share one write transaction. */
    private suspend fun seedWhenNoCategories() = db.withTransaction {
        val categories = db.categoryDao()
        if (categories.count() > 0) return@withTransaction
        val ids = categories.insertAll(
            defaultCategories.mapIndexed { index, c ->
                CategoryEntity(
                    name = c.name,
                    icon = c.icon,
                    colorIndex = c.colorIndex,
                    type = c.type,
                    sortOrder = index,
                    isBetting = c.isBetting,
                )
            },
        )
        val idByKey = defaultCategories.map { it.key }.zip(ids).toMap()
        val now = clock.millis()
        db.ruleDao().insertAll(
            defaultRules.map { r ->
                RuleEntity(
                    text = normalize(r.text),
                    field = RuleField.MERCHANT,
                    kind = r.kind,
                    categoryId = idByKey.getValue(r.categoryKey),
                    priority = PRIORITY_DEFAULT,
                    origin = RuleOrigin.DEFAULT,
                    createdAt = now,
                )
            },
        )
    }
}
