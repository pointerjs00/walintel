package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import pt.walintel.core.wishlist.DiscoveryState
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.data.TestClock
import pt.walintel.data.db.WishListEntity
import pt.walintel.data.db.WishOfferEntity
import pt.walintel.data.db.WishProductEntity
import pt.walintel.ui.navigation.WishlistListRoute
import pt.walintel.ui.navigation.WishlistProductRoute
import pt.walintel.ui.theme.WalPalette
import pt.walintel.wishlist.WishlistState
import java.time.Duration

internal val Now: Long = TestClock.millis()
private val Day = Duration.ofDays(1).toMillis()

internal fun wishList(id: Long, name: String, icon: String = "favorite", colorIndex: Int = 0, position: Int = id.toInt()) =
    WishListEntity(id, name, icon, WalPalette.CategoryColors[colorIndex].toArgb(), position)

internal fun wishProduct(
    id: Long,
    listId: Long,
    name: String,
    status: ProductStatus = ProductStatus.WANT,
    createdAt: Long = Now - id * Day,
) = WishProductEntity(
    id, listId, name, null, null, null, null, null, 0, null, status, createdAt, createdAt, DiscoveryState.DONE,
)

internal fun wishOffer(
    id: Long,
    productId: Long,
    store: String,
    priceCents: Long?,
    previousPriceCents: Long? = null,
    state: OfferState = OfferState.CONFIRMED,
    available: Boolean? = true,
    readAt: Long = Now - Day,
    shippingCents: Long? = null,
    changedAt: Long? = Now - Day,
) = WishOfferEntity(
    id, productId, "https://loja-exemplo.pt/p/$id", store, priceCents, previousPriceCents, shippingCents, "EUR", available,
    null, state, OfferSource.ORIGIN, ReadMode.HTTP, readAt, readAt, null, changedAt,
)

/**
 * «Computador» with two wanted products (129,99 € at Loja Exemplo, which fell from 139,99 € a day ago, and
 * 59,99 €), «Casa» with one that has no price yet.
 */
internal val SampleCopy = WishlistState(
    configured = true,
    lists = listOf(
        wishList(1, "Computador", "sports_esports", colorIndex = 4),
        wishList(2, "Casa", "home", colorIndex = 2),
    ),
    products = listOf(
        wishProduct(1, 1, "Teclado Exemplo K1"),
        wishProduct(2, 1, "Rato Exemplo M2"),
        wishProduct(3, 2, "Candeeiro Exemplo"),
    ),
    offers = listOf(
        wishOffer(1, 1, "Loja Exemplo", 12_999, previousPriceCents = 13_999),
        wishOffer(2, 1, "Outra Loja Exemplo", 13_500),
        wishOffer(3, 2, "Loja Exemplo", 5_999),
    ),
    syncedAt = Now - 5 * 60_000L,
    problem = null,
)

internal val SampleWishlist: WishlistUiState = buildWishlistUi(SampleCopy, Now)

internal val NoServer: WishlistUiState = buildWishlistUi(
    WishlistState(configured = false, lists = emptyList(), products = emptyList(), offers = emptyList(), syncedAt = null, problem = null),
    Now,
)

internal fun staticWishlist(
    state: WishlistUiState = SampleWishlist,
    actions: WishlistActions = WishlistActions(),
): @Composable (PaddingValues, WishlistNavigation) -> Unit =
    { padding, navigation -> WishlistScreen(state, padding, actions, navigation) }

internal fun staticWishlistList(
    state: WishlistUiState = SampleWishlist,
    actions: WishlistActions = WishlistActions(),
): @Composable (WishlistListRoute, PaddingValues, WishlistNavigation) -> Unit =
    { route, padding, navigation -> WishlistListScreen(state, route.listId, padding, actions, navigation) }

/**
 * «Teclado Exemplo K1» with four confirmed offers (Loja Exemplo 129,99 € + 4,99 € portes; Outra Loja Exemplo
 * 125,00 € with shipping unknown, the cheapest; Terceira Loja Exemplo sold out; Quarta Loja Exemplo
 * that has not been readable since 3 days before [Now]) and one proposal.
 */
internal val SampleProductCopy: Pair<WishProductEntity, List<WishOfferEntity>> = wishProduct(1, 1, "Teclado Exemplo K1") to listOf(
    wishOffer(1, 1, "Loja Exemplo", 12_999, shippingCents = 499),
    wishOffer(2, 1, "Outra Loja Exemplo", 12_500),
    wishOffer(3, 1, "Terceira Loja Exemplo", 11_000, available = false),
    wishOffer(4, 1, "Quarta Loja Exemplo", 14_000, readAt = Now - 3 * 24 * 3_600_000L).copy(lastError = "sem preço"),
    wishOffer(5, 1, "Loja Proposta Exemplo", 9_900, state = OfferState.PROPOSED),
)

internal fun sampleProduct(
    history: HistoryUi = HistoryUi.Loaded(
        (0 until 10).map { java.time.LocalDate.of(2026, 11, 20).plusDays(it.toLong()) to 13_500L - it * 100 },
        8_999,
    ),
    purchase: PurchaseUi? = null,
    saving: pt.walintel.analysis.SavingContext? = pt.walintel.analysis.SavingContext(10_000, "Supermercado", 3_000),
    problem: WishlistProblem? = null,
    product: WishProductEntity = SampleProductCopy.first,
    offers: List<WishOfferEntity> = SampleProductCopy.second,
): ProductUiState = productUi(product, offers, Now, java.time.ZoneOffset.UTC, history, purchase, saving, problem)

internal fun staticWishlistProduct(
    state: ProductUiState = sampleProduct(),
    actions: ProductActions = ProductActions(),
): @Composable (WishlistProductRoute, PaddingValues, () -> Unit, (Long, java.time.YearMonth) -> Unit, (Long) -> Unit, () -> Unit) -> Unit =
    { _, padding, onBack, onOpen, onUpdate, onSearch -> ProductScreen(state, padding, actions, onBack, onOpen, onUpdate, onSearch) }
