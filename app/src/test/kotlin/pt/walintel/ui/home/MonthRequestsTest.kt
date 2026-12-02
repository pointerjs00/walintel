package pt.walintel.ui.home

import org.junit.Test
import java.time.YearMonth
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MonthRequestsTest {
    private val sep = YearMonth.of(2026, 9)
    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    @Test
    fun withNothingAskedThePagerFollowsTheViewModel() {
        val requests = MonthRequests()
        assertFalse(requests.pending)
        assertTrue(requests.shouldFollow(oct, scrolling = false))
    }

    @Test
    fun lateAnswersToEarlierSwipesAreIgnoredEvenWhenIdle() {
        val requests = MonthRequests()
        requests.ask(oct)
        requests.ask(sep)

        // October arrives after the pager already settled on September.
        assertFalse(requests.shouldFollow(oct, scrolling = false))
        assertTrue(requests.pending)
        // September: caught up, nothing to move.
        assertFalse(requests.shouldFollow(sep, scrolling = false))
        assertFalse(requests.pending)
        // From then on the view model leads again.
        assertTrue(requests.shouldFollow(nov, scrolling = false))
    }

    @Test
    fun aForeignMonthIsFollowedOnlyOnceThePagerIsIdle() {
        val requests = MonthRequests()
        requests.ask(oct)

        assertFalse(requests.shouldFollow(dec, scrolling = true))
        assertTrue(requests.pending)
        assertTrue(requests.shouldFollow(dec, scrolling = false))
        assertFalse(requests.pending)
    }
}
