package pt.walintel.core.importing

import pt.walintel.core.rules.RuleSpec
import pt.walintel.core.rules.categoryFor
import pt.walintel.core.rules.sortedForMatching
import pt.walintel.core.statement.InvalidRow
import pt.walintel.core.statement.ParsedDescription
import pt.walintel.core.statement.ParsedStatement
import pt.walintel.core.statement.StatementRow
import pt.walintel.core.statement.UnknownFormatException
import pt.walintel.core.statement.key
import pt.walintel.core.statement.parseDescription
import pt.walintel.core.statement.parseStatement
import pt.walintel.core.text.normalize
import pt.walintel.core.xlsx.XlsxException
import pt.walintel.core.xlsx.XlsxReader

enum class ImportError { NOT_XLSX, UNKNOWN_FORMAT, EMPTY, NOTHING_READABLE }

class ImportException(val error: ImportError) : Exception(error.name)

fun readStatement(bytes: ByteArray): ParsedStatement {
    val sheet = try {
        XlsxReader.readFirstSheet(bytes)
    } catch (e: XlsxException) {
        throw ImportException(ImportError.NOT_XLSX)
    }
    val statement = try {
        parseStatement(sheet)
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
        val parsed = parseDescription(row.description, row.amountCents)
        val categoryId = categoryFor(parsed, normalize(row.description), sortedRules)
        planned += PlannedTransaction(row, key, parsed, categoryId)
    }
    return ImportPlan(planned, duplicates, statement.invalid)
}
