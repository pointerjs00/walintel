package pt.walintel.ui.transactions

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.Direction
import pt.walintel.data.TransactionFilter
import pt.walintel.ui.captureScreen
import pt.walintel.ui.home.staticHome
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.TransactionsRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.theme.ThemeMode
import java.time.YearMonth

/** The movements screen inside the app shell (floating bar included), as on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class TransactionsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val months = listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11))

    private val listState = TransactionsUiState(
        groups = groupByDay(sampleItems()),
        uncategorizedCount = 2,
        months = months,
        categories = SampleCategories,
        today = Today,
        loaded = true,
    )

    @Test
    fun listDark() = capture(listState, ThemeMode.DARK, "transactions_list_dark")

    @Test
    fun listLight() = capture(listState, ThemeMode.LIGHT, "transactions_list_light")

    @Test
    fun listFilteredDark() = capture(
        listState.copy(
            groups = groupByDay(sampleItems().filter { it.category == null }),
            filter = TransactionFilter(uncategorizedOnly = true),
        ),
        ThemeMode.DARK,
        "transactions_list_uncategorized_dark",
    )

    /** Análise's «por ligar»: its own chip first, ready to be taken off. */
    @Test
    fun listToLinkDark() = capture(
        listState.copy(
            groups = groupByDay(sampleItems().filter { it.category == null && it.transaction.amountCents > 0 }),
            filter = TransactionFilter(
                uncategorizedOnly = true,
                direction = Direction.IN,
                excludeKinds = setOf(TransactionKind.SALARY),
                unlinkedOnly = true,
            ),
        ),
        ThemeMode.DARK,
        "transactions_list_to_link_dark",
    )

    @Test
    fun noResultsDark() = capture(
        listState.copy(
            groups = emptyList(),
            filter = TransactionFilter(text = "farmacia", direction = Direction.OUT),
        ),
        ThemeMode.DARK,
        "transactions_no_results_dark",
    )

    @Test
    fun noDataDark() = capture(
        TransactionsUiState(today = Today, loaded = true),
        ThemeMode.DARK,
        "transactions_no_data_dark",
    )

    @Test
    fun categoryPickerDark() = capture(
        listState.copy(filter = TransactionFilter(categoryId = Groceries.id)),
        ThemeMode.DARK,
        "transactions_category_picker_dark",
    ) {
        compose.onAllNodesWithText("Supermercado")[0].performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun selectingDark() = capture(listState, ThemeMode.DARK, "transactions_selecting_dark", selection = setOf(2L, 3L, 4L))

    @Test
    fun selectingLight() = capture(listState, ThemeMode.LIGHT, "transactions_selecting_light", selection = setOf(2L, 3L, 4L))

    @Test
    fun selectingManyDark() = capture(
        listState,
        ThemeMode.DARK,
        "transactions_selecting_many_dark",
        selection = (1L..6L).toSet() + (100L..105L),
    )

    private fun capture(
        state: TransactionsUiState,
        mode: ThemeMode,
        name: String,
        selection: Set<Long> = emptySet(),
        before: () -> Unit = {},
    ) {
        compose.setContent {
            WalIntelRoot(
                mode = mode,
                home = staticHome(),
                backStack = rememberNavBackStack(HomeRoute, TransactionsRoute(state.filter)),
                transactions = staticTransactions(selection) { state },
            )
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        captureScreen(name)
    }
}
