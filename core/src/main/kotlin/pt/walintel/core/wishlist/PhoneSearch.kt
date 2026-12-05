package pt.walintel.core.wishlist

import java.net.URLEncoder

val PHONE_SEARCH_STORES: List<String> = listOf("Worten", "FNAC", "Darty", "PCDiga")

private fun encode(q: String): String = URLEncoder.encode(q, "UTF-8")

fun phoneSearchUrl(store: String, query: String): String = when (store) {
    "Worten" -> "https://www.worten.pt/search?query=${encode(query)}"
    "FNAC" -> "https://www.fnac.pt/SearchResult/ResultList.aspx?Search=${encode(query)}"
    "Darty" -> "https://www.darty.pt/"
    "PCDiga" -> "https://www.pcdiga.com/"
    else -> throw IllegalArgumentException("Loja desconhecida: $store")
}

fun phoneSearchQuery(name: String, brand: String?): String {
    val b = brand?.trim().orEmpty()
    val n = name.trim()
    return if (b.isEmpty() || n.startsWith(b, ignoreCase = true)) n else "$b $n"
}

fun phoneSearchStoresFor(existingOfferStores: Collection<String>): List<String> =
    PHONE_SEARCH_STORES.filter { it !in existingOfferStores }
