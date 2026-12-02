package pt.walintel.core.summary

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CategoryBarsTest {
    private fun total(id: Long?, cents: Long) = CategoryTotal(id, cents, 1)

    @Test
    fun keepsTheEightLargestByAbsoluteValueAndAddsTheRestUpInOthers() {
        // Ids 1..11 spend 1100, 1000, ..., 100.
        val expenses = (1L..11L).map { total(it, (12 - it) * 100) }
        val bars = categoryBars(expenses, outCents = expenses.sumOf { it.totalCents })

        assertEquals((1L..8L).toList(), bars.take(8).map { it.categoryId })
        val others = bars.last()
        assertEquals(CategoryBar(categoryId = null, isOthers = true, totalCents = 300 + 200 + 100, share = 9), others)
        assertEquals(9, bars.size)
    }

    @Test
    fun aRefundedCategoryBeatsASmallerPositiveOne() {
        val expenses = (1L..8L).map { total(it, 1_000 + it) } + total(9, 50) + total(10, -5_000)
        val bars = categoryBars(expenses, outCents = 3_000)

        assertEquals(10L, bars.first().categoryId)
        assertEquals(-5_000, bars.first().totalCents)
        assertNull(bars.first().share)
        // Category 1 (the smallest of the 1.00x) and 9 go to «Outras».
        assertEquals(CategoryBar(null, isOthers = true, totalCents = 1_001 + 50, share = 35), bars.last())
    }

    @Test
    fun uncategorizedIsAlwaysItsOwnBarAndDoesNotCountTowardsTheEight() {
        val expenses = (1L..9L).map { total(it, 1_000 + it) } + total(null, 10)
        val bars = categoryBars(expenses, outCents = 10_000)

        val uncategorized = bars.single { it.categoryId == null && !it.isOthers }
        assertEquals(10, uncategorized.totalCents)
        assertEquals(8, bars.count { it.categoryId != null })
        assertEquals(1_001, bars.single { it.isOthers }.totalCents)
        assertEquals(true, bars.last().isOthers)
    }

    @Test
    fun zeroTotalsAreLeftOutAndSoIsAnOthersThatCancelsOut() {
        val expenses = (1L..8L).map { total(it, 1_000) } + total(9, 0) + total(10, 300) + total(11, -300) + total(null, 0)
        val bars = categoryBars(expenses, outCents = 8_000)

        assertEquals((1L..8L).toList(), bars.map { it.categoryId })
    }

    @Test
    fun sharesAreWholePercentagesOfWhatWentOut() {
        assertEquals(52, shareOf(3_200, 6_200))
        assertNull(shareOf(-100, 6_200))
        assertNull(shareOf(100, 0))
    }

    @Test
    fun categoryBarsCarryTheirPositiveAverageOnly() {
        val expenses = listOf(total(1, 3_000), total(2, 2_000), total(3, 1_000), total(null, 500))
        val averages = mapOf(1L to 4_000L, 2L to -300L, 3L to 0L, 9L to 7_000L)
        val bars = categoryBars(expenses, outCents = 6_500, averages = averages)

        assertEquals(4_000, bars.single { it.categoryId == 1L }.averageCents)
        // A negative or zero average draws no mark; neither do «Por classificar» and «Outras».
        assertNull(bars.single { it.categoryId == 2L }.averageCents)
        assertNull(bars.single { it.categoryId == 3L }.averageCents)
        assertNull(bars.single { it.categoryId == null }.averageCents)
    }

    @Test
    fun withoutAveragesNoBarHasOne() {
        val bars = categoryBars(listOf(total(1, 3_000)), outCents = 3_000)
        assertNull(bars.single().averageCents)
    }
}
