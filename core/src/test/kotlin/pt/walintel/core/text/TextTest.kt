package pt.walintel.core.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TextTest {
    @Test
    fun normalizeUppercasesStripsAccentsAndCollapsesSpaces() {
        assertEquals("DESCRICAO DO CAFE", normalize("  Descrição   do  Café "))
    }

    @Test
    fun descriptionKeyKeepsOnlyAsciiAlphanumericsWithoutFoldingAccents() {
        assertEquals(descriptionKey("IPS/R1-INÊS EXEMPLO"), descriptionKey("IPS/R1-IN?S EXEMPLO"))
        assertEquals("IPSR1INSEXEMPLO", descriptionKey("ips/r1-inês exemplo"))
        assertNotEquals(descriptionKey("CAFE"), descriptionKey("CAFÉ 2"))
    }
}
