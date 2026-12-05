package pt.walintel.core.wishlist

import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneSearchTest {
    @Test
    fun storesAreInFixedOrder() {
        assertEquals(listOf("Worten", "FNAC", "Darty", "PCDiga"), PHONE_SEARCH_STORES)
    }

    @Test
    fun wortenAndFnacSearchUrls() {
        assertEquals("https://www.worten.pt/search?query=Teclado+Exemplo+K1", phoneSearchUrl("Worten", "Teclado Exemplo K1"))
        assertEquals(
            "https://www.fnac.pt/SearchResult/ResultList.aspx?Search=Teclado+Exemplo+K1",
            phoneSearchUrl("FNAC", "Teclado Exemplo K1"),
        )
    }

    @Test
    fun dartyAndPcdigaOpenTheHomePage() {
        assertEquals("https://www.darty.pt/", phoneSearchUrl("Darty", "Teclado Exemplo K1"))
        assertEquals("https://www.pcdiga.com/", phoneSearchUrl("PCDiga", "Teclado Exemplo K1"))
    }

    @Test
    fun accentsAreEncoded() {
        assertEquals("https://www.worten.pt/search?query=R%C3%A1dio+Exemplo", phoneSearchUrl("Worten", "Rádio Exemplo"))
    }

    @Test
    fun queryPrefixesTheBrand() {
        assertEquals("Exemplo Teclado K1", phoneSearchQuery("Teclado K1", "Exemplo"))
    }

    @Test
    fun queryDoesNotRepeatTheBrandIgnoringCase() {
        assertEquals("Exemplo Teclado K1", phoneSearchQuery("Exemplo Teclado K1", "exemplo"))
    }

    @Test
    fun queryWithoutBrandIsTheName() {
        assertEquals("Teclado K1", phoneSearchQuery("Teclado K1", null))
    }

    @Test
    fun storesForSkipsTheOnesAlreadyPresent() {
        assertEquals(listOf("Worten", "Darty", "PCDiga"), phoneSearchStoresFor(listOf("FNAC")))
        assertEquals(emptyList(), phoneSearchStoresFor(PHONE_SEARCH_STORES))
    }

    @Test
    fun everyStoreUrlMapsBackToItsStore() {
        PHONE_SEARCH_STORES.forEach { assertEquals(it, storeNameFor(phoneSearchUrl(it, "Teclado Exemplo K1"))) }
    }
}
