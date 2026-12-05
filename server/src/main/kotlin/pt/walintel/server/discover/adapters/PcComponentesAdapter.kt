package pt.walintel.server.discover.adapters

import org.jsoup.Jsoup
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.parseSchemaPrice
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer

/** PCComponentes.pt: `/search?query=<termo>`; os cartões trazem nome, MPN e preço em atributos `data-product-*`. */
class PcComponentesAdapter(fetcher: PageFetcher, pacer: StorePacer) : SearchAdapter(fetcher, pacer, "PCComponentes") {
    override fun searchUrl(query: String) = "https://www.pccomponentes.pt/search?query=${urlEncode(query)}"

    override fun parse(html: String, pageUrl: String): List<SearchResultDto> =
        Jsoup.parse(html, pageUrl).select("a[data-testid=normal-link][data-product-list^=Search results]").mapNotNull { a ->
            val title = a.attr("data-product-name").trim()
            // Recondicionados são outro artigo (e outro preço).
            if (title.contains("Recondicionado", ignoreCase = true)) return@mapNotNull null
            val link = a.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val price = parseSchemaPrice(a.attr("data-product-price"))
            val image = a.selectFirst("img")?.attr("src")?.takeIf { it.startsWith("http") }
            SearchResultDto(title, image, price, link)
        }
}
