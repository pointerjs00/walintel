package pt.walintel.server

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MainTest {
    @Test
    fun pairingWritesTheLinkThenAddressAndCodeOnTheirOwnLines() {
        val lines = pairingLines("https://walintel.tail1234.ts.net/", "abc123")
        assertEquals(
            listOf(
                "Ligação para o telemóvel: ${pairingLink("https://walintel.tail1234.ts.net", "abc123")}",
                "Endereço: https://walintel.tail1234.ts.net",
                "Código: abc123",
            ),
            lines,
        )
    }

    @Test
    fun withoutAnHttpsAddressItWarnsInsteadOfWritingALink() {
        for (bad in listOf(null, "", "   ", "http://walintel.tail1234.ts.net", "https://")) {
            val lines = pairingLines(bad, "abc123")
            assertEquals(
                "Aviso: Define WALINTEL_PUBLIC_URL com o endereço https do Tailscale para gerar a ligação",
                lines.first(),
                "$bad",
            )
            assertTrue(lines.none { it.contains("walintel://") }, "$bad")
            assertEquals("Código: abc123", lines.last())
        }
    }

    @Test
    fun serverZoneIsTzOrLisbon() {
        assertEquals(ZoneId.of("Europe/Lisbon"), serverZone(null))
        assertEquals(ZoneId.of("Europe/Lisbon"), serverZone(""))
        assertEquals(ZoneId.of("Europe/Lisbon"), serverZone("Não/Existe"))
        assertEquals(ZoneId.of("Atlantic/Azores"), serverZone("Atlantic/Azores"))
    }
}
