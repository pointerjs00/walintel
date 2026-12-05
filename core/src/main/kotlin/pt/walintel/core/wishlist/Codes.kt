package pt.walintel.core.wishlist

private val VALID_GTIN_LENGTHS = setOf(8, 12, 13, 14)

/** Só dígitos; 8/12/13/14 com dígito de controlo válido; devolve com zeros à esquerda até 14. */
fun normalizeGtin(raw: String?): String? {
    val digits = raw?.filter { it.isDigit() } ?: return null
    if (digits.length !in VALID_GTIN_LENGTHS) return null
    var sum = 0
    // Da direita (sem o dígito de controlo) para a esquerda: pesos 3,1,3,1...
    for ((i, c) in digits.dropLast(1).reversed().withIndex()) {
        sum += (c - '0') * if (i % 2 == 0) 3 else 1
    }
    val check = (10 - sum % 10) % 10
    if (check != digits.last() - '0') return null
    return digits.padStart(14, '0')
}

private val MPN_STRIP = Regex("""[\s\-./]""")

/** Maiúsculas, sem espaços, `-`, `.`, `/`; null se ficar com menos de 3 caracteres. */
fun normalizeMpn(raw: String?): String? {
    val v = raw?.uppercase()?.replace(MPN_STRIP, "") ?: return null
    return v.takeIf { it.length >= 3 }
}
