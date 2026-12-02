package pt.walintel.core.importing

import kotlin.test.Test
import kotlin.test.assertEquals

class DayOrderTest {
    private data class Item(val name: String, val amount: Long, val balance: Long, val recency: Int)

    private fun order(items: List<Item>) =
        orderWithinDay(items, { it.amount }, { it.balance }, { it.recency }).map { it.name }

    private val r2 = Item("r2", 5000, 120000, 0)
    private val r3 = Item("r3", -3000, 115000, 1)

    @Test
    fun chainOrdersOldestFirstInAnyInputOrder() {
        assertEquals(listOf("r3", "r2"), order(listOf(r2, r3)))
        assertEquals(listOf("r3", "r2"), order(listOf(r3, r2)))
    }

    @Test
    fun longerChainIsFollowed() {
        val a = Item("a", -100, 900, 5)
        val b = Item("b", -100, 800, 4)
        val c = Item("c", 50, 850, 3)
        assertEquals(listOf("a", "b", "c"), order(listOf(c, a, b)))
    }

    @Test
    fun withoutChainFallsBackToRecency() {
        val x = Item("x", -100, 900, 7)
        val y = Item("y", -100, 900, 2)
        assertEquals(listOf("y", "x"), order(listOf(x, y)))
    }

    @Test
    fun partialChainFallsBackToRecency() {
        val a = Item("a", -100, 900, 9)
        val b = Item("b", -100, 800, 8)
        val c = Item("c", -100, 500, 1)
        assertEquals(listOf("c", "b", "a"), order(listOf(a, b, c)))
    }

    @Test
    fun purchaseAndRefundIsAmbiguousAndUsesRecency() {
        val purchase = Item("purchase", -30, 970, 4)
        val refund = Item("refund", 30, 1000, 3)
        assertEquals(listOf("refund", "purchase"), order(listOf(purchase, refund)))
    }

    @Test
    fun noUniqueStartButExactlyOneFullChain() {
        val a = Item("a", -50, 950, 9)
        val b = Item("b", 50, 1000, 8)
        val c = Item("c", -20, 980, 1)
        assertEquals(listOf("a", "b", "c"), order(listOf(c, b, a)))
        assertEquals(listOf("a", "b", "c"), order(listOf(b, c, a)))
    }

    @Test
    fun uniqueStartButAmbiguousNextUsesRecency() {
        val s = Item("s", -100, 1000, 5)
        val x = Item("x", -10, 990, 7)
        val y = Item("y", -10, 990, 2)
        assertEquals(listOf("y", "s", "x"), order(listOf(s, x, y)))
    }

    @Test
    fun singleAndEmpty() {
        assertEquals(listOf("r2"), order(listOf(r2)))
        assertEquals(emptyList(), order(emptyList()))
    }
}
