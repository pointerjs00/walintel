package pt.walintel.ui.importing

import pt.walintel.analysis.BudgetLine
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.InvalidReason
import pt.walintel.core.statement.InvalidRow
import pt.walintel.importing.ImportResult
import java.time.LocalDate

internal fun importResult(
    added: Int,
    duplicates: Int,
    categorized: Int,
    invalid: List<InvalidRow> = emptyList(),
    account: Account = Account.CHECKING,
) = ImportResult(
    importId = 1,
    read = added + duplicates,
    added = added,
    duplicates = duplicates,
    categorized = categorized,
    invalid = invalid,
    from = LocalDate.of(2026, 11, 1),
    to = LocalDate.of(2026, 11, 30),
    account = account,
)

internal val SampleDone = ImportUiState.Done(
    importResult(
        added = 12,
        duplicates = 3,
        categorized = 9,
        invalid = listOf(InvalidRow(7, InvalidReason.AMOUNT, "abc")),
    ),
)

/** [SampleDone] with two budgets at or above 80% in the month of the import. */
internal val SampleDoneWithBudgets = SampleDone.copy(
    budgets = listOf(BudgetLine("Supermercado", 112), BudgetLine("Refeições", 84)),
)

/** A meal card import, nothing left to classify. */
internal val SampleDoneMealCard = ImportUiState.Done(
    importResult(added = 12, duplicates = 3, categorized = 12, account = Account.MEAL_CARD),
)
