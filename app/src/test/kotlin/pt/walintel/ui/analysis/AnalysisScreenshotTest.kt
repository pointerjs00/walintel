package pt.walintel.ui.analysis

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.ui.navigation.AnalysisPageRoute
import pt.walintel.ui.navigation.AnalysisRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.recap.RecapPermissionCard
import pt.walintel.ui.theme.ThemeMode
import java.time.YearMonth

private val RecapCard: @Composable (Modifier) -> Unit = { RecapPermissionCard(onEnable = {}, onDismiss = {}, modifier = it) }

private val November = YearMonth.of(2026, 11)

/** Análise (the overview and each page) inside the app shell (bar included), as on a phone. */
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
    fun endDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_end_dark") { scrollToEnd() }

    @Test
    fun endLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_end_light") { scrollToEnd() }

    @Test
    fun failedDark() = capture(sampleAnalysisState().copy(analysis = null, failed = true), ThemeMode.DARK, "analysis_failed_dark")

    @Test
    fun recapCardDark() = capture(sampleAnalysisState(), ThemeMode.DARK, "analysis_recap_card_dark", recapCard = RecapCard) { scrollToEnd() }

    @Test
    fun recapCardLight() = capture(sampleAnalysisState(), ThemeMode.LIGHT, "analysis_recap_card_light", recapCard = RecapCard) { scrollToEnd() }

    @Test
    fun emptyDark() = capture(emptyAnalysisState(), ThemeMode.DARK, "analysis_empty_dark")

    @Test
    fun earlierMonthOffersItsRecapDark() =
        capture(sampleAnalysisState().copy(lastMonth = YearMonth.of(2026, 12)), ThemeMode.DARK, "analysis_earlier_month_dark") { scrollToEnd() }

    // The pages.

    @Test
    fun tipsPageDark() = capturePage(AnalysisPage.TIPS, sampleAnalysisState(), ThemeMode.DARK, "analysis_tips_dark")

    @Test
    fun spendingPageDark() = capturePage(AnalysisPage.SPENDING, sampleAnalysisState(), ThemeMode.DARK, "analysis_spending_dark")

    @Test
    fun spendingPageWeekdayDark() = capturePage(AnalysisPage.SPENDING, sampleAnalysisState(), ThemeMode.DARK, "analysis_spending_end_dark") {
        scrollToEnd()
    }

    @Test
    fun fixedPageDark() = capturePage(AnalysisPage.FIXED, sampleAnalysisState(), ThemeMode.DARK, "analysis_fixed_dark")

    @Test
    fun ignoredFixedCostsLight() = capturePage(AnalysisPage.FIXED, sampleAnalysisState(), ThemeMode.LIGHT, "analysis_ignored_light") {
        compose.onNodeWithText("Ver ignorados").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        scrollToEnd()
    }

    @Test
    fun emptyPageDark() {
        val state = sampleAnalysisState()
        capturePage(AnalysisPage.FIXED, state.copy(analysis = state.analysis!!.copy(recurring = emptyList())), ThemeMode.DARK, "analysis_page_empty_dark")
    }

    /** «Saldo» with the checking account only, and the betting balance under it. */
    @Test
    fun balancePageDark() = capturePage(AnalysisPage.BALANCE, sampleAnalysisState(), ThemeMode.DARK, "analysis_balance_dark")

    /** «Saldo ao longo do tempo» with both accounts: the choice, the checking account first. */
    @Test
    fun balanceAccountsDark() =
        capturePage(AnalysisPage.BALANCE, twoAccountsAnalysisState(), ThemeMode.DARK, "analysis_balance_accounts_dark")

    @Test
    fun balanceCardLight() = capturePage(AnalysisPage.BALANCE, twoAccountsAnalysisState(), ThemeMode.LIGHT, "analysis_balance_card_light") {
        compose.onNodeWithText("Cartão refeição").performClick()
    }

    /** The card's balance without the statement from the card's start: the note instead. */
    @Test
    fun balanceCardIncompleteDark() =
        capturePage(AnalysisPage.BALANCE, twoAccountsAnalysisState(valid = false), ThemeMode.DARK, "analysis_balance_card_incomplete_dark") {
            compose.onNodeWithText("Cartão refeição").performClick()
        }

    /** «Acertos» with its three texts: someone owes, someone is even, the user owes. */
    @Test
    fun settleDark() = capturePage(AnalysisPage.SETTLE, peopleAnalysisState(), ThemeMode.DARK, "analysis_settle_dark")

    @Test
    fun settleLight() = capturePage(AnalysisPage.SETTLE, peopleAnalysisState(), ThemeMode.LIGHT, "analysis_settle_light")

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

    private fun capturePage(page: AnalysisPage, state: AnalysisUiState, mode: ThemeMode, name: String, before: () -> Unit = {}) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey, AnalysisPageRoute(page, November) as NavKey),
                home = staticHome(),
                analysis = staticAnalysis(state),
                analysisPage = staticAnalysisPage(state),
            )
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
