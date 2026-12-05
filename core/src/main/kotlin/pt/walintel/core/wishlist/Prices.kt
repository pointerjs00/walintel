package pt.walintel.core.wishlist

import java.math.BigDecimal
import java.math.RoundingMode

private val SCHEMA_PRICE = Regex("""^\d+(\.\d+)?$""")

private fun toCents(value: BigDecimal): Long =
    value.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toLong()

/** Preço em formato schema.org / JSON: ponto decimal, sem separador de milhares. */
fun parseSchemaPrice(value: String): Long? {
    val v = value.trim()
    if (!SCHEMA_PRICE.matches(v)) return null
    return toCents(BigDecimal(v))
}

/** Preço em texto de loja portuguesa: "1.299,99 €", "109,99€", "€ 109,99", "109 €". */
fun parsePriceText(text: String): Long? {
    val cleaned = text.filter { it.isDigit() || it == '.' || it == ',' }.trim('.', ',')
    if (cleaned.none { it.isDigit() }) return null
    val lastComma = cleaned.lastIndexOf(',')
    val lastDot = cleaned.lastIndexOf('.')
    val normalized = when {
        lastComma >= 0 && lastDot >= 0 -> {
            // O último separador é o decimal.
            if (lastComma > lastDot) cleaned.replace(".", "").replace(',', '.')
            else cleaned.replace(",", "")
        }
        lastComma >= 0 -> {
            val decimals = cleaned.length - lastComma - 1
            if (decimals in 1..2 && cleaned.count { it == ',' } == 1) cleaned.replace(',', '.')
            else cleaned.replace(",", "")
        }
        lastDot >= 0 -> {
            val decimals = cleaned.length - lastDot - 1
            // "1.299" em pt é milhares; "109.99" é decimal.
            if (decimals == 3 || cleaned.count { it == '.' } > 1) cleaned.replace(".", "") else cleaned
        }
        else -> cleaned
    }
    if (!SCHEMA_PRICE.matches(normalized)) return null
    return toCents(BigDecimal(normalized))
}
