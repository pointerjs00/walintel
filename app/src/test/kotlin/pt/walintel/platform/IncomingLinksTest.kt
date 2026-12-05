package pt.walintel.platform

import android.content.Intent
import android.net.Uri
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.walintel.data.ServerConfig
import pt.walintel.wishlist.WishlistNotifier
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class IncomingLinksTest {
    private fun share(text: String?) = Intent(Intent.ACTION_SEND).setType("text/plain").apply {
        if (text != null) putExtra(Intent.EXTRA_TEXT, text)
    }

    @Test
    fun sharedTextGivesItsFirstLinkWithoutTrailingPunctuation() {
        assertEquals(
            IncomingLink.SharedUrl("https://loja-exemplo.pt/p/1"),
            share("Vê isto https://loja-exemplo.pt/p/1 !").toIncomingLink(),
        )
        assertEquals(
            IncomingLink.SharedUrl("https://loja-exemplo.pt/p/1"),
            share("(https://loja-exemplo.pt/p/1).").toIncomingLink(),
        )
        assertEquals(
            IncomingLink.SharedUrl("http://loja-exemplo.pt/a?x=1&y=2"),
            share("http://loja-exemplo.pt/a?x=1&y=2 e https://outra.pt/").toIncomingLink(),
        )
    }

    @Test
    fun sharedTextWithoutALinkIsIgnored() {
        assertNull(share("Sem ligação nenhuma").toIncomingLink())
        assertNull(share(null).toIncomingLink())
        assertNull(share("ftp://loja-exemplo.pt/x").toIncomingLink())
    }

    @Test
    fun aPairingLinkGivesTheServerConfig() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("walintel://servidor?url=https://pi.exemplo.ts.net&token=abc123"))
        assertEquals(IncomingLink.Pairing(ServerConfig("https://pi.exemplo.ts.net", "abc123")), intent.toIncomingLink())
    }

    @Test
    fun aBadPairingLinkIsReportedAsInvalid() {
        for (bad in listOf(
            "walintel://servidor?url=http://pi.exemplo.ts.net&token=abc",
            "walintel://servidor?url=https://pi.exemplo.ts.net&token=%zz",
            "walintel://outro?url=https://x.pt&token=a",
            "walintel://servidor",
        )) {
            assertEquals(IncomingLink.InvalidPairing, Intent(Intent.ACTION_VIEW, Uri.parse(bad)).toIncomingLink(), bad)
        }
        assertNull(Intent(Intent.ACTION_VIEW, Uri.parse("https://loja-exemplo.pt/p/1")).toIncomingLink())
    }

    @Test
    fun notificationExtrasOpenAProductOrTheServerSettings() {
        assertEquals(
            IncomingLink.Product(7L),
            Intent().putExtra(WishlistNotifier.EXTRA_PRODUCT_ID, 7L).toIncomingLink(),
        )
        assertEquals(
            IncomingLink.OpenServer,
            Intent().putExtra(WishlistNotifier.EXTRA_OPEN_SERVER, true).toIncomingLink(),
        )
        assertNull(Intent().toIncomingLink())
    }

    @Test
    fun thePhoneReadExtraOpensTheUpdateScreen() {
        assertEquals(
            IncomingLink.PhoneRead,
            Intent().putExtra(WishlistNotifier.EXTRA_PHONE_READ, true).toIncomingLink(),
        )
    }

    @Test
    fun theBusHoldsOneLinkAndOnlyOneTakerGetsIt() {
        val links = IncomingLinks()
        assertNull(links.take())
        links.offer(IncomingLink.OpenServer)
        links.offer(IncomingLink.Product(3))
        assertEquals(IncomingLink.Product(3), links.links.value)
        assertEquals(IncomingLink.Product(3), links.take())
        assertNull(links.take())
    }
}
