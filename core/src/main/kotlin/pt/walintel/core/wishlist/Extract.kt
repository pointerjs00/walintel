package pt.walintel.core.wishlist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

data class ProductInfo(
    val name: String?,
    val brand: String?,
    val imageUrl: String?,
    val priceCents: Long?,
    val previousPriceCents: Long?,
    val currency: String?,
    val available: Boolean?,
    val gtin: String?,
    val mpn: String?,
)

/** Regras por domínio, só onde as páginas guardadas não têm JSON-LD/microdata utilizáveis. */
internal data class StoreRule(
    val domain: String,
    val name: (Document) -> String? = { null },
    val price: (Document) -> String? = { null },
    val image: (Document) -> String? = { null },
    val available: (Document) -> Boolean? = { null },
    val ean: (String) -> String? = { null },
    val currency: String? = "EUR",
    /** false quando o microdata da página descreve produtos relacionados e não o principal. */
    val microdata: Boolean = true,
)

private val AMAZON_PRICE_SCOPES = "#corePrice_feature_div, #corePriceDisplay_desktop_feature_div, " +
    "#corePriceDisplay_mobile_feature_div, #apex_desktop"

internal val STORE_RULES: List<StoreRule> = listOf(
    StoreRule(
        domain = "amazon.es",
        name = { d ->
            d.selectFirst("#productTitle")?.text()?.ifBlank { null }
                ?: d.selectFirst("h1")?.text()?.ifBlank { null }
        },
        price = { d ->
            fun firstFilled(scope: Element): String? =
                scope.select(".a-offscreen").map { it.text().trim() }.firstOrNull { it.any(Char::isDigit) }
            d.select(AMAZON_PRICE_SCOPES).firstNotNullOfOrNull { firstFilled(it) }
                ?: firstFilled(d.body())
        },
        image = { d ->
            d.select("#landingImage, #imgTagWrapperId img").firstOrNull()?.let { img: Element ->
                img.attr("data-old-hires").ifBlank { img.attr("src") }.ifBlank { null }
            }
        },
        available = { d ->
            d.selectFirst("#availability .primary-availability-message, #availability")?.text()?.lowercase()?.let {
                when {
                    "em breve" in it -> null
                    "indispon" in it || "esgotad" in it || "sem stock" in it -> false
                    "stock" in it || "dispon" in it -> true
                    else -> null
                }
            }
        },
    ),
    StoreRule(
        domain = "radiopopular.pt",
        name = { d -> d.selectFirst("h1")?.ownText()?.trim()?.ifBlank { null } },
        // O microdata desta loja descreve produtos relacionados; o preço do produto está no
        // bloco principal ("129<sup>,99</sup>").
        price = { d -> d.selectFirst(".data-old-price-container .price")?.text() },
        available = { d -> if (d.selectFirst(".rp-button-blue.buy.visible") != null) true else null },
        ean = { html -> Regex("""\bean\s*=\s*'(\d+)'""").find(html)?.groupValues?.get(1) },
        microdata = false,
    ),
)

private val json = Json { isLenient = true }

private val GTIN_KEYS = listOf("gtin13", "gtin", "gtin12", "gtin8", "gtin14")

fun extractProduct(html: String, url: String): ProductInfo {
    val doc = Jsoup.parse(html, url)
    val rule = hostOf(url)?.let { host -> STORE_RULES.firstOrNull { host == it.domain || host.endsWith("." + it.domain) } }

    val sources = listOf(
        fromJsonLd(doc),
        rule?.let { fromRule(it, doc, html) },
        if (rule?.microdata == false) null else fromMicrodata(doc),
        fromMeta(doc),
    ).filterNotNull()

    fun <T> first(pick: (ProductInfo) -> T?): T? = sources.firstNotNullOfOrNull(pick)

    return ProductInfo(
        name = first { it.name },
        brand = first { it.brand },
        imageUrl = first { it.imageUrl }?.let { resolveUrl(url, it) },
        priceCents = first { it.priceCents },
        previousPriceCents = first { it.previousPriceCents },
        currency = first { it.currency },
        available = first { it.available },
        gtin = first { it.gtin },
        mpn = first { it.mpn },
    )
}

private fun resolveUrl(base: String, ref: String): String =
    runCatching { URI(base.trim()).resolve(ref.trim()).toString() }.getOrDefault(ref)

private fun clean(s: String?): String? = s?.trim()?.ifBlank { null }

private fun availabilityOf(raw: String?): Boolean? {
    val v = raw?.substringAfterLast('/')?.lowercase()?.replace(" ", "")?.ifBlank { null } ?: return null
    return when (v) {
        "instock", "instoreonly", "onlineonly", "limitedavailability", "preorder", "presale", "backorder" -> true
        "outofstock", "soldout", "discontinued" -> false
        else -> null
    }
}

// ---------- JSON-LD ----------

private fun JsonElement.obj(): JsonObject? = this as? JsonObject
private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.content?.let { clean(it) }

private fun typesOf(o: JsonObject): List<String> = when (val t = o["@type"]) {
    is JsonArray -> t.mapNotNull { it.text() }
    null -> emptyList()
    else -> listOfNotNull(t.text())
}.map { it.substringAfterLast('/') }

private fun collectProducts(el: JsonElement, out: MutableList<JsonObject>) {
    when (el) {
        is JsonArray -> el.forEach { collectProducts(it, out) }
        is JsonObject -> {
            val types = typesOf(el)
            if ("Product" in types || "ProductGroup" in types) {
                out += el
                // Variantes de um ProductGroup completam campos em falta.
                el["hasVariant"]?.let { collectProducts(it, out) }
            }
            el["@graph"]?.let { collectProducts(it, out) }
        }
        else -> Unit
    }
}

private class OfferData(
    val price: Long?,
    val previous: Long?,
    val currency: String?,
    val available: Boolean?,
)

private fun priceOf(el: JsonElement?): Long? {
    val raw = el?.text() ?: return null
    return parseSchemaPrice(raw) ?: parsePriceText(raw)
}

private fun readOffer(el: JsonElement, depth: Int = 0): OfferData? {
    when (el) {
        is JsonArray -> {
            val offers = el.mapNotNull { readOffer(it, depth) }
            // Preferir uma oferta com preço; entre várias, a mais barata.
            return offers.filter { it.price != null }.minByOrNull { it.price!! } ?: offers.firstOrNull()
        }
        is JsonObject -> {
            var price = priceOf(el["price"]) ?: priceOf(el["lowPrice"])
            var previous: Long? = null
            val spec = el["priceSpecification"]
            val specs = when (spec) {
                is JsonArray -> spec.mapNotNull { it.obj() }
                is JsonObject -> listOf(spec)
                else -> emptyList()
            }
            for (s in specs) {
                val type = s["priceType"]?.text()?.lowercase().orEmpty()
                val p = priceOf(s["price"])
                if (p == null) continue
                if ("list" in type || "strikethrough" in type || "srp" in type) previous = previous ?: p
                else if (price == null) price = p
            }
            var currency = el["priceCurrency"]?.text() ?: specs.firstNotNullOfOrNull { it["priceCurrency"]?.text() }
            var available = availabilityOf(el["availability"]?.text())
            if ((price == null || available == null) && depth < 3) {
                // AggregateOffer com Offer aninhada.
                el["offers"]?.let { nested -> readOffer(nested, depth + 1) }?.let { n ->
                    price = price ?: n.price
                    previous = previous ?: n.previous
                    currency = currency ?: n.currency
                    available = available ?: n.available
                }
            }
            return OfferData(price, previous, currency, available)
        }
        else -> return null
    }
}

private fun imageOf(el: JsonElement?): String? = when (el) {
    null -> null
    is JsonArray -> el.firstNotNullOfOrNull { imageOf(it) }
    is JsonObject -> el["url"]?.text() ?: el["contentUrl"]?.text()
    else -> el.text()
}

private fun brandOf(el: JsonElement?): String? = when (el) {
    null -> null
    is JsonArray -> el.firstNotNullOfOrNull { brandOf(it) }
    is JsonObject -> el["name"]?.text()
    else -> el.text()
}

private fun fromJsonLd(doc: Document): ProductInfo? {
    val products = mutableListOf<JsonObject>()
    for (script in doc.select("script[type=application/ld+json]")) {
        val raw = script.data().ifBlank { script.html() }
        val el = runCatching { json.parseToJsonElement(raw.trim()) }.getOrNull() ?: continue
        collectProducts(el, products)
    }
    if (products.isEmpty()) return null

    val offers = products.mapNotNull { p -> p["offers"]?.let { readOffer(it) } }
    val offer = offers.firstOrNull { it.price != null } ?: offers.firstOrNull()

    fun gtinOf(p: JsonObject): String? =
        GTIN_KEYS.firstNotNullOfOrNull { k -> normalizeGtin(p[k]?.text()) }

    return ProductInfo(
        name = products.firstNotNullOfOrNull { it["name"]?.text() },
        brand = products.firstNotNullOfOrNull { brandOf(it["brand"]) },
        imageUrl = products.firstNotNullOfOrNull { imageOf(it["image"]) },
        priceCents = offer?.price,
        previousPriceCents = offer?.previous,
        currency = offer?.currency,
        available = offer?.available,
        gtin = products.firstNotNullOfOrNull { gtinOf(it) },
        mpn = products.firstNotNullOfOrNull { clean(it["mpn"]?.text()) },
    )
}

// ---------- Regras por loja ----------

private fun fromRule(rule: StoreRule, doc: Document, html: String): ProductInfo {
    val priceText = rule.price(doc)
    val price = priceText?.let { parsePriceText(it) }
    return ProductInfo(
        name = clean(rule.name(doc)),
        brand = null,
        imageUrl = clean(rule.image(doc)),
        priceCents = price,
        previousPriceCents = null,
        currency = if (price != null) rule.currency else null,
        available = rule.available(doc),
        gtin = normalizeGtin(rule.ean(html)),
        mpn = null,
    )
}

// ---------- Microdata ----------

private fun fromMicrodata(doc: Document): ProductInfo? {
    val scope = doc.select("[itemtype*=schema.org/Product]").firstOrNull() ?: return null

    fun prop(name: String): String? {
        val el = scope.select("[itemprop=$name]").firstOrNull() ?: return null
        val v = when {
            el.hasAttr("content") -> el.attr("content")
            el.tagName() == "meta" -> el.attr("content")
            el.tagName() == "img" -> el.attr("src")
            el.tagName() in setOf("a", "link") -> el.attr("href")
            else -> el.text()
        }
        return clean(v)
    }

    val price = prop("price")?.let { parseSchemaPrice(it) ?: parsePriceText(it) }
    val brandEl = scope.select("[itemprop=brand]").firstOrNull()
    val brand = brandEl?.select("[itemprop=name]")?.firstOrNull()
        ?.let { n: Element -> clean(n.attr("content").ifBlank { n.text() }) }
        ?: clean(brandEl?.attr("content")?.ifBlank { null } ?: brandEl?.text())
    return ProductInfo(
        name = prop("name"),
        brand = brand,
        imageUrl = prop("image"),
        priceCents = price,
        previousPriceCents = null,
        currency = if (price != null) prop("priceCurrency") else null,
        available = availabilityOf(prop("availability")),
        gtin = GTIN_KEYS.firstNotNullOfOrNull { normalizeGtin(prop(it)) },
        mpn = prop("mpn"),
    )
}

// ---------- OpenGraph / meta ----------

private fun fromMeta(doc: Document): ProductInfo? {
    fun meta(vararg names: String): String? = names.firstNotNullOfOrNull { n ->
        clean(doc.selectFirst("meta[property=$n], meta[name=$n]")?.attr("content"))
    }

    val price = meta("product:price:amount", "og:price:amount")?.let { parseSchemaPrice(it) ?: parsePriceText(it) }
    val name = meta("og:title") ?: clean(doc.title())
    val image = meta("og:image")
    if (name == null && image == null && price == null) return null
    return ProductInfo(
        name = name,
        brand = meta("product:brand", "og:brand"),
        imageUrl = image,
        priceCents = price,
        previousPriceCents = null,
        currency = if (price != null) meta("product:price:currency", "og:price:currency") else null,
        available = availabilityOf(meta("product:availability", "og:availability")),
        gtin = null,
        mpn = null,
    )
}
