package pt.walintel.server.discover.adapters

import org.jsoup.Jsoup
import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.parseSchemaPrice
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer

/**
 * Worten: `/search?query=<termo>` (o formulário da loja). A página só tem resultados depois de o
 * JavaScript correr, por isso usa o PageFetcher de browser (Chromium por omissão).
 */
class WortenAdapter(fetcher: PageFetcher, pacer: StorePacer) : SearchAdapter(fetcher, pacer, "Worten") {
    /** Browser: no máximo 2 pedidos (GTIN de 13 dígitos, nome). */
    override fun queries(ref: ProductInfo): List<Query> = browserQueries(ref)

    override fun searchUrl(query: String) = "https://www.worten.pt/search?query=${urlEncode(query)}"

    override fun parse(html: String, pageUrl: String): List<SearchResultDto> =
        Jsoup.parse(html, "https://www.worten.pt/").select("article.product-card").mapNotNull { c ->
            val a = c.selectFirst("a.product-card__link[href^=/produtos/]") ?: return@mapNotNull null
            val link = a.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val price = c.selectFirst("meta[itemprop=price]")?.attr("content")?.let { parseSchemaPrice(it) }
            val image = c.selectFirst("img.product-card__image")?.attr("src")?.takeIf { it.startsWith("http") }
            SearchResultDto(a.text().trim(), image, price, link)
        }
}
