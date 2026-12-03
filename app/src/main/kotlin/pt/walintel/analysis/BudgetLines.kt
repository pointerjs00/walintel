package pt.walintel.analysis

import kotlinx.coroutines.flow.first
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.tips.budgetAlerts
import pt.walintel.data.BudgetRepository
import pt.walintel.data.CategoryRepository
import pt.walintel.data.TransactionRepository
import java.time.YearMonth
import javax.inject.Inject

/** A budget that a month has used 80% or more of: «Refeições: 84% do orçamento». */
data class BudgetLine(val categoryName: String, val percent: Int)

/** The budget lines of a month, highest first. The seam between the import summary and the data. */
fun interface BudgetLines {
    suspend fun of(month: YearMonth): List<BudgetLine>
}

/**
 * [BudgetLines] read straight from the database (not the shared analysis, which may still hold
 * the values from before an import), with the same meaning of spending as the month summary.
 */
class StoredBudgetLines @Inject constructor(
    private val transactions: TransactionRepository,
    private val categories: CategoryRepository,
    private val budgets: BudgetRepository,
) : BudgetLines {
    override suspend fun of(month: YearMonth): List<BudgetLine> {
        val limits = budgets.observeAll().first()
        if (limits.isEmpty()) return emptyList()
        // Archived categories too: their movements still count, as in the analysis.
        val byId = categories.observeAll(includeArchived = true).first().associateBy { it.id }
        val movements = transactions.observeMonth(month).first().map { it.transaction }.toMovements(byId)
        // Budgets limit spending: only expense categories have lines, as on Início.
        val expenseLimits = limits.filterKeys { byId[it]?.type == CategoryType.EXPENSE }
        return budgetAlerts(movements, expenseLimits, month).map { alert ->
            BudgetLine(byId.getValue(alert.categoryId).name, alert.percent)
        }
    }
}
