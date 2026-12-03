package pt.walintel.ui.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.captureScreen
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import java.time.LocalDate
import java.time.YearMonth

/** Início inside the app shell (floating bar included), as on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class HomeScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun withDataDark() = capture(sampleHomeState(), ThemeMode.DARK, "home_dark")

    @Test
    fun withDataLight() = capture(sampleHomeState(RestaurantRefund), ThemeMode.LIGHT, "home_light")

    @Test
    fun fullDark() = capture(fullHomeState(), ThemeMode.DARK, "home_full_dark")

    @Test
    fun fullLight() = capture(fullHomeState(), ThemeMode.LIGHT, "home_full_light")

    @Test
    fun fullMiddleDark() = capture(fullHomeState(), ThemeMode.DARK, "home_full_middle_dark") {
        // «Por categoria» whole, with the average marks over the bars and past them.
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.35f, durationMillis = 2_000) }
    }

    @Test
    fun fullEndDark() = capture(fullHomeState(), ThemeMode.DARK, "home_full_end_dark") { scrollToEnd() }

    @Test
    fun fullEndLight() = capture(fullHomeState(), ThemeMode.LIGHT, "home_full_end_light") { scrollToEnd() }

    /** With the meal card: both balances, each with its account and day. */
    @Test
    fun twoBalancesDark() = capture(withCard(sampleHomeState()), ThemeMode.DARK, "home_two_balances_dark")

    @Test
    fun twoBalancesLight() = capture(withCard(sampleHomeState()), ThemeMode.LIGHT, "home_two_balances_light")

    private fun withCard(state: HomeUiState) =
        state.copy(cardBalanceCents = 12_340, cardBalanceDate = LocalDate.of(2026, 11, 28))

    @Test
    fun emptyDark() = capture(emptyHomeState(), ThemeMode.DARK, "home_empty_dark")

    @Test
    fun manyCategoriesDark() = capture(manyCategoriesState(), ThemeMode.DARK, "home_many_categories_dark")

    @Test
    fun manyCategoriesEndDark() = capture(manyCategoriesState(), ThemeMode.DARK, "home_many_categories_end_dark") {
        // Scrolled to the end: «Por classificar», «Outras» and «Importar» above the floating bar.
        scrollToEnd()
    }

    private fun scrollToEnd() {
        compose.onRoot().performTouchInput {
            repeat(4) { swipeUp(startY = height * 0.75f, endY = height * 0.15f) }
        }
    }

    @Test
    fun emptyMonthDark() {
        val october = YearMonth.of(2026, 10)
        val state = sampleHomeState()
        capture(
            state.copy(month = october, summary = emptyPage.summary, pages = state.pages + (october to emptyPage)),
            ThemeMode.DARK,
            "home_empty_month_dark",
        )
    }

    private fun capture(state: HomeUiState, mode: ThemeMode, name: String, before: () -> Unit = {}) {
        compose.setContent { WalIntelRoot(mode = mode, home = staticHome(state)) }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
