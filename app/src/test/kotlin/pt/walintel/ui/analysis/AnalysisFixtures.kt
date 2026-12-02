package pt.walintel.ui.analysis

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import pt.walintel.analysis.AnalysisInputs
import pt.walintel.analysis.computeAnalysis
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.tips.TipThresholds
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.testTransaction
import pt.walintel.ui.settings.DefaultCategoryEntities
import java.time.YearMonth

// Synthetic data only: invented merchants and people.

private val AnalysisNovember: YearMonth = YearMonth.of(2026, 11)

private fun categoryId(name: String): Long = DefaultCategoryEntities.first { it.name == name }.id

/**
 * Six months (June to November 2026) of an invented account: the salary, rent, groceries, meals,
 * coffees, a streaming service that went up 9% in November, the gym, a phone plan, bets now and
 * then,
 * and money from friends (one transfer linked to a dinner, one not yet). Balances follow the
 * amounts, so the balance line is a real one.
 */
internal fun sampleTransactions(): List<TransactionEntity> {
    val groceries = categoryId("Supermercado")
    val meals = categoryId("Refeições")
    val home = categoryId("Casa e contas")
    val subscriptions = categoryId("Subscrições")
    val leisure = categoryId("Lazer e saídas")
    val betting = categoryId("Apostas")
    val salary = categoryId("Ordenado")
    val out = ArrayList<TransactionEntity>()
    fun add(t: TransactionEntity) {
        out += t
    }
    for (back in 5 downTo 0) {
        val month = AnalysisNovember.minusMonths(back.toLong())
        val m = month.monthValue
        fun day(d: Int) = month.atDay(d.coerceAtMost(month.lengthOfMonth()))
        add(testTransaction("ORDENADO EMPRESA FICTICIA", 145_000, day(1), merchant = "EMPRESA FICTICIA", categoryId = salary).copy(kind = TransactionKind.SALARY))
        add(testTransaction("DD RENDA CASA", -55_000, day(2), merchant = "SENHORIO FICTICIO", categoryId = home).copy(kind = TransactionKind.DIRECT_DEBIT))
        val streaming = if (month == AnalysisNovember) -1_199L else -1_099L
        add(testTransaction("DD STREAMING", streaming, day(4), merchant = "STREAMING", categoryId = subscriptions).copy(kind = TransactionKind.DIRECT_DEBIT))
        add(testTransaction("COMPRA GINASIO", -3_000, day(5), merchant = "GINASIO", categoryId = leisure))
        add(testTransaction("DD OPERADORA", -1_500, day(7), merchant = "OPERADORA", categoryId = home).copy(kind = TransactionKind.DIRECT_DEBIT))
        add(testTransaction("DD SEGURO", -2_200, day(9), merchant = "SEGURO FICTICIO", categoryId = home).copy(kind = TransactionKind.DIRECT_DEBIT))
        // Groceries every few days, more on Saturdays.
        var d = 3
        var i = 0
        while (d <= month.lengthOfMonth() - 1) {
            val date = day(d)
            val saturday = date.dayOfWeek.value == 6
            val amount = if (saturday) -(6_500L + (m * 37 + i * 113) % 2_400) else -(1_800L + (m * 53 + i * 71) % 1_500)
            add(testTransaction("COMPRA MERCADO $i", amount, date, merchant = if (i % 3 == 0) "PINGO DOCE" else "CONTINENTE", categoryId = groceries))
            d += if (saturday) 3 else 2
            i++
        }
        for (k in 0 until 4) {
            add(testTransaction("COMPRA TASCA $k", -(1_150L + k * 230 + m * 11), day(6 + k * 6), merchant = "TASCA DO BAIRRO", categoryId = meals))
        }
        for (k in 0 until 9) {
            add(testTransaction("COMPRA CAFE $k", -(110L + (k % 3) * 40), day(2 + k * 3), merchant = "CAFE CENTRAL"))
        }
        if (m % 2 == 0 || month == AnalysisNovember) {
            add(testTransaction("APOSTA FICTICIA", -2_000, day(12), merchant = "APOSTAS FICTICIAS", categoryId = betting))
        }
        if (month == AnalysisNovember) {
            add(testTransaction("PREMIO APOSTA FICTICIA", 3_500, day(20), merchant = "APOSTAS FICTICIAS", categoryId = betting))
            add(testTransaction("TRF IPS FULANO DE TAL", 2_400, day(19), merchant = "FULANO DE TAL", counterparty = "FULANO DE TAL").copy(kind = TransactionKind.TRANSFER_IN))
            add(testTransaction("TRF IPS BELTRANO", 1_500, day(24), merchant = "BELTRANO", counterparty = "BELTRANO").copy(kind = TransactionKind.TRANSFER_IN))
        }
    }
    // November stops on the 26th, as if the statement was exported then.
    val sorted = out.filter { it.bookingDate <= AnalysisNovember.atDay(26) }.sortedBy { it.bookingDate }
    var balance = 210_000L
    return sorted.mapIndexed { index, t ->
        balance += t.amountCents
        t.copy(id = index + 1L, balanceAfterCents = balance)
    }
}

/** The analysis of November over [sampleTransactions], with fixed costs in every state. */
internal fun sampleAnalysis() = sampleTransactions().let { transactions ->
    val dinnerTransfer = transactions.first { it.merchant == "FULANO DE TAL" }.id
    val dinner = transactions.last { it.merchant == "TASCA DO BAIRRO" && it.bookingDate < AnalysisNovember.atDay(19) }.id
    computeAnalysis(
        AnalysisNovember,
        AnalysisInputs(
            transactions = transactions,
            categories = DefaultCategoryEntities,
            budgets = emptyMap(),
            links = mapOf(dinnerTransfer to dinner),
            recurringStates = mapOf(
                "M:SENHORIO FICTICIO" to RecurringState.CONFIRMED,
                "M:STREAMING" to RecurringState.CONFIRMED,
                "M:GINASIO" to RecurringState.CONFIRMED,
                "M:SEGURO FICTICIO" to RecurringState.IGNORED,
            ),
            dismissed = emptySet(),
            thresholds = TipThresholds(),
        ),
    )
}

internal fun sampleAnalysisState() = AnalysisUiState(
    loaded = true,
    hasData = true,
    month = AnalysisNovember,
    firstMonth = AnalysisNovember.minusMonths(5),
    lastMonth = AnalysisNovember,
    analysis = sampleAnalysis(),
)

internal fun emptyAnalysisState() = AnalysisUiState(loaded = true, hasData = false)

/** Análise showing [state], with no view model (so no Hilt), for shell tests and screenshots. */
internal fun staticAnalysis(
    state: AnalysisUiState = sampleAnalysisState(),
    recapCard: @Composable (Modifier) -> Unit = {},
): @Composable (PaddingValues, AnalysisNavigation) -> Unit = { padding, nav ->
    AnalysisScreen(
        state = state,
        contentPadding = padding,
        onShowMonth = {},
        onOpenSettings = nav.openSettings,
        onImport = {},
        onOpenTransactions = nav.openTransactions,
        onOpenCategory = nav.openCategory,
        recapCard = recapCard,
    )
}
