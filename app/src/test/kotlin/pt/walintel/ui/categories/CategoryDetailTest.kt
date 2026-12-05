package pt.walintel.ui.categories

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.analysis.BudgetProgress
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.home.November
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.core.rules.CategoryType
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.transactions.category
import pt.walintel.ui.transactions.Salary
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The category detail screen on fixed states. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2400dp")
class CategoryDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved = mutableListOf<Long>()
    private var removed = 0
    private var opened = mutableListOf<Long>()
    private var seeAll = 0

    private fun show(state: CategoryDetailUiState) = compose.setContent {
        WalIntelTheme {
            CategoryDetailScreen(
                state = state,
                contentPadding = PaddingValues(),
                onBack = {},
                onOpenMovement = { opened += it },
                onSeeAll = { seeAll++ },
                onSaveBudget = { saved += it },
                onRemoveBudget = { removed++ },
            )
        }
    }

    @Test
    fun showsTheTotalTheAverageAndTheMonthsMovements() {
        show(sampleDetailState())

        compose.onNode(hasText("Supermercado") and isHeading()).assertIsDisplayed()
        compose.onNodeWithText("61,10 €").assertIsDisplayed()
        compose.onNodeWithText("Média").assertIsDisplayed()
        compose.onAllNodesWithText("Pingo Doce M").onLast().assertIsDisplayed()
        compose.onAllNodesWithText("Continente Bom Dia").onLast().assertIsDisplayed()
        compose.onAllNodesWithText("Lidl Lisboa").onLast().performScrollTo().performClick()
        assertEquals(listOf(11L), opened)
        compose.onNodeWithText("Ver todos em Movimentos").performScrollTo().performClick()
        assertEquals(1, seeAll)
    }

    @Test
    fun withProjectionSaysWhereTheMonthWillEnd() {
        show(sampleDetailState(budget = NearBudget))

        compose.onNodeWithText("Ritmo do mês").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Vais acabar em ~63 €").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Onde mais gastas").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Disponível").assertIsDisplayed()
        compose.onNodeWithText("Por dia até ao fim").assertIsDisplayed()
        compose.onNodeWithText("Média").assertIsDisplayed()
    }

    @Test
    fun theProjectionIsRoundedToTheEuroInTheText() {
        show(sampleDetailState().copy(projectionCents = 36_000))

        compose.onNodeWithText("Vais acabar em ~360 €").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aboveTheBudgetSaysHowMuchWasOverAndHasNoPerDay() {
        show(sampleDetailState(BudgetProgress(Groceries.id, spentCents = 6_110, limitCents = 5_000)))

        compose.onNodeWithText("Passaste 11,10 €").assertIsDisplayed()
        compose.onNodeWithText("Disponível").assertDoesNotExist()
        compose.onNodeWithText("Por dia até ao fim").assertDoesNotExist()
    }

    private fun ringState(spent: Long, limit: Long) = run {
        show(sampleDetailState(BudgetProgress(Groceries.id, spentCents = spent, limitCents = limit)))
        compose.onNode(hasContentDescription("Orçamento", substring = true))
    }

    @Test
    fun theRingSaysOverNearAndAtTheLimitToScreenReaders() {
        ringState(10_050, 10_000).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Acima do limite"))
    }

    @Test
    fun theRingSaysNearTheLimit() {
        ringState(6_110, 7_000).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Perto do limite"))
    }

    @Test
    fun theRingSaysAtTheLimit() {
        ringState(7_000, 7_000).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "No limite"))
    }

    @Test
    fun theRingSaysNothingMoreWellWithinTheLimit() {
        ringState(1_000, 7_000).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun aPastMonthHasNoProjectionNorPerDay() {
        show(sampleDetailState(budget = NearBudget).copy(projectionCents = null, perDayLeftCents = null))

        compose.onNodeWithText("Vais acabar em", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Por dia até ao fim").assertDoesNotExist()
        compose.onNodeWithText("Ritmo do mês").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withoutABudgetTheHeroHasTheAverageAndTheDifferenceToIt() {
        show(sampleDetailState())

        compose.onNodeWithText("Média").assertIsDisplayed()
        compose.onNodeWithText("52,40 €").assertIsDisplayed()
        compose.onNodeWithText("Disponível").assertDoesNotExist()
        compose.onNodeWithText("Por dia até ao fim").assertDoesNotExist()
    }

    @Test
    fun anIncomeCategoryHasNoRingProjectionOrPace() {
        show(sampleDetailState().copy(category = Salary, daily = emptyList(), projectionCents = null, merchants = emptyList()))

        compose.onNodeWithText("Ritmo do mês").assertDoesNotExist()
        compose.onNodeWithText("Onde mais gastas").assertDoesNotExist()
        compose.onNodeWithText("Vais acabar em", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Orçamento").assertDoesNotExist()
    }

    @Test
    fun withoutABudgetOffersToSetOneAndSaving250EurosGives25000Cents() {
        show(sampleDetailState())

        compose.onNodeWithText("Remover orçamento").assertDoesNotExist()
        compose.onNodeWithText("Orçamento").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Gravar"))
        compose.onNode(hasSetTextAction()).performTextInput("250,00")
        compose.onNodeWithText("Gravar").performClick()
        compose.waitForIdle()

        assertEquals(listOf(25_000L), saved)
    }

    @Test
    fun aValueThatIsNotAboveZeroIsRefused() {
        show(sampleDetailState())

        compose.onNodeWithText("Orçamento").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Gravar"))
        compose.onNode(hasSetTextAction()).performTextInput("0")
        compose.onNodeWithText("Gravar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Escreve um valor maior que zero.").assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("abc")
        compose.onNodeWithText("Gravar").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Escreve um valor maior que zero.").assertIsDisplayed()
        assertTrue(saved.isEmpty())
    }

    @Test
    fun withABudgetShowsItsProgressAndCanRemoveIt() {
        show(sampleDetailState(budget = NearBudget))

        compose.onNodeWithText("Orçamento").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Remover orçamento"))
        // The field starts with the current limit.
        compose.onNode(hasSetTextAction() and hasText("70")).assertExists()
        compose.onNodeWithText("Remover orçamento").performClick()
        compose.waitForIdle()

        assertEquals(1, removed)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun anIncomeCategoryHasNoBudget() {
        show(sampleDetailState().copy(category = Salary))

        compose.onNode(hasText("Ordenado") and isHeading()).assertIsDisplayed()
    }

    @Test
    fun aNeutralCategoryShowsItsSignedNetAmountWithoutBudgetOrAverage() {
        val transfers = category(9, "Transferências", "sync_alt", 1, CategoryType.NEUTRAL)
        show(sampleDetailState().copy(category = transfers, totalCents = 30_000, averageCents = null))

        compose.onNodeWithText("+300,00 €").assertIsDisplayed()
        compose.onNodeWithText("Média", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Orçamento").assertDoesNotExist()
    }

    @Test
    fun aFailedAnalysisKeepsTheCategorysName() {
        show(CategoryDetailUiState(month = DetailMonth, loaded = true, failed = true, category = Groceries))

        compose.onNode(hasText("Supermercado") and isHeading()).assertIsDisplayed()
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    @Test
    fun aFailedAnalysisSaysSo() {
        show(CategoryDetailUiState(month = DetailMonth, loaded = true, failed = true))

        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    @Test
    fun seeAllOpensTheMovementsOfTheCategoryAndMonth() {
        assertEquals(
            TransactionFilter(categoryId = Groceries.id, month = DetailMonth),
            sampleDetailState().seeAllFilter,
        )
    }

    @Test
    fun theRouteIsSerializableAndSurvivesRecreation() {
        val route = CategoryDetailRoute(7, YearMonth.of(2026, 10))
        val json = Json.encodeToString(CategoryDetailRoute.serializer(), route)
        assertEquals(route, Json.decodeFromString(CategoryDetailRoute.serializer(), json))

        val restoration = StateRestorationTester(compose)
        lateinit var backStack: NavBackStack<NavKey>
        restoration.setContent { backStack = rememberNavBackStack(HomeRoute, route) }
        backStack.add(CategoryDetailRoute(8, November))
        restoration.emulateSavedInstanceStateRestore()

        assertEquals(listOf(HomeRoute, route, CategoryDetailRoute(8, November)), backStack.toList())
    }
}
