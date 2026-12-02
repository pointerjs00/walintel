package pt.walintel.core.summary

import pt.walintel.core.rules.CategoryType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MonthSummaryTest {
    private val salary = 1L
    private val groceries = 2L
    private val meals = 3L
    private val transfers = 4L

    private fun item(amount: Long, id: Long?, type: CategoryType?) = SummaryItem(amount, id, type)

    @Test
    fun `summarizes in, out, saved, rate and per category totals`() {
        val s = summarizeMonth(
            listOf(
                item(215000, salary, CategoryType.INCOME),
                item(-32000, groceries, CategoryType.EXPENSE),
                item(-8000, meals, CategoryType.EXPENSE),
                item(5000, meals, CategoryType.EXPENSE),
                item(-50000, transfers, CategoryType.NEUTRAL),
                item(-1500, null, null),
                item(2000, null, null),
            ),
        )
        assertEquals(217000, s.inCents)
        assertEquals(36500, s.outCents)
        assertEquals(180500, s.savedCents)
        assertEquals(0.8318, s.savingsRate!!, 0.0001)
        assertEquals(
            listOf(CategoryTotal(groceries, 32000, 1), CategoryTotal(meals, 3000, 2), CategoryTotal(null, 1500, 1)),
            s.expenses,
        )
        assertEquals(listOf(CategoryTotal(salary, 215000, 1), CategoryTotal(null, 2000, 1)), s.income)
        assertEquals(2, s.uncategorized)
    }

    @Test
    fun `a debit in an income category reduces what came in`() {
        val s = summarizeMonth(
            listOf(item(215000, salary, CategoryType.INCOME), item(-10000, salary, CategoryType.INCOME)),
        )
        assertEquals(205000, s.inCents)
        assertEquals(0, s.outCents)
        assertEquals(listOf(CategoryTotal(salary, 205000, 2)), s.income)
    }

    @Test
    fun `no items gives null savings rate`() {
        val s = summarizeMonth(emptyList())
        assertNull(s.savingsRate)
        assertEquals(0, s.savedCents)
        assertTrue(s.expenses.isEmpty() && s.income.isEmpty())
        assertEquals(0, s.uncategorized)
    }

    @Test
    fun `negative income also gives null savings rate`() {
        val s = summarizeMonth(listOf(item(-500, salary, CategoryType.INCOME)))
        assertEquals(-500, s.inCents)
        assertNull(s.savingsRate)
    }

    @Test
    fun `refunds above spending give a negative expense total`() {
        val s = summarizeMonth(listOf(item(-1000, meals, CategoryType.EXPENSE), item(3000, meals, CategoryType.EXPENSE)))
        assertEquals(listOf(CategoryTotal(meals, -2000, 2)), s.expenses)
        assertEquals(-2000, s.outCents)
    }

    @Test
    fun `ties are ordered by category id with null last`() {
        val s = summarizeMonth(
            listOf(
                item(-100, null, null),
                item(-100, meals, CategoryType.EXPENSE),
                item(-100, groceries, CategoryType.EXPENSE),
            ),
        )
        assertEquals(listOf(groceries, meals, null), s.expenses.map { it.categoryId })
    }

    @Test
    fun `zero amount items are counted but move no money`() {
        val s = summarizeMonth(listOf(item(0, null, null), item(0, meals, CategoryType.EXPENSE)))
        assertEquals(0, s.inCents)
        assertEquals(0, s.outCents)
        assertEquals(1, s.uncategorized)
        assertEquals(listOf(CategoryTotal(meals, 0, 1)), s.expenses)
        assertTrue(s.income.isEmpty())
    }
}
