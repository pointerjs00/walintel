package pt.walintel.ui.analysis

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.ui.captureScreen
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.AnalysisRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.recap.RecapPermissionCard
import pt.walintel.ui.theme.ThemeMode
import java.time.YearMonth

private val RecapCard: @Composable (Modifier) -> Unit = { RecapPermissionCard(onEnable = {}, onDismiss = {}, modifier = it) }

/** Análise inside the app shell (floating bar included), as on a phone. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class AnalysisScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun withDataDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_dark")

    @Test
    fun withDataLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_light")

    @Test
    fun monthsAndMerchantsDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_merchants_dark") {
        // Brought into view at the bottom: the sections above it fill the screen.
        compose.onNodeWithText("Pequenos gastos").performScrollTo()
    }

    @Test
    fun fixedCostsDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_fixed_dark") {
        compose.onNodeWithText("Por dia da semana").performScrollTo()
    }

    @Test
    fun ignoredFixedCostsLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_ignored_light") {
        compose.onNodeWithText("Ver ignorados").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Por dia da semana").performScrollTo()
    }

    @Test
    fun weekdayDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_weekday_dark") {
        compose.onNodeWithText("Saldo ao longo do tempo").performScrollTo()
    }

    @Test
    fun endDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_end_dark") { scrollToEnd() }

    @Test
    fun endLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_end_light") { scrollToEnd() }

    @Test
    fun failedDark() = capture(sampleAnalysisState().copy(analysis = null, failed = true), ThemeMode.DARK, "analysis_failed_dark")

    @Test
    fun recapCardDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_recap_card_dark", recapCard = RecapCard)

    @Test
    fun recapCardLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_recap_card_light", recapCard = RecapCard)

    @Test
    fun emptyDark() = capture(emptyAnalysisState(), ThemeMode.DARK, "analysis_empty_dark")

    @Test
    fun earlierMonthOffersItsRecapDark() =
        capture(sampleAnalysisState().copy(lastMonth = YearMonth.of(2026, 12)), ThemeMode.DARK, "analysis_earlier_month_dark")

    private fun scrollToEnd() {
        compose.onRoot().performTouchInput {
            repeat(8) { swipeUp(startY = height * 0.75f, endY = height * 0.15f) }
        }
    }

    private fun capture(state: AnalysisUiState, mode: ThemeMode, name: String, recapCard: @Composable (Modifier) -> Unit = {}, before: () -> Unit = {}) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey),
                home = staticHome(),
                analysis = staticAnalysis(state, recapCard),
            )
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
