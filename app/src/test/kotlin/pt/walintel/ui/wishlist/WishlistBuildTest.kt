package pt.walintel.ui.wishlist

import org.junit.Test
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.WishlistState
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The lists, totals and the ↓ as the screens get them from the phone's copy. */
class WishlistBuildTest {
    private val day = Duration.ofDays(1).toMillis()

    private fun build(
        products: List<pt.walintel.data.db.WishProductEntity>,
        offers: List<pt.walintel.data.db.WishOfferEntity>,
        now: Long = Now,
    ) = buildWishlistUi(
        WishlistState(true, listOf(wishList(1, "Computador")), products, offers, syncedAt = null, problem = null),
        now,
    ).lists.single()

    @Test
    fun aListAddsUpTheLowestPriceOfItsWantedProducts() {
        val list = SampleWishlist.lists.first()
        assertEquals(2, list.wantCount)
        assertEquals(18_998L, list.totalCents)
        // «Casa» has one wanted product and no price yet.
        assertEquals(0L, SampleWishlist.lists.last().totalCents)
    }

    @Test
    fun theTotalAndTheTileIncludeKnownShipping() {
        val list = build(
            products = listOf(wishProduct(1, 1, "Teclado Exemplo K1"), wishProduct(2, 1, "Rato Exemplo M2")),
            offers = listOf(
                wishOffer(1, 1, "Loja Exemplo", 10_000, shippingCents = 499),
                wishOffer(2, 2, "Loja Exemplo", 5_000),
            ),
        )
        assertEquals(10_499L, list.products.first { it.id == 1L }.priceCents)
        assertEquals(15_499L, list.totalCents)
    }

    @Test
    fun shippingDecidesWhichOfferIsTheCheapest() {
        val product = build(
            listOf(wishProduct(1, 1, "Teclado Exemplo K1")),
            listOf(
                wishOffer(1, 1, "Loja Exemplo", 10_000, shippingCents = 600),
                wishOffer(2, 1, "Outra Loja Exemplo", 10_300, shippingCents = 0),
            ),
        ).products.single()
        assertEquals(10_300L, product.priceCents)
        assertEquals("Outra Loja Exemplo", product.store)
    }

    @Test
    fun theCheapestConfirmedOfferWins() {
        val keyboard = SampleWishlist.lists.first().products.first { it.name == "Teclado Exemplo K1" }
        assertEquals(12_999L, keyboard.priceCents)
        assertEquals("Loja Exemplo", keyboard.store)
    }

    @Test
    fun aProductWithoutAConfirmedPricedOfferAddsNothing() {
        val list = build(
            products = listOf(wishProduct(1, 1, "Teclado Exemplo K1"), wishProduct(2, 1, "Rato Exemplo M2"), wishProduct(3, 1, "Hub Exemplo")),
            offers = listOf(
                wishOffer(1, 1, "Loja Exemplo", 10_000),
                // Proposed, unpriced and sold out offers do not count.
                wishOffer(2, 2, "Loja Exemplo", 500, state = OfferState.PROPOSED),
                wishOffer(3, 3, "Loja Exemplo", null),
                wishOffer(4, 3, "Outra Loja Exemplo", 700, available = false),
            ),
        )
        assertEquals(3, list.wantCount)
        assertEquals(10_000L, list.totalCents)
        assertNull(list.products.first { it.id == 2L }.priceCents)
        assertNull(list.products.first { it.id == 3L }.priceCents)
    }

    @Test
    fun productsNoLongerWantedDoNotCountButStayInTheList() {
        val list = build(
            products = listOf(wishProduct(1, 1, "Teclado Exemplo K1"), wishProduct(2, 1, "Rato Exemplo M2", ProductStatus.BOUGHT)),
            offers = listOf(wishOffer(1, 1, "Loja Exemplo", 10_000), wishOffer(2, 2, "Loja Exemplo", 5_000)),
        )
        assertEquals(1, list.wantCount)
        assertEquals(10_000L, list.totalCents)
        assertEquals(2, list.products.size)
        // Wanted products come first.
        assertEquals(1L, list.products.first().id)
    }

    @Test
    fun theArrowNeedsTheCheapestOfferToHaveFallenAndBeenReadInTheLastSevenDays() {
        // The server refreshes the read time on every read: only the day the price changed counts.
        fun dropped(previous: Long?, price: Long, changedDaysAgo: Long?) = build(
            listOf(wishProduct(1, 1, "Teclado Exemplo K1")),
            listOf(
                wishOffer(
                    1, 1, "Loja Exemplo", price, previousPriceCents = previous, readAt = Now,
                    changedAt = changedDaysAgo?.let { Now - it * day },
                ),
            ),
        ).products.single().dropped

        assertTrue(dropped(previous = 13_999, price = 12_999, changedDaysAgo = 3))
        assertTrue(dropped(previous = 13_999, price = 12_999, changedDaysAgo = 7))
        assertFalse(dropped(previous = 13_999, price = 12_999, changedDaysAgo = 8))
        assertFalse(dropped(previous = 13_999, price = 12_999, changedDaysAgo = 30))
        assertFalse(dropped(previous = 13_999, price = 12_999, changedDaysAgo = null))
        assertFalse(dropped(previous = 12_999, price = 12_999, changedDaysAgo = 1))
        assertFalse(dropped(previous = 11_000, price = 12_999, changedDaysAgo = 1))
        assertFalse(dropped(previous = null, price = 12_999, changedDaysAgo = 1))
    }

    @Test
    fun theArrowIsAboutTheCheapestOfferNotAnotherOne() {
        val product = build(
            listOf(wishProduct(1, 1, "Teclado Exemplo K1")),
            listOf(
                wishOffer(1, 1, "Loja Exemplo", 10_000),
                wishOffer(2, 1, "Outra Loja Exemplo", 12_000, previousPriceCents = 15_000),
            ),
        ).products.single()
        assertFalse(product.dropped)
    }

    @Test
    fun listsFollowTheirPositionAndTheProblemIsKept() {
        val ui = buildWishlistUi(
            SampleCopy.copy(
                lists = listOf(wishList(1, "Computador", position = 2), wishList(2, "Casa", position = 1)),
                problem = ApiError.Unreachable(),
            ),
            Now,
        )
        assertEquals(listOf("Casa", "Computador"), ui.lists.map { it.name })
        assertEquals(WishlistProblem.Kind.UNREACHABLE, ui.problem?.kind)
        assertTrue(ui.loaded)
    }

    @Test
    fun aServerAnswerKeepsItsText() {
        assertEquals(WishlistProblem(WishlistProblem.Kind.OTHER, "Esse link já está na lista"), ApiError.Http(409, "Esse link já está na lista").toProblem())
        assertEquals(WishlistProblem.Kind.WRONG_CODE, ApiError.Unauthorized().toProblem()?.kind)
        assertNull(ApiError.NotConfigured().toProblem())
    }
}
