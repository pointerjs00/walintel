package pt.walintel.core.statement

import pt.walintel.core.text.descriptionKey
import pt.walintel.core.text.normalize
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class StatementRow(
    val bookingDate: LocalDate,
    val valueDate: LocalDate,
    val description: String,
    val amountCents: Long,
    val balanceAfterCents: Long,
    val ordererName: String?,
    val ordererAccount: String?,
    val beneficiaryName: String?,
    val descriptor1: String?,
    val descriptor2: String?,
    val reference: String?,
    val sheetRow: Int,
    val account: Account = Account.CHECKING,
    /** Meal card only: index among identical rows, counted from the oldest (bottom of the file). */
    val occurrence: Int = 0,
)

enum class Account { CHECKING, MEAL_CARD }

/** The CHECKING key must never change: stored transactions are matched against it. */
fun StatementRow.key(): String = when (account) {
    Account.CHECKING -> "$bookingDate|$valueDate|${descriptionKey(description)}|$amountCents|$balanceAfterCents"
    Account.MEAL_CARD -> "MC|$bookingDate|$valueDate|${descriptionKey(description)}|$amountCents|$occurrence"
}

enum class InvalidReason { DATE, AMOUNT, BALANCE }

data class InvalidRow(val sheetRow: Int, val reason: InvalidReason, val raw: String)

data class ParsedStatement(
    val rows: List<StatementRow>,
    val invalid: List<InvalidRow>,
    val account: Account = Account.CHECKING,
)

class UnknownFormatException : Exception("Unrecognised bank statement format")

private val DMY = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val EXCEL_EPOCH = LocalDate.of(1899, 12, 30)
private val SERIAL = Regex("\\d+(\\.\\d+)?")

internal fun clean(s: String?): String = s?.replace('\u00A0', ' ')?.trim().orEmpty()

private const val MAX_NUMBER_LENGTH = 32
private const val MIN_SERIAL = 36526L // 2000-01-01
private const val MAX_SERIAL = 73050L // 2099-12-31
private val RAW_NUMBER = Regex("""[+-]?\d+(\.\d+)?""")
private val PT_NUMBER = Regex("""[+-]?(\d{1,3}(\.\d{3})+|\d+)(,\d+)?""")

fun parseDate(s: String?): LocalDate? {
    val t = clean(s)
    if (t.isEmpty() || t.length > MAX_NUMBER_LENGTH) return null
    return try {
        when {
            SERIAL.matches(t) -> {
                val days = BigDecimal(t).toBigInteger().longValueExact()
                if (days in MIN_SERIAL..MAX_SERIAL) EXCEL_EPOCH.plusDays(days) else null
            }
            t.contains('/') -> LocalDate.parse(t, DMY)
            else -> LocalDate.parse(t)
        }
    } catch (e: Exception) {
        null
    }
}

fun parseAmountCents(s: String?): Long? {
    val t = clean(s)
    if (t.isEmpty() || t.length > MAX_NUMBER_LENGTH) return null
    val number = if (t.contains(',') || t.contains('€')) {
        val pt = t.replace("€", "").replace(" ", "")
        // In Portuguese mode a dot is only a thousands separator (groups of exactly 3 digits).
        if (!PT_NUMBER.matches(pt)) return null
        pt.replace(".", "").replace(',', '.')
    } else {
        if (!RAW_NUMBER.matches(t)) return null
        t
    }
    return try {
        BigDecimal(number).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    } catch (e: Exception) {
        null
    }
}

private enum class Col {
    BOOKING_DATE, VALUE_DATE, DESCRIPTION, AMOUNT, BALANCE,
    ORDERER_NAME, ORDERER_ACCOUNT, BENEFICIARY_NAME, DESCRIPTOR1, DESCRIPTOR2, REFERENCE,
}

private val HEADER_NAMES = mapOf(
    "DATA MOVIMENTO" to Col.BOOKING_DATE,
    "DATA VALOR" to Col.VALUE_DATE,
    "DESCRICAO" to Col.DESCRIPTION,
    "VALOR" to Col.AMOUNT,
    "SALDO APOS MOVIMENTO" to Col.BALANCE,
    "NOME DO ORDENANTE" to Col.ORDERER_NAME,
    "NIB/IBAN/CONTA DO ORDENANTE" to Col.ORDERER_ACCOUNT,
    "NOME DO BENEFICIARIO" to Col.BENEFICIARY_NAME,
    "DESCRITIVO1" to Col.DESCRIPTOR1,
    "DESCRITIVO2" to Col.DESCRIPTOR2,
    "REFERENCIA" to Col.REFERENCE,
)

private val REQUIRED = setOf(Col.BOOKING_DATE, Col.DESCRIPTION, Col.AMOUNT, Col.BALANCE)

private val FIXED_POSITIONS = mapOf(
    Col.BOOKING_DATE to 0, Col.VALUE_DATE to 1, Col.DESCRIPTION to 2, Col.AMOUNT to 3, Col.BALANCE to 4,
    Col.ORDERER_NAME to 6, Col.ORDERER_ACCOUNT to 7, Col.BENEFICIARY_NAME to 8,
    Col.DESCRIPTOR1 to 9, Col.DESCRIPTOR2 to 10, Col.REFERENCE to 11,
)

fun parseStatement(sheet: List<List<String?>>): ParsedStatement {
    val first = sheet.firstOrNull() ?: throw UnknownFormatException()

    val headerMap = HashMap<Col, Int>()
    first.forEachIndexed { i, cell ->
        HEADER_NAMES[normalize(clean(cell))]?.let { headerMap.putIfAbsent(it, i) }
    }
    val hasHeader = headerMap.keys.containsAll(REQUIRED)
    val columns: Map<Col, Int>
    val firstDataIndex: Int
    if (hasHeader) {
        columns = headerMap
        firstDataIndex = 1
    } else if (parseDate(first.getOrNull(0)) != null && parseAmountCents(first.getOrNull(3)) != null) {
        columns = FIXED_POSITIONS
        firstDataIndex = 0
    } else {
        throw UnknownFormatException()
    }

    val rows = ArrayList<StatementRow>()
    val invalid = ArrayList<InvalidRow>()
    for (index in firstDataIndex until sheet.size) {
        val cells = sheet[index]
        if (cells.all { clean(it).isEmpty() }) continue
        val sheetRow = index + 1
        fun cell(c: Col): String? = columns[c]?.let { clean(cells.getOrNull(it)) }
        fun optional(c: Col): String? = cell(c)?.ifEmpty { null }

        val bookingRaw = cell(Col.BOOKING_DATE).orEmpty()
        val booking = parseDate(bookingRaw)
        if (booking == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.DATE, bookingRaw)
            continue
        }
        val valueRaw = optional(Col.VALUE_DATE)
        val value = if (valueRaw == null) booking else parseDate(valueRaw)
        if (value == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.DATE, valueRaw.orEmpty())
            continue
        }
        val amountRaw = cell(Col.AMOUNT).orEmpty()
        val amount = parseAmountCents(amountRaw)
        if (amount == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.AMOUNT, amountRaw)
            continue
        }
        val balanceRaw = cell(Col.BALANCE).orEmpty()
        val balance = parseAmountCents(balanceRaw)
        if (balance == null) {
            invalid += InvalidRow(sheetRow, InvalidReason.BALANCE, balanceRaw)
            continue
        }
        rows += StatementRow(
            bookingDate = booking,
            valueDate = value,
            description = cell(Col.DESCRIPTION).orEmpty(),
            amountCents = amount,
            balanceAfterCents = balance,
            ordererName = optional(Col.ORDERER_NAME),
            ordererAccount = optional(Col.ORDERER_ACCOUNT),
            beneficiaryName = optional(Col.BENEFICIARY_NAME),
            descriptor1 = optional(Col.DESCRIPTOR1),
            descriptor2 = optional(Col.DESCRIPTOR2),
            reference = optional(Col.REFERENCE),
            sheetRow = sheetRow,
        )
    }
    return ParsedStatement(rows, invalid)
}
