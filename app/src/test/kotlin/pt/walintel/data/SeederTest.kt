package pt.walintel.data

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.rules.PRIORITY_DEFAULT
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.defaultCategories
import pt.walintel.core.rules.defaultRules
import pt.walintel.core.text.normalize
import pt.walintel.data.db.WalIntelDatabase
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SeederTest {
    private lateinit var db: WalIntelDatabase
    private lateinit var seeder: DatabaseSeeder
    private val marker = MemorySeedMarker()

    @Before
    fun setUp() {
        db = TestDatabase.create()
        seeder = testSeeder(db, marker)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun seedsCategoriesAndRules() = runTest {
        seeder.seedIfEmpty()
        val cats = CategoryRepository(db).observeAll().first()
        assertEquals(defaultCategories.map { it.name }, cats.map { it.name })
        assertEquals(defaultCategories.indices.toList(), cats.map { it.sortOrder })
        assertEquals(defaultCategories.map { it.type }, cats.map { it.type })
        assertEquals(defaultCategories.map { it.isBetting }, cats.map { it.isBetting })

        val rules = RuleRepository(db, TestClock).observeAll().first()
        assertEquals(defaultRules.size, rules.size)
        assertTrue(rules.all { it.rule.origin == RuleOrigin.DEFAULT })
        assertTrue(rules.all { it.rule.field == RuleField.MERCHANT })
        assertTrue(rules.all { it.rule.priority == PRIORITY_DEFAULT })
        val byKey = defaultCategories.associate { it.key to it.name }
        val expected = defaultRules.map { Triple(normalize(it.text), it.kind, byKey.getValue(it.categoryKey)) }.toSet()
        assertEquals(expected, rules.map { Triple(it.rule.text, it.rule.kind, it.category.name) }.toSet())
    }

    @Test
    fun seedingTwiceGivesSameCounts() = runTest {
        seeder.seedIfEmpty()
        seeder.seedIfEmpty()
        assertEquals(defaultCategories.size, db.categoryDao().count())
        assertEquals(defaultRules.size, db.ruleDao().count())
    }

    @Test
    fun concurrentSeedingSeedsOnce() = runTest {
        listOf(
            async(Dispatchers.IO) { seeder.seedIfEmpty() },
            async(Dispatchers.IO) { seeder.seedIfEmpty() },
        ).awaitAll()
        assertEquals(defaultCategories.size, db.categoryDao().count())
        assertEquals(defaultRules.size, db.ruleDao().count())
    }

    @Test
    fun doesNothingWhenCategoriesExist() = runTest {
        db.categoryDao().insert(testCategory("Minha"))
        seeder.seedIfEmpty()
        assertEquals(1, db.categoryDao().count())
        assertEquals(0, db.ruleDao().count())
    }

    private fun deleteAllCategories() {
        db.openHelper.writableDatabase.execSQL("DELETE FROM rules")
        db.openHelper.writableDatabase.execSQL("DELETE FROM categories")
    }

    @Test
    fun deletingEveryCategoryDoesNotBringTheDefaultsBack() = runTest {
        seeder.seedIfEmpty()
        assertTrue(marker.seeded)
        deleteAllCategories()

        seeder.seedIfEmpty()
        // The next start of the app: a new seeder on the same install.
        testSeeder(db, marker).seedIfEmpty()
        testSeeder(db, marker).awaitSeeded()

        assertEquals(0, db.categoryDao().count())
        assertEquals(0, db.ruleDao().count())
    }

    @Test
    fun anInstallThatAlreadyHasCategoriesCountsAsSeeded() = runTest {
        // From before the marker existed: categories, but no marker.
        db.categoryDao().insert(testCategory("Minha"))
        seeder.seedIfEmpty()
        assertTrue(marker.seeded)

        db.openHelper.writableDatabase.execSQL("DELETE FROM categories")
        testSeeder(db, marker).seedIfEmpty()
        assertEquals(0, db.categoryDao().count())
    }

    @Test
    fun rulesAreDatedByTheClock() = runTest {
        val clock = Clock.fixed(Instant.parse("2026-11-15T08:00:00Z"), ZoneOffset.UTC)
        testSeeder(db, clock = clock).seedIfEmpty()
        assertTrue(db.ruleDao().getAll().all { it.createdAt == clock.millis() })
    }
}
