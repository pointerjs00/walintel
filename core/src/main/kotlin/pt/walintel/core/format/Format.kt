package pt.walintel.core.format

import pt.walintel.core.statement.parseAmountCents
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

// pt-PT formatting tables (the only user-facing text allowed outside strings.xml).
private val MONTH_NAMES = listOf(
    "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
    "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro",
)
private val MONTH_SHORT = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
private val DAY_SHORT = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom") // Monday first
private val DAY_NAMES = listOf(
    "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo",
) // Monday first
private val LOWERCASE_WORDS = setOf("de", "da", "do", "das", "dos", "e")
private const val VOWELS = "AEIOU"

/** Formats [cents] as `1.234,56 €`. With [signed], positive amounts get a leading `+`. */
fun formatEuros(cents: Long, signed: Boolean = false): String {
    val negative = cents < 0
    val units = (if (negative) -(cents / 100) else cents / 100).toString()
    val fraction = (if (negative) -(cents % 100) else cents % 100).toString().padStart(2, '0')
    val grouped = units.reversed().chunked(3).joinToString(".").reversed()
    val sign = when {
        negative -> "-"
        signed && cents > 0 -> "+"
        else -> ""
    }
    return "$sign$grouped,$fraction €"
}

fun formatMonthYear(month: YearMonth): String = "${MONTH_NAMES[month.monthValue - 1]} ${month.year}"

/** The month's name in lower case, as inside a sentence: `outubro`. */
fun formatMonthName(month: YearMonth): String = MONTH_NAMES[month.monthValue - 1].lowercase()

/** The weekday's full name in lower case: `segunda-feira` … `sábado`, `domingo`. */
fun formatWeekday(day: DayOfWeek): String = DAY_NAMES[day.value - 1]

/** A factor with one decimal at most (half up), with a decimal comma: `2,1`, `2`. */
fun formatFactor(factor: Double): String =
    BigDecimal.valueOf(factor).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

/** Short month name: `dez`. */
fun formatShortMonth(month: YearMonth): String = MONTH_SHORT[month.monthValue - 1]

/** Short weekday name: `seg` … `dom`. */
fun formatShortWeekday(day: DayOfWeek): String = DAY_SHORT[day.value - 1]

fun formatShortDay(date: LocalDate): String = "${date.dayOfMonth} ${MONTH_SHORT[date.monthValue - 1]}"

/**
 * Like [formatShortDay], with the year added when [date] is not in the year of [today]: `14 ago
 * 2025`.
 */
fun formatShortDay(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) formatShortDay(date) else "${formatShortDay(date)} ${date.year}"

fun formatRelativeDay(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Hoje"
    date == today.minusDays(1) -> "Ontem"
    else -> {
        val base = "${DAY_SHORT[date.dayOfWeek.value - 1]}, ${formatShortDay(date)}"
        if (date.year == today.year) base else "$base ${date.year}"
    }
}

/** Title-cases merchant names written in upper case. */
fun titleCase(s: String): String =
    s.split(" ").mapIndexed { index, word ->
        when {
            word.length == 1 -> word.uppercase()
            index > 0 && word.lowercase() in LOWERCASE_WORDS -> word.lowercase()
            word.none { it.uppercaseChar() in VOWELS } -> word.uppercase()
            else -> word.lowercase().replaceFirstChar { it.uppercaseChar() }
        }
    }.joinToString(" ")

/**
 * What the user typed as an amount in euros, in cents: Portuguese style first («250», «250,5»,
 * «1.250,00», «1.250»; a € is ignored), then with a decimal point («12.5»). Null when it is not a
 * number or has more than 2 decimals (refused rather than rounded). The sign is kept, so callers
 * reject what is not positive.
 */
fun parseEuroInput(text: String): Long? {
    val t = text.replace("€", "").trim()
    if (t.isEmpty()) return null
    if (t.contains(',')) return if (t.substringAfterLast(',').length > 2) null else parseAmountCents("$t €")
    return parseAmountCents("$t €") ?: t.takeIf { it.substringAfterLast('.', "").length <= 2 }?.let(::parseAmountCents)
}

/** [cents] as the user would type it: «250» for whole euros, «250,50» otherwise (no grouping). */
fun formatEuroInput(cents: Long): String {
    val units = cents / 100
    val fraction = kotlin.math.abs(cents % 100)
    return if (fraction == 0L) units.toString() else "$units," + fraction.toString().padStart(2, '0')
}
