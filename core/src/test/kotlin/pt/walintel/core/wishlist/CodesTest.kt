package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CodesTest {
    private fun checkDigit(body: String): Int {
        val sum = body.reversed().withIndex().sumOf { (i, c) -> (c - '0') * if (i % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10
    }

    @Test
    fun gtin() {
        val body = "509920611191"
        val valid = body + checkDigit(body)
        assertEquals("0$valid", normalizeGtin(valid))
        val invalid = body + (checkDigit(body) + 1) % 10
        assertNull(normalizeGtin(invalid))
        assertNull(normalizeGtin("12345"))
        assertNull(normalizeGtin(null))
        assertEquals("05099206112308", normalizeGtin("5099206112308"))
    }

    @Test
    fun gtin8And12() {
        val b8 = "9638507"
        assertEquals("000000" + b8 + checkDigit(b8), normalizeGtin(b8 + checkDigit(b8)))
        val b12 = "03600029145"
        assertEquals("00" + b12 + checkDigit(b12), normalizeGtin(b12 + checkDigit(b12)))
    }

    @Test
    fun mpn() {
        assertEquals("920011XX", normalizeMpn(" 920-011-xx "))
        assertNull(normalizeMpn("a-"))
        assertNull(normalizeMpn(null))
    }
}
