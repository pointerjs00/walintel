package pt.walintel.server.discover.adapters

import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.text.normalize
import pt.walintel.core.wishlist.canonicalOfferUrl
import pt.walintel.core.wishlist.isChallengePage
import pt.walintel.core.wishlist.storeNameFor
import pt.walintel.server.discover.FoundOffer
import pt.walintel.server.discover.OfferSource
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer
import java.io.IOException
import java.net.URLEncoder

/** Codifica para usar numa query string ou num segmento de caminho (espaço como %20). */
internal fun urlEncode(q: String): String = URLEncoder.encode(q, "UTF-8").replace("+", "%20")

/**
 * Base dos adaptadores: abre a página pública de resultados de pesquisa da loja (a mesma que o
 * browser de uma pessoa abre) e lê os primeiros produtos. Nunca decide se é o mesmo produto.
 */
abstract class SearchAdapter(
    private val fetcher: PageFetcher,
    private val pacer: StorePacer,
    final override val name: String,
) : OfferSource {
    protected abstract fun searchUrl(query: String): String

    /** Lê os resultados do HTML. */
    protected abstract fun parse(html: String, pageUrl: String): List<SearchResultDto>

    /** As consultas por ordem; as lojas lidas com browser (lentas) limitam-nas ([browserQueries]). */
    protected open fun queries(ref: ProductInfo): List<Query> = queriesFor(ref)

    /** Cada pedido passa pelo ritmo partilhado da loja. Estado não-2xx ou página de desafio sem resultados = falha. */
    override suspend fun search(query: String): List<SearchResultDto> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val page = pacer.paced(name) { fetcher.fetch(searchUrl(q)) }
        if (page.status !in 200..299) throw IOException("$name: pesquisa respondeu ${page.status}")
        val results = parse(page.html, page.finalUrl)
        // Uma página de desafio nunca tem resultados; só assim se distingue de menções a "datadome" em scripts.
        if (results.isEmpty() && isChallengePage(page.html)) throw IOException("$name: página de desafio em vez de resultados")
        return results
    }

    override suspend fun offersFor(ref: ProductInfo, sourceUrl: String?): List<FoundOffer> {
        // A loja de origem já tem a sua oferta.
        if (sourceUrl != null && storeNameFor(sourceUrl) == name) return emptyList()
        for (q in queries(ref)) {
            val results = search(q.text).let { r -> if (q.byName) r.filter { sharesTokens(it.title, ref.name) } else r }
            val first = results.firstOrNull() ?: continue
            val url = canonicalOfferUrl(first.url)
            return listOf(FoundOffer(storeNameFor(url), url, first.priceCents, null))
        }
        return emptyList()
    }

    data class Query(val text: String, val byName: Boolean)

    internal companion object {
        private val SPLIT = Regex("[^A-Z0-9]+")

        private fun tokens(s: String): Set<String> = normalize(s).split(SPLIT).filter { it.length >= 3 }.toSet()

        /** Pelo menos 2 palavras (3+ letras, normalizadas) em comum com o nome de referência. */
        fun sharesTokens(title: String, refName: String?): Boolean {
            val ref = tokens(refName ?: return false)
            if (ref.isEmpty()) return false
            return tokens(title).intersect(ref).size >= minOf(2, ref.size)
        }

        fun gtin13(ref: ProductInfo): String? =
            ref.gtin?.filter { it in '0'..'9' }?.takeIf { it.isNotEmpty() }?.let { g ->
                if (g.length == 14 && g.startsWith("0")) g.substring(1) else g
            }

        /** Para as lojas lidas com browser (lento): no máximo 2 pedidos, GTIN de 13 dígitos e nome. */
        fun browserQueries(ref: ProductInfo): List<Query> {
            val out = mutableListOf<Query>()
            gtin13(ref)?.let { out += Query(it, false) }
            ref.name?.trim()?.takeIf { it.isNotEmpty() }?.let { out += Query(it.take(120), true) }
            return out
        }

        /** Código de barras (13 dígitos primeiro, depois 14), MPN, nome. */
        fun queriesFor(ref: ProductInfo): List<Query> {
            val out = LinkedHashSet<Query>()
            ref.gtin?.filter { it in '0'..'9' }?.takeIf { it.isNotEmpty() }?.let { g ->
                gtin13(ref)?.let { out += Query(it, false) }
                out += Query(g, false)
            }
            ref.mpn?.trim()?.takeIf { it.isNotEmpty() }?.let { out += Query(it, false) }
            ref.name?.trim()?.takeIf { it.isNotEmpty() }?.let { out += Query(it.take(120), true) }
            return out.toList()
        }
    }
}
