package pt.walintel.core.statement

import pt.walintel.core.text.descriptionKey
import pt.walintel.core.text.normalize
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private const val HEADER_SEARCH_ROWS = 30
private val CARD_HEADER = listOf("DATA OPERACAO", "DATA VALOR", "DESCRICAO", "MONTANTE")
private val DMY_DASH = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT)
private val EUR_SUFFIX = Regex("""\s*EUR$""", RegexOption.IGNORE_CASE)

private fun parseCardDate(s: String): LocalDate? =
    try {
        LocalDate.parse(s, DMY_DASH)
    } catch (e: Exception) {
        parseDate(s)
    }

private fun parseCardAmount(s: String): Long? = parseAmountCents(s.replace(EUR_SUFFIX, ""))

/**
 * Parses the meal card `.xls` statement: title rows, then the header
 * `Data Operação | Data Valor | Descrição | Montante`, then movements, newest first.
 * The file has no balance column, so [StatementRow.balanceAfterCents] is 0 (computed on import).
 */
fun parseCardStatement(sheet: List<List<String?>>): ParsedStatement {
    var headerIndex = -1
    var columns: List<Int> = emptyList()
    for (index in 0 until minOf(HEADER_SEARCH_ROWS, sheet.size)) {
        val names = sheet[index].map { normalize(clean(it)) }
        val found = CARD_HEADER.map { names.indexOf(it) }
        if (found.all { it >= 0 }) {
            headerIndex = index
            columns = found
            break
        }
    }
    if (headerIndex < 0) throw UnknownFormatException()
    val (bookingCol, valueCol, descriptionCol, amountCol) = columns

    val rows = ArrayList<StatementRow>()
    val invalid = ArrayList<InvalidRow>()
    for (index in headerIndex + 1 until sheet.size) {
        val cells = sheet[index]
        if (cells.all { clean(it).isEmpty() }) continue
        val sheetRow = index + 1
        fun cell(i: Int): String = clean(cells.getOrNull(i))

        val bookingRaw = cell(bookingCol)
        val booking = parseCardDate(bookingRaw)
        if (booking == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.DATE, bookingRaw)
            continue
        }
        val valueRaw = cell(valueCol)
        val value = if (valueRaw.isEmpty()) booking else parseCardDate(valueRaw)
        if (value == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.DATE, valueRaw)
            continue
        }
        val amountRaw = cell(amountCol)
        val amount = parseCardAmount(amountRaw)
        if (amount == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.AMOUNT, amountRaw)
            continue
        }
        rows += StatementRow(
            bookingDate = booking,
            valueDate = value,
            description = cell(descriptionCol),
            amountCents = amount,
            balanceAfterCents = 0,
            ordererName = null,
            ordererAccount = null,
            beneficiaryName = null,
            descriptor1 = null,
            descriptor2 = null,
            reference = null,
            sheetRow = sheetRow,
            account = Account.MEAL_CARD,
        )
    }
    return ParsedStatement(withOccurrences(rows), invalid, Account.MEAL_CARD)
}

/**
 * Numbers identical rows from the bottom of the file (the oldest) upwards, so that a newer file
 * with more rows on top keeps the same keys for the rows already seen.
 */
private fun withOccurrences(rows: List<StatementRow>): List<StatementRow> {
    val counts = HashMap<List<Any>, Int>()
    val occurrence = IntArray(rows.size)
    for (i in rows.indices.reversed()) {
        val row = rows[i]
        val identity = listOf(row.bookingDate, row.valueDate, descriptionKey(row.description), row.amountCents)
        val n = counts.getOrDefault(identity, 0)
        counts[identity] = n + 1
        occurrence[i] = n
    }
    return rows.mapIndexed { i, row -> row.copy(occurrence = occurrence[i]) }
}
