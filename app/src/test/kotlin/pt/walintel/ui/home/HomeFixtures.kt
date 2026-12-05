package pt.walintel.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.BudgetProgress
import pt.walintel.categorizing.RuleLearner
import pt.walintel.core.analysis.Pace
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.summary.categoryBars
import pt.walintel.core.tips.PaceBasis
import pt.walintel.core.tips.Tip
import pt.walintel.data.BudgetRepository
import pt.walintel.data.PersonRepository
import pt.walintel.data.RecurringRepository
import pt.walintel.data.RefundRepository
import pt.walintel.data.RuleRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TipRepository
import pt.walintel.core.summary.SummaryItem
import pt.walintel.core.summary.summarizeMonth
import pt.walintel.core.testing.xlsxOf
import pt.walintel.data.CategoryRepository
import pt.walintel.data.ImportRepository
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.ui.settings.DefaultCategoryEntities
import pt.walintel.ui.transactions.Groceries
import pt.walintel.ui.transactions.Restaurants
import pt.walintel.ui.transactions.Sports
import pt.walintel.ui.transactions.SampleCategories
import pt.walintel.ui.transactions.sampleItems
import pt.walintel.update.memorySettings
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.YearMonth

// Synthetic data only: the r1–r3 statement lines of task 7 and invented merchants.

private val Header = listOf(
    "Data Movimento", "Data Valor", "Descrição", "Valor", "Saldo após Movimento", "Tipo",
    "Nome do Ordenante", "NIB/IBAN/Conta do Ordenante", "Nome do Beneficiário",
    "Descritivo1", "Descritivo2", "Referência",
)

internal fun statementLine(date: String, desc: String, amount: String, balance: String): List<String?> =
    listOf(date, date, desc, amount, balance, null, null, null, null, null, null, null)

internal val R1 = statementLine("29/11/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-32,00 €", "1.168,00 €")
internal val R2 = statementLine("28/11/2026", "IPS/R123-FULANO DE TAL", "50,00 €", "1.200,00 €")
internal val R3 = statementLine("28/11/2026", "COMPRA UBER    EATS 123456/01", "-30,00 €", "1.150,00 €")

/** An October groceries purchase on the 2nd, so October compares with November (40 € by day 29). */
internal val OctoberLine = statementLine("02/10/2026", "COMPRA CONTINENTE BAIXA 123456/01", "-40,00 €", "1.180,00 €")

/** A September movement, so October is left empty between it and r1–r3. */
internal val SeptemberLine = statementLine("15/09/2026", "COMPRA LOJA FICTICIA 123456/01", "-20,00 €", "1.180,00 €")

internal fun statementOf(vararg rows: List<String?>): ByteArray = xlsxOf(listOf(Header) + rows)

/**
 * The analysis over [db], with the [settings] in memory. Its shared flows live in [appScope], which
 * the test cancels before closing [db] (see `closeAfterViewModels`).
 */
internal fun analysisRepository(
    db: WalIntelDatabase,
    appScope: CoroutineScope,
    settings: SettingsRepository = memorySettings(),
) = AnalysisRepository(
    TransactionRepository(db),
    CategoryRepository(db),
    BudgetRepository(db.budgetDao()),
    RefundRepository(db, RuleLearner(db, RuleRepository(db, TestClock))),
    PersonRepository(db, RuleLearner(db, RuleRepository(db, TestClock))),
    RecurringRepository(db.recurringStateDao()),
    TipRepository(db.dismissedTipDao(), TestClock),
    settings,
    appScope,
    Dispatchers.Default,
)

/**
 * A view model over [db] owned by [store], so clearing the store stops its queries; the shared
 * analysis lives in [appScope].
 */
internal fun homeViewModel(store: ViewModelStore, db: WalIntelDatabase, appScope: CoroutineScope): HomeViewModel =
    ViewModelProvider.create(
        store,
        viewModelFactory {
            initializer {
                HomeViewModel(
                    TransactionRepository(db),
                    CategoryRepository(db),
                    analysisRepository(db, appScope),
                    TipRepository(db.dismissedTipDao(), TestClock),
                    ImportRepository(db),
                    HomeClock,
                    Dispatchers.Default,
                )
            }
        },
    )[HomeViewModel::class]

internal val November: YearMonth = YearMonth.of(2026, 11)

internal val HomeToday: LocalDate = LocalDate.of(2026, 12, 2)

internal val HomeClock: Clock = Clock.fixed(HomeToday.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)

/**
 * November with the sample movements of the movements tab (salary, three categories,
 * uncategorized); [extra] adds more, e.g. a refund.
 */
internal fun sampleHomeState(vararg extra: SummaryItem): HomeUiState {
    val items = sampleItems().map { SummaryItem(it.transaction.amountCents, it.category?.id, it.category?.type) } + extra
    val summary = summarizeMonth(items)
    return HomeUiState(
        hasData = true,
        month = November,
        firstMonth = YearMonth.of(2026, 9),
        lastMonth = November,
        balanceCents = 431_240,
        balanceDate = LocalDate.of(2026, 11, 29),
        summary = summary,
        categories = SampleCategories.associateBy { it.id },
        uncategorizedCount = 2,
        pages = mapOf(November to MonthPage(summary, hasMovements = true, recent = sampleItems().take(3))),
        loaded = true,
        today = HomeToday,
    )
}

/**
 * [sampleHomeState] with everything Início can show for a month: the pace against October (13%
 * less), averages on the bars (Supermercado above its average, Desporto on it), three budgets
 * (fine, near the limit, over it) and a pace tip.
 */
internal fun fullHomeState(): HomeUiState {
    val state = sampleHomeState()
    val summary = state.summary!!
    // Day 29: 72,70 € so far (a step on the 26th, the gym); October had 83,80 € by then.
    val current = List(30) { day ->
        when {
            day < 25 -> 600L + day * 80
            day < 28 -> 6_030L
            else -> 7_270L
        }
    }
    val previous = List(31) { day -> 300L + day * 289 }
    val page = MonthPage(
        summary = summary,
        hasMovements = true,
        bars = categoryBars(
            summary.expenses,
            summary.outCents,
            averages = mapOf(Groceries.id to 1_900L, Restaurants.id to 2_000L, Sports.id to 3_500L),
        ),
        pace = Pace(day = 29, spentCents = 7_270, previousCents = 8_380, changePercent = -13),
        dailyCumulative = current,
        previousDailyCumulative = previous,
        budgets = listOf(
            BudgetProgress(Groceries.id, 2_350, 2_800),
            BudgetProgress(Restaurants.id, 1_240, 6_000),
            BudgetProgress(Sports.id, 3_500, 3_000),
        ),
        tip = Tip.Pace(Restaurants.id, 1_240, 1_000, PaceBasis.PREVIOUS_MONTH, daysLeft = 1, month = November),
        toLinkCount = 2,
        people = listOf("Mãe" to 2_340L, "Pai" to -1_200L),
        recent = sampleItems().take(3),
    )
    return state.copy(pages = mapOf(November to page), lastImportDate = LocalDate.of(2026, 11, 30))
}

/**
 * A 50 € refund from the restaurant, more than was spent there: Restaurantes ends up in the green.
 */
internal val RestaurantRefund = SummaryItem(5_000, Restaurants.id, CategoryType.EXPENSE)

/** A month with no movements. */
internal val emptyPage = MonthPage(summarizeMonth(emptyList()), hasMovements = false)

/**
 * November with eleven expense categories (so eight bars, «Por classificar» and «Outras»), the
 * largest in the green because refunds beat the spending, and more going out than coming in.
 */
internal fun manyCategoriesState(): HomeUiState {
    val expenses = DefaultCategoryEntities.filter { it.type == CategoryType.EXPENSE }.take(11)
    val items = buildList {
        add(SummaryItem(90_000, DefaultCategoryEntities.first { it.type == CategoryType.INCOME }.id, CategoryType.INCOME))
        expenses.forEachIndexed { i, c -> add(SummaryItem(-(30_000L - i * 2_500), c.id, CategoryType.EXPENSE)) }
        add(SummaryItem(-4_200, null, null))
        // Refunds far above the spending in the last category: the largest bar, in the green.
        add(SummaryItem(40_000, expenses.last().id, CategoryType.EXPENSE))
    }
    val summary = summarizeMonth(items)
    return sampleHomeState().copy(
        summary = summary,
        categories = DefaultCategoryEntities.associateBy { it.id },
        uncategorizedCount = 1,
        pages = mapOf(November to MonthPage(summary, hasMovements = true, recent = sampleItems().take(3))),
    )
}

internal fun emptyHomeState() = HomeUiState(
    hasData = false,
    month = null,
    firstMonth = null,
    lastMonth = null,
    balanceCents = null,
    balanceDate = null,
    summary = null,
    categories = emptyMap(),
    uncategorizedCount = 0,
    loaded = true,
    today = HomeToday,
)

/** The home screen showing [state], with no view model (so no Hilt), for shell tests. */
internal fun staticHome(
    state: HomeUiState = sampleHomeState(),
): @Composable (PaddingValues, HomeNavigation) -> Unit = { padding, nav ->
    HomeScreen(
        state = state,
        contentPadding = padding,
        onShowMonth = {},
        onOpenSettings = nav.openSettings,
        onOpenTransactions = nav.openTransactions,
        onImport = {},
        onOpenCategory = nav.openCategory,
        onOpenAnalysis = nav.openAnalysis,
        onOpenSettle = nav.openSettle,
        onOpenTransaction = nav.openTransaction,
    )
}
