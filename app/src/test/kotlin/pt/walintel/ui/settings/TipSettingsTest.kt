package pt.walintel.ui.settings

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.BudgetRepository
import pt.walintel.data.ImportRepository
import pt.walintel.data.RecurringRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.TipRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.data.testCategory
import pt.walintel.data.testTransaction
import pt.walintel.ui.analysis.AnalysisDestination
import pt.walintel.ui.analysis.AnalysisNavigation
import pt.walintel.ui.analysis.AnalysisPageDestination
import pt.walintel.ui.analysis.AnalysisPageNavigation
import pt.walintel.ui.navigation.AnalysisPage
import pt.walintel.ui.navigation.AnalysisPageRoute
import pt.walintel.ui.analysis.AnalysisViewModel
import pt.walintel.ui.components.EuroSheetTags
import pt.walintel.ui.home.analysisRepository
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.update.memorySettings
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

/**
 * The tip thresholds and «Voltar a mostrar as dicas dispensadas», in Definições and in what they
 * change.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class TipSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: WalIntelDatabase
    private lateinit var tips: TipRepository
    private lateinit var viewModel: SettingsViewModel
    private lateinit var analysis: AnalysisViewModel
    private val settings = memorySettings()
    private val store = ViewModelStore()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        db = TestDatabase.create()
        tips = TipRepository(db.dismissedTipDao(), TestClock)
        viewModel = store.own(SettingsViewModel(settings, ImportRepository(db), tips))
    }

    @After
    fun tearDown() = closeAfterViewModels(db, store, appScope)

    private fun waitForText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Análise over the same settings: a budget gone over (a tip) and two small purchases of 4,00 €
     * and 2,50 €.
     */
    /** Análise over the real view model; with a [page], that page of it (the small spends are on «Gastos»). */
    private fun startAnalysis(page: AnalysisPage? = null) {
        runBlocking {
            val food = db.categoryDao().insertAll(listOf(testCategory("Comida").copy(type = CategoryType.EXPENSE))).single()
            db.transactionDao().insertAll(
                listOf(
                    testTransaction("COMPRA LANCHE", -400, LocalDate.of(2026, 11, 3), merchant = "LANCHE", categoryId = food),
                    testTransaction("COMPRA CAFE", -250, LocalDate.of(2026, 11, 4), merchant = "CAFE", categoryId = food),
                    testTransaction("COMPRA MERCADO", -5_000, LocalDate.of(2026, 11, 5), merchant = "MERCADO", categoryId = food),
                ),
            )
            BudgetRepository(db.budgetDao()).set(food, 5_000)
        }
        analysis = store.own(
            AnalysisViewModel(
                initialMonth = null,
                transactions = TransactionRepository(db),
                analysis = analysisRepository(db, appScope, settings),
                recurring = RecurringRepository(db.recurringStateDao()),
                tips = tips,
            ),
        )
        val navigation = AnalysisNavigation(
            openTransactions = { _, _ -> }, openCategory = { _, _ -> }, month = { null }, onMonthChange = {},
        )
        compose.setContent {
            WalIntelTheme {
                if (page == null) {
                    AnalysisDestination(PaddingValues(), navigation, onImport = {}, viewModel = analysis, recapCard = {})
                } else {
                    val pageNavigation = AnalysisPageNavigation(onBack = {}, openTransactions = { _, _ -> }, openCategory = { _, _ -> })
                    AnalysisPageDestination(AnalysisPageRoute(page, YearMonth.of(2026, 11)), PaddingValues(), pageNavigation, analysis)
                }
            }
        }
    }

    @Test
    fun loweringTheSmallSpendTo3EurosChangesTheSectionInAnalise() {
        startAnalysis(AnalysisPage.SPENDING)
        waitForText("Compras até 5,00 €")
        waitForText("2 compras")

        viewModel.setSmallSpend(300)

        waitForText("Compras até 3,00 €")
        waitForText("1 compra")
    }

    @Test
    fun resettingTheTipsBringsADismissedOneBack() {
        val tip = "Passaste o orçamento de Comida: 56,50 € de 50,00 €."
        startAnalysis()
        waitForText(tip)
        compose.onAllNodes(hasContentDescription("Dispensar a dica"))[0].performScrollTo().performClick()
        compose.waitUntilDoesNotExist(hasText(tip), timeoutMillis = 5_000)
        // Until the analysis itself has left it out. Its new state arrives through the main looper,
        // which compose.waitUntil does not run by itself: idle it on every check.
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            analysis.state.value.analysis?.tips.orEmpty().none { it.key.startsWith("budget:") }
        }
        compose.waitForIdle()

        viewModel.resetTips()

        waitForText(tip)
    }

    @Test
    fun resettingTheTipsLeavesTheRecapCardDismissed() = runBlocking {
        tips.dismiss("pace-1-2026-11")
        tips.dismiss(TipRepository.RECAP_CARD_KEY)
        assertEquals(1, tips.observeDismissedCount().first())

        tips.resetAll()

        assertEquals(setOf(TipRepository.RECAP_CARD_KEY), tips.observeDismissed().first())
        assertEquals(0, tips.observeDismissedCount().first())
    }

    @Test
    fun eachThresholdIsStoredWithoutTouchingTheOthers() {
        viewModel.setSmallSpend(300)
        viewModel.setPaceMinAverage(4_550)
        viewModel.setWeekdayFactor(23)
        compose.waitUntil(5_000) {
            runBlocking { settings.tipThresholds.first() } == TipThresholds(300, 4_550, 2.3)
        }
    }

    private val saved = mutableListOf<Any>()

    private fun startScreen(state: SettingsUiState = SettingsUiState(dismissedTips = 2)) = compose.setContent {
        WalIntelTheme {
            SettingsScreen(
                state = state,
                contentPadding = PaddingValues(),
                versionName = "0.0.0",
                onBack = {}, onThemeMode = {}, onOpenCategories = {}, onOpenRules = {}, onOpenImports = {}, onCheckUpdates = {},
                tipActions = TipSettingsActions(
                    onSmallSpend = { saved += "small" to it },
                    onPaceMinAverage = { saved += "pace" to it },
                    onWeekdayFactor = { saved += "factor" to it },
                    onReset = { saved += "reset" },
                ),
            )
        }
    }

    @Test
    fun theEuroValuesOpenASheetThatRefusesZero() {
        startScreen()
        compose.onNodeWithText("5,00 €").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("20,00 €").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Pequeno gasto até").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(EuroSheetTags.AMOUNT)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("0")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.onNodeWithText("Escreve um valor maior que zero.").assertExists()
        assertEquals(emptyList(), saved)

        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("3")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any>("small" to 300L), saved)
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).assertDoesNotExist()

        compose.onNodeWithText("Alerta de ritmo a partir de uma média de").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(EuroSheetTags.AMOUNT)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("12,5")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitForIdle()
        assertEquals<Any>("pace" to 1_250L, saved.last())
    }

    private fun slider() = compose.onNodeWithContentDescription("Dia caro a partir de")

    private fun hasState(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun theSliderGoesInTenthsFrom12To30AndSaysItsValue() {
        startScreen()
        compose.onNodeWithText("1,8×").performScrollTo().assertIsDisplayed()
        slider().assert(hasState("1,8 vezes"))
        slider().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(18f, 12f..30f, 17)),
        )
        for (tenths in 12..30) {
            slider().performSemanticsAction(SemanticsActions.SetProgress) { it(tenths.toFloat()) }
            compose.waitForIdle()
            slider().assert(hasState("${tenths / 10},${tenths % 10} vezes"))
        }
        // The one it already had (1,8) is written too: the slider had moved away from it.
        assertEquals((12..30).map<Int, Any> { "factor" to it }, saved)
    }

    @Test
    fun draggingTheSliderOnlyWritesOnRelease() {
        startScreen()
        slider().performScrollTo().performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(width / 25f, 0f)) }
        }
        compose.waitForIdle()
        assertEquals(emptyList(), saved)
        compose.onNodeWithText("1,8×").assertDoesNotExist()

        slider().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, saved.size)
    }

    @Test
    fun theDismissedTipsCanBeShownAgain() {
        startScreen()
        compose.onNodeWithText("2 dicas dispensadas").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Voltar a mostrar as dicas dispensadas").performClick()
        assertEquals(listOf<Any>("reset"), saved)
    }

    @Test
    fun withNoDismissedTipsThereIsNothingToReset() {
        startScreen(SettingsUiState(dismissedTips = 0))
        compose.onNodeWithText("Voltar a mostrar as dicas dispensadas").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Nenhuma dica dispensada").assertExists()
    }
}
