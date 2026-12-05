package pt.walintel.server.discover

import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.SearchResultDto

data class FoundOffer(val store: String, val url: String, val priceCents: Long?, val shippingCents: Long?)

/**
 * Uma fonte de ofertas (um adaptador directo de loja). [name] é o nome da loja, igual ao de
 * `storeNameFor(url)`. Procura por GTIN, depois MPN, depois nome, e devolve no máximo 1 oferta por loja.
 */
interface OfferSource {
    val name: String
    suspend fun search(query: String): List<SearchResultDto>
    suspend fun offersFor(ref: ProductInfo, sourceUrl: String?): List<FoundOffer>
}
