package pt.walintel.wishlist

import pt.walintel.data.ServerConfig
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerLinkTest {
    @Test
    fun bothParametersGiveTheConfig() {
        assertEquals(
            ServerConfig("https://pi.exemplo.ts.net", "abc123"),
            parseServerLink("walintel://servidor?url=https://pi.exemplo.ts.net&token=abc123"),
        )
    }

    @Test
    fun anEncodedAddressIsDecodedAndTheTrailingSlashDropped() {
        assertEquals(
            ServerConfig("https://pi.exemplo.ts.net:8443", "tok-en_1"),
            parseServerLink("walintel://servidor?url=https%3A%2F%2Fpi.exemplo.ts.net%3A8443%2F&token=tok-en_1"),
        )
    }

    @Test
    fun anHttpAddressIsRefused() {
        assertNull(parseServerLink("walintel://servidor?url=http://pi.exemplo.ts.net&token=abc"))
    }

    @Test
    fun aMissingParameterIsRefused() {
        assertNull(parseServerLink("walintel://servidor?url=https://pi.exemplo.ts.net"))
        assertNull(parseServerLink("walintel://servidor?token=abc"))
        assertNull(parseServerLink("walintel://servidor?url=https://pi.exemplo.ts.net&token="))
    }

    @Test
    fun aMalformedEscapeGivesNullInsteadOfCrashing() {
        assertNull(parseServerLink("walintel://servidor?url=https://pi.exemplo.ts.net&token=%zz"))
        assertNull(parseServerLink("walintel://servidor?url=https%3A%2F%2F%zz&token=abc"))
    }

    @Test
    fun anotherSchemeOrHostIsRefused() {
        assertNull(parseServerLink("https://servidor?url=https://pi.exemplo.ts.net&token=abc"))
        assertNull(parseServerLink("walintel://outro?url=https://pi.exemplo.ts.net&token=abc"))
        assertNull(parseServerLink("isto não é um link"))
    }
}
