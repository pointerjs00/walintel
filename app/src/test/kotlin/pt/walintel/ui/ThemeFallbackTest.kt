package pt.walintel.ui

import app.cash.turbine.test
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.theme.themeWithFallback
import kotlin.test.assertEquals

class ThemeFallbackTest {
    @Test
    fun aSilentSourceFallsBackToDarkThenTakesTheLateValue() = runTest {
        val saved = MutableSharedFlow<ThemeMode>()
        themeWithFallback(saved, timeoutMs = 1_500).test {
            advanceTimeBy(1_499)
            expectNoEvents()
            advanceTimeBy(2)
            assertEquals(ThemeMode.DARK, awaitItem())
            saved.emit(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aValueInTimeIsUsedWithoutTheFallback() = runTest {
        themeWithFallback(flowOf(ThemeMode.LIGHT), timeoutMs = 1_500).test {
            assertEquals(ThemeMode.LIGHT, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun aFailingReadFallsBackToDark() = runTest {
        themeWithFallback(flow<ThemeMode> { throw IllegalStateException("broken") }, timeoutMs = 1_500).test {
            assertEquals(ThemeMode.DARK, awaitItem())
            awaitComplete()
        }
    }
}
