package pt.walintel.analysis

import org.junit.Test
import pt.walintel.core.analysis.Movement
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.CategoryEntity
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SavingContextTest {
    private val groceries = CategoryEntity(id = 1, name = "Supermercado", icon = "shopping_cart", colorIndex = 2, type = CategoryType.EXPENSE, sortOrder = 1)
    private val salary = CategoryEntity(id = 2, name = "Ordenado", icon = "payments", colorIndex = 0, type = CategoryType.INCOME, sortOrder = 2)
    private val categories = listOf(groceries, salary).associateBy { it.id }
    private var next = 1L

    private fun movement(date: LocalDate, cents: Long, category: CategoryEntity?) = Movement(
        id = next++, date = date, orderInDay = 0, amountCents = cents, balanceAfterCents = 0,
        categoryId = category?.id, categoryType = category?.type, isBetting = false,
        kind = TransactionKind.PURCHASE, merchant = "LOJA FICTICIA", counterparty = null,
    )

    /** September, October and November: income 1000, spending 900 / 900 / 900 (so 100 saved each); December is today's month. */
    private fun history(): List<Movement> = listOf(9, 10, 11).flatMap { month ->
        listOf(
            movement(LocalDate.of(2026, month, 2), 100_000, salary),
            movement(LocalDate.of(2026, month, 5), -30_000, groceries),
            movement(LocalDate.of(2026, month, 12), -30_000, groceries),
            movement(LocalDate.of(2026, month, 20), -30_000, null),
        )
    } + movement(LocalDate.of(2026, 12, 3), -2_000, groceries)

    @Test
    fun averagesTheSavedOfTheThreeMonthsBeforeTheLatestMovementsMonth() {
        val ms = history()
        val context = savingContext(ms, ms, categories)!!
        assertEquals(10_000L, context.avgSavedPerMonthCents)
        assertEquals("Supermercado", context.topCategoryName)
        assertEquals(30_000L, context.avgVisitCents)
    }

    @Test
    fun averagesOnlyTheMonthsThatExist() {
        val ms = listOf(
            movement(LocalDate.of(2026, 11, 2), 100_000, salary),
            movement(LocalDate.of(2026, 11, 5), -40_000, groceries),
            movement(LocalDate.of(2026, 12, 3), -2_000, groceries),
        )
        assertEquals(60_000L, savingContext(ms, ms, categories)!!.avgSavedPerMonthCents)
    }

    @Test
    fun nothingSavedGivesANonPositiveAverageAndNoMovementsGiveNull() {
        val ms = listOf(
            movement(LocalDate.of(2026, 11, 5), -40_000, groceries),
            movement(LocalDate.of(2026, 12, 3), -2_000, groceries),
        )
        assertEquals(-40_000L, savingContext(ms, ms, categories)!!.avgSavedPerMonthCents)
        assertNull(savingContext(emptyList(), emptyList(), categories))
        val onlyThisMonth = listOf(movement(LocalDate.of(2026, 12, 3), -2_000, groceries))
        assertNull(savingContext(onlyThisMonth, onlyThisMonth, categories))
    }
}
