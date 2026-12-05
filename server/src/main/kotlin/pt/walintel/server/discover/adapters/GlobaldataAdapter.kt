package pt.walintel.server.discover.adapters

import org.jsoup.Jsoup
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.parseSchemaPrice
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer

/** Globaldata: `/search?q=<termo>` (o formulário de pesquisa da loja); mosaicos de produto em HTML. */
class GlobaldataAdapter(fetcher: PageFetcher, pacer: StorePacer) : SearchAdapter(fetcher, pacer, "Globaldata") {
    override fun searchUrl(query: String) = "https://www.globaldata.pt/search?q=${urlEncode(query)}"

    override fun parse(html: String, pageUrl: String): List<SearchResultDto> =
        Jsoup.parse(html, pageUrl).select(".product-tile[data-qa=product-tile]").mapNotNull { t ->
            val link = t.selectFirst("a[href$=.html]")?.absUrl("href")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = t.attr("aria-label").trim()
            // O preço mostrado (com IVA); o `price` do tracking é sem IVA.
            val price = t.selectFirst(".price .value[content]")?.attr("content")?.let { parseSchemaPrice(it) }
            val image = t.selectFirst("img")?.attr("src")?.takeIf { it.startsWith("http") }
            SearchResultDto(title, image, price, link)
        }
}
