package pt.walintel.server.discover.adapters

import org.jsoup.Jsoup
import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.parseSchemaPrice
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer

/**
 * Rádio Popular: `/pesquisa/<termo>`; os resultados vêm em HTML com microdados schema.org. O pedido
 * simples já não os traz, por isso usa o PageFetcher de browser (Chromium por omissão), como a Worten.
 */
class RadioPopularAdapter(fetcher: PageFetcher, pacer: StorePacer) : SearchAdapter(fetcher, pacer, "Rádio Popular") {
    /** Browser: no máximo 2 pedidos (GTIN de 13 dígitos, nome). */
    override fun queries(ref: ProductInfo): List<Query> = browserQueries(ref)

    override fun searchUrl(query: String) = "https://www.radiopopular.pt/pesquisa/${urlEncode(query)}"

    override fun parse(html: String, pageUrl: String): List<SearchResultDto> =
        Jsoup.parse(html, pageUrl).select("article.product-grid-module").mapNotNull { a ->
            val link = a.selectFirst("a[href*=/produto/]")?.absUrl("href")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = a.selectFirst("meta[itemprop=name]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
                ?: a.selectFirst(".designation a")?.text()?.trim().orEmpty()
            val price = a.selectFirst("[itemprop=price]")?.attr("content")?.let { parseSchemaPrice(it) }
            val image = a.selectFirst("img[itemprop=image]")?.attr("content")?.takeIf { it.isNotBlank() }
            SearchResultDto(title, image, price, link)
        }
}
