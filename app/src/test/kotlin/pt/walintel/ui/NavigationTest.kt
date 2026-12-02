package pt.walintel.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import androidx.compose.material3.Text
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import pt.walintel.ui.home.November
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.transactions.selectableTransactions
import pt.walintel.ui.transactions.staticTransactions
import androidx.compose.material3.Button
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pt.walintel.core.tips.Tip
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.analysis.staticAnalysis
import pt.walintel.ui.home.sampleHomeState
import pt.walintel.ui.navigation.AnalysisRoute
import pt.walintel.ui.navigation.RecapRoute
import pt.walintel.ui.navigation.TransactionsRoute
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class NavigationTest {
    private val October = YearMonth.of(2026, 10)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Início's header shows the month on screen. */
    private val HomeTitle = "Novembro 2026"

    private fun start() = compose.setContent {
        WalIntelRoot(
            home = staticHome(),
            transactions = staticTransactions(),
            analysis = staticAnalysis(),
            settingsScreens = staticSettingsScreens(),
        )
    }

    @Test
    fun startsOnHome() {
        start()
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Movimentos").assertDoesNotExist()
    }

    @Test
    fun tappingTransactionsShowsTransactionsScreen() {
        start()
        compose.onNodeWithContentDescription("Movimentos").performClick()
        compose.onNodeWithText("Movimentos").assertIsDisplayed()
        compose.onNodeWithText(HomeTitle).assertDoesNotExist()
    }

    @Test
    fun settingsThenBackReturnsHome() {
        start()
        compose.onNodeWithContentDescription("Definições").performClick()
        compose.onNodeWithText("Definições").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Definições").assertDoesNotExist()
    }

    @Test
    fun settingsOpensCategoriesRulesAndImportsAndBackReturnsToSettings() {
        start()
        compose.onNodeWithContentDescription("Definições").performClick()

        for ((row, unique) in listOf("Categorias" to "Despesas", "Regras" to "PINGO DOCE → Supermercado", "Importações" to "extrato_novembro.xlsx")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText(unique).assertIsDisplayed()
            compose.onNodeWithText("Aparência").assertDoesNotExist()

            pressBack()

            compose.onNodeWithText("Aparência").assertExists()
            compose.onNodeWithText(unique).assertDoesNotExist()
        }
    }

    @Test
    fun backFromTransactionsReturnsHome() {
        start()
        compose.onNodeWithContentDescription("Movimentos").performClick()
        compose.onNodeWithText("Movimentos").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Movimentos").assertDoesNotExist()
        compose.activityRule.scenario.onActivity { assertFalse(it.isFinishing) }
    }

    @Test
    fun tabsDoNotPileUpSoBackOnHomeLeavesTheApp() {
        start()
        compose.onNodeWithContentDescription("Movimentos").performClick()
        compose.onNodeWithContentDescription("Início").performClick()
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()

        pressBack()

        compose.activityRule.scenario.onActivity { assertTrue(it.isFinishing) }
    }

    @Test
    fun backWhileSelectingLeavesTheSelectionFirst() {
        compose.setContent {
            WalIntelRoot(home = staticHome(), transactions = selectableTransactions(), settingsScreens = staticSettingsScreens())
        }
        compose.onNodeWithContentDescription("Movimentos").performClick()
        compose.onNodeWithText("Pingo Doce M").performTouchInput { longClick() }
        compose.onNodeWithText("1 selecionado").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText("1 selecionado").assertDoesNotExist()
        compose.onNodeWithText("Movimentos").assertIsDisplayed()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
    }

    @Test
    fun aCategoryBarOpensTheCategoryDetail() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
                settingsScreens = staticSettingsScreens(),
                categoryDetail = { route, _, _ -> Text("Detalhe ${route.categoryId}") },
            )
        }

        // Scrolled into view it may sit under the floating bar, so it is clicked through its action.
        compose.onNodeWithContentDescription("Supermercado", substring = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(CategoryDetailRoute(Groceries.id, November), backStack.last())
        compose.onNodeWithText("Detalhe ${Groceries.id}").assertIsDisplayed()
    }

    @Test
    fun theBarHasThreeTabsAndBackFromAnalysisReturnsHome() {
        start()
        compose.onNodeWithContentDescription("Início").assertIsDisplayed()
        compose.onNodeWithContentDescription("Movimentos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Análise").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Onde gastas mais").assertExists()
        compose.onNodeWithText("Por categoria").assertDoesNotExist()

        pressBack()

        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
        compose.onNodeWithText("Onde gastas mais").assertDoesNotExist()
        compose.activityRule.scenario.onActivity { assertFalse(it.isFinishing) }
    }

    @Test
    fun aTipOpensAnalysisOnTheMonthOfHome() {
        lateinit var backStack: NavBackStack<NavKey>
        var analysisMonth: YearMonth? = null
        val tip = Tip.SmallSpendsTip(totalCents = 1_230, annualProjectionCents = 14_760, month = November)
        val state = sampleHomeState().let { s ->
            s.copy(pages = s.pages.mapValues { (_, page) -> page.copy(tip = tip) })
        }
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = { padding, nav ->
                    // Início reports the month on screen, as HomeDestination does.
                    LaunchedEffect(Unit) { nav.onMonthShown(October) }
                    staticHome(state)(padding, nav)
                },
                analysis = { _, nav -> Text("Análise de ${nav.month()}").also { analysisMonth = nav.month() } },
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNodeWithText("Ver").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(AnalysisRoute, backStack.last())
        assertEquals(October, analysisMonth)
    }

    @Test
    fun aDayOfTheCalendarOpensTheMovementsOnThatDay() {
        lateinit var backStack: NavBackStack<NavKey>
        val day = LocalDate.of(2026, 11, 10)
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, AnalysisRoute as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                transactions = staticTransactions(),
                analysis = { _, nav ->
                    Button(onClick = { nav.openTransactions(TransactionFilter(month = November), day) }) { Text("Dia") }
                },
                settingsScreens = staticSettingsScreens(),
            )
        }

        compose.onNodeWithText("Dia").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, TransactionsRoute(TransactionFilter(month = November), focusDay = day)), backStack.toList())
    }

    @Test
    fun aRecapRequestOpensItOnceWithoutTheBarAndBackReturns() {
        lateinit var backStack: NavBackStack<NavKey>
        var request by mutableStateOf<YearMonth?>(null)
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                settingsScreens = staticSettingsScreens(),
                recap = { route, _, _ -> Text("Resumo ${route.month}") },
                recapRequest = request,
                onRecapOpened = { request = null },
            )
        }
        compose.onNodeWithContentDescription("Início").assertIsDisplayed()

        request = November
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, RecapRoute(November)), backStack.toList())
        assertEquals(null, request)
        compose.onNodeWithContentDescription("Início").assertDoesNotExist()

        // Asked again while it is open (the same month or another): still only one.
        request = November
        compose.waitForIdle()
        request = October
        compose.waitForIdle()
        assertEquals(listOf(HomeRoute, RecapRoute(October)), backStack.toList())

        pressBack()
        assertEquals(listOf<NavKey>(HomeRoute), backStack.toList())
        compose.onNodeWithText(HomeTitle).assertIsDisplayed()
    }

    @Test
    fun theRecapOpensTheAnalysisOnItsMonth() {
        lateinit var backStack: NavBackStack<NavKey>
        compose.setContent {
            backStack = rememberNavBackStack(HomeRoute, RecapRoute(October) as NavKey)
            WalIntelRoot(
                backStack = backStack,
                home = staticHome(),
                analysis = { _, nav -> Text("Análise de ${nav.month()}") },
                settingsScreens = staticSettingsScreens(),
                recap = { route, _, nav -> Button(onClick = { nav.openAnalysis(route.month) }) { Text("Ver a análise") } },
            )
        }
        compose.onNodeWithText("Ver a análise").performClick()
        compose.waitForIdle()

        assertEquals(listOf(HomeRoute, AnalysisRoute), backStack.toList())
        compose.onNodeWithText("Análise de 2026-10").assertIsDisplayed()
    }

    private fun pressBack() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
}
