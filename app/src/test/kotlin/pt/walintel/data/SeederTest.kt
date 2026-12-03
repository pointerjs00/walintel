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
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.MEAL_ALLOWANCE_KEY
import pt.walintel.core.rules.PRIORITY_DEFAULT
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.defaultCategories
import pt.walintel.core.rules.defaultRules
import pt.walintel.core.text.normalize
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.WalIntelDatabase
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun whenCategoriesExistOnlyTheMealAllowanceIsAdded() = runTest {
        db.categoryDao().insert(testCategory("Minha"))
        seeder.seedIfEmpty()
        assertEquals(listOf("Minha", "Subsídio de refeição"), db.categoryDao().observeAll(true).first().map { it.name })
        assertEquals(0, db.ruleDao().count())
    }

    /** A 0.2.x install: seeded before the meal allowance existed. */
    private suspend fun seedAsBeforeTheMealAllowance() {
        defaultCategories.filter { it.key != MEAL_ALLOWANCE_KEY }.forEachIndexed { i, c ->
            db.categoryDao().insert(
                CategoryEntity(name = c.name, icon = c.icon, colorIndex = c.colorIndex, type = c.type, sortOrder = i),
            )
        }
        marker.seeded = true
    }

    @Test
    fun seederAddsMealAllowanceToExistingInstall() = runTest {
        seedAsBeforeTheMealAllowance()
        val before = db.categoryDao().count()

        seeder.seedIfEmpty()

        val all = db.categoryDao().observeAll(true).first()
        assertEquals(before + 1, all.size)
        val subsidy = all.single { it.key == MEAL_ALLOWANCE_KEY }
        assertEquals("Subsídio de refeição", subsidy.name)
        assertEquals(CategoryType.INCOME, subsidy.type)
        assertEquals("restaurant", subsidy.icon)
        assertEquals(all.maxOf { it.sortOrder }, subsidy.sortOrder)
        assertEquals(1, all.count { it.sortOrder == subsidy.sortOrder })
        assertEquals(0, db.ruleDao().count())

        // Idempotent: the next start of the app adds nothing.
        testSeeder(db, marker).seedIfEmpty()
        assertEquals(before + 1, db.categoryDao().count())
    }

    @Test
    fun aDeletedMealAllowanceDoesNotComeBack() = runTest {
        seedAsBeforeTheMealAllowance()
        seeder.seedIfEmpty()
        val subsidy = db.categoryDao().observeAll(true).first().single { it.key == MEAL_ALLOWANCE_KEY }
        db.categoryDao().delete(subsidy.id)

        testSeeder(db, marker).seedIfEmpty()
        assertTrue(db.categoryDao().observeAll(true).first().none { it.key == MEAL_ALLOWANCE_KEY })
    }

    @Test
    fun aSameNamedCategoryOfTheUserBecomesTheMealAllowance() = runTest {
        seedAsBeforeTheMealAllowance()
        val own = db.categoryDao().insert(testCategory("subsídio de refeição", sortOrder = 99).copy(type = CategoryType.INCOME))
        val before = db.categoryDao().count()

        seeder.seedIfEmpty()

        assertEquals(before, db.categoryDao().count())
        assertEquals(own, db.categoryDao().observeAll(true).first().single { it.key == MEAL_ALLOWANCE_KEY }.id)
    }

    @Test
    fun aSameNamedExpenseOrArchivedCategoryIsNotAdopted() = runTest {
        seedAsBeforeTheMealAllowance()
        val expense = db.categoryDao().insert(testCategory("Subsídio de refeição", sortOrder = 98))
        val archived = db.categoryDao().insert(
            testCategory("Subsídio de refeição", sortOrder = 99).copy(type = CategoryType.INCOME, archived = true),
        )
        val before = db.categoryDao().count()

        seeder.seedIfEmpty()

        val all = db.categoryDao().observeAll(true).first()
        assertEquals(before + 1, all.size)
        val subsidy = all.single { it.key == MEAL_ALLOWANCE_KEY }
        assertTrue(subsidy.id != expense && subsidy.id != archived)
        assertEquals(CategoryType.INCOME, subsidy.type)
        assertFalse(subsidy.archived)
    }

    @Test
    fun aNewInstallGetsEveryDefaultWithItsKey() = runTest {
        seeder.seedIfEmpty()
        assertEquals(defaultCategories.map { it.key }, db.categoryDao().observeAll(true).first().map { it.key })
        assertTrue(defaultCategories.any { it.key == MEAL_ALLOWANCE_KEY })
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
