package pt.walintel.core.importing

import pt.walintel.core.rules.RuleSpec
import pt.walintel.core.rules.categoryFor
import pt.walintel.core.rules.sortedForMatching
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.InvalidRow
import pt.walintel.core.statement.ParsedDescription
import pt.walintel.core.statement.ParsedStatement
import pt.walintel.core.statement.StatementRow
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.statement.UnknownFormatException
import pt.walintel.core.statement.key
import pt.walintel.core.statement.parseCardStatement
import pt.walintel.core.statement.parseDescription
import pt.walintel.core.statement.parseStatement
import pt.walintel.core.text.normalize
import pt.walintel.core.xls.XlsException
import pt.walintel.core.xls.XlsReader
import pt.walintel.core.xls.isXls
import pt.walintel.core.xlsx.XlsxException
import pt.walintel.core.xlsx.XlsxReader

enum class ImportError { NOT_SPREADSHEET, UNKNOWN_FORMAT, EMPTY, NOTHING_READABLE }

class ImportException(val error: ImportError) : Exception(error.name)

private fun isZip(bytes: ByteArray): Boolean =
    bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
        bytes[2] == 3.toByte() && bytes[3] == 4.toByte()

/** Picks the format by content: `.xls` is the meal card, `.xlsx` (a zip) the checking account. */
fun readStatement(bytes: ByteArray): ParsedStatement {
    val statement = try {
        when {
            isXls(bytes) -> parseCardStatement(XlsReader.readFirstSheet(bytes))
            isZip(bytes) -> parseStatement(XlsxReader.readFirstSheet(bytes))
            else -> throw ImportException(ImportError.NOT_SPREADSHEET)
        }
    } catch (e: XlsException) {
        throw ImportException(ImportError.NOT_SPREADSHEET)
    } catch (e: XlsxException) {
        throw ImportException(ImportError.NOT_SPREADSHEET)
    } catch (e: UnknownFormatException) {
        throw ImportException(ImportError.UNKNOWN_FORMAT)
    }
    if (statement.rows.isEmpty()) {
        throw ImportException(
            if (statement.invalid.isEmpty()) ImportError.EMPTY else ImportError.NOTHING_READABLE,
        )
    }
    return statement
}

data class PlannedTransaction(
    val row: StatementRow,
    val key: String,
    val parsed: ParsedDescription,
    val categoryId: Long?,
)

data class ImportPlan(
    val newRows: List<PlannedTransaction>,
    val duplicates: Int,
    val invalid: List<InvalidRow>,
) {
    val categorized: Int get() = newRows.count { it.categoryId != null }
}

fun planImport(
    statement: ParsedStatement,
    existingKeys: Set<String>,
    rules: List<RuleSpec>,
): ImportPlan {
    val sortedRules = rules.sortedForMatching()
    val seen = HashSet<String>()
    var duplicates = 0
    val planned = ArrayList<PlannedTransaction>()
    for (row in statement.rows) {
        val key = row.key()
        if (key in existingKeys || !seen.add(key)) {
            duplicates++
            continue
        }
        val parsed = when (row.account) {
            Account.CHECKING -> parseDescription(row.description, row.amountCents)
            Account.MEAL_CARD -> ParsedDescription(
                kind = if (row.amountCents < 0) TransactionKind.PURCHASE else TransactionKind.MEAL_CARD_LOAD,
                merchant = normalize(row.description),
                counterparty = null,
                code = null,
            )
        }
        val categoryId = categoryFor(parsed, normalize(row.description), sortedRules)
        planned += PlannedTransaction(row, key, parsed, categoryId)
    }
    return ImportPlan(planned, duplicates, statement.invalid)
}
