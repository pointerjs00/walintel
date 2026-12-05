package pt.walintel.server.discover.adapters

import org.jsoup.Jsoup
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.parsePriceText
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer
import java.io.IOException

/**
 * Amazon.es: `/s?k=<termo>`. Devolve o URL canónico `/dp/<ASIN>`. Se a Amazon responder com uma
 * página intersticial em vez de resultados, falha (sem tentar contornar).
 */
class AmazonEsAdapter(fetcher: PageFetcher, pacer: StorePacer) : SearchAdapter(fetcher, pacer, "Amazon.es") {
    override fun searchUrl(query: String) = "https://www.amazon.es/s?k=${urlEncode(query).replace("%20", "+")}"

    override fun parse(html: String, pageUrl: String): List<SearchResultDto> {
        val doc = Jsoup.parse(html, "https://www.amazon.es/")
        val cards = doc.select("div[data-component-type=s-search-result][data-asin]")
        if (cards.isEmpty() && (html.contains("bm-verify") || html.contains("/_sec/verify") || html.contains("triggerInterstitialChallenge"))) {
            throw IOException("Amazon.es devolveu uma página de verificação em vez de resultados")
        }
        return cards.mapNotNull { c ->
            if (c.selectFirst(".puis-sponsored-label-text") != null) return@mapNotNull null
            val asin = c.attr("data-asin").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val h2 = c.selectFirst("h2")
            val title = h2?.attr("aria-label")?.takeIf { it.isNotBlank() } ?: h2?.text().orEmpty()
            val price = c.selectFirst(".a-price:not(.a-text-price) .a-offscreen")?.text()?.let { parsePriceText(it) }
            val image = c.selectFirst("img.s-image[src*=media-amazon]")?.attr("src")
            SearchResultDto(title.trim(), image, price, "https://www.amazon.es/dp/$asin")
        }
    }
}
