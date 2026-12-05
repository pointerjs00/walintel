package pt.walintel.ui.categories

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.analysis.BudgetProgress
import pt.walintel.ui.captureScreen
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.CategoryDetailRoute
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.transactions.Groceries

/** The category detail inside the app shell, as on a phone. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class CategoryDetailScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun withoutBudgetDark() = capture(sampleDetailState(), ThemeMode.DARK, "category_detail_dark")

    @Test
    fun withoutBudgetLight() = capture(sampleDetailState(), ThemeMode.LIGHT, "category_detail_light")

    @Test
    fun withBudgetDark() = capture(sampleDetailState(NearBudget), ThemeMode.DARK, "category_detail_budget_dark")

    @Test
    fun overBudgetLight() = capture(
        sampleDetailState(BudgetProgress(Groceries.id, spentCents = 6_110, limitCents = 5_000)),
        ThemeMode.LIGHT,
        "category_detail_over_budget_light",
    )

    @Test
    fun movementsDark() = capture(sampleDetailState(NearBudget), ThemeMode.DARK, "category_detail_movements_dark") {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Ver todos em Movimentos"))
    }

    @Test
    fun failedDark() = capture(
        CategoryDetailUiState(month = DetailMonth, loaded = true, failed = true, category = Groceries),
        ThemeMode.DARK,
        "category_detail_failed_dark",
    ) {
        compose.onNodeWithText("Não consegui calcular a análise. Tenta outra vez daqui a pouco.").assertIsDisplayed()
    }

    @Test
    fun budgetSheetDark() = capture(sampleDetailState(), ThemeMode.DARK, "budget_sheet_dark") {
        compose.onNodeWithText("Orçamento").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntilAtLeastOneExists(hasText("Gravar"))
    }

    @Test
    fun budgetSheetWithBudgetLight() = capture(sampleDetailState(NearBudget), ThemeMode.LIGHT, "budget_sheet_light") {
        compose.onNodeWithText("Orçamento").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntilAtLeastOneExists(hasText("Remover orçamento"))
    }

    private fun capture(state: CategoryDetailUiState, mode: ThemeMode, name: String, before: () -> Unit = {}) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                backStack = rememberNavBackStack(HomeRoute, CategoryDetailRoute(Groceries.id, DetailMonth) as NavKey),
                home = staticHome(),
                categoryDetail = staticCategoryDetail(state),
            )
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
