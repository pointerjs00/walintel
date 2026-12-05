package pt.walintel.core.wishlist

import java.net.URI

private val STORE_NAMES = mapOf(
    "pcdiga.com" to "PCDiga",
    "globaldata.pt" to "Globaldata",
    "pccomponentes.pt" to "PCComponentes",
    "amazon.es" to "Amazon.es",
    "fnac.pt" to "FNAC",
    "darty.pt" to "Darty",
    "radiopopular.pt" to "Rádio Popular",
    "worten.pt" to "Worten",
    "kuantokusta.pt" to "KuantoKusta",
)

private val TRACKING_PARAMS = setOf("gclid", "fbclid", "ref", "tag", "srsltid")

internal fun hostOf(url: String): String? =
    runCatching { URI(url.trim()).host }.getOrNull()?.lowercase()?.removePrefix("www.")

fun storeNameFor(url: String): String {
    val host = hostOf(url) ?: return ""
    STORE_NAMES.entries.firstOrNull { host == it.key || host.endsWith("." + it.key) }?.let { return it.value }
    val labels = host.split('.')
    val base = if (labels.size >= 2) labels[labels.size - 2] else labels.first()
    return base.replaceFirstChar { it.uppercase() }
}

fun canonicalOfferUrl(url: String): String {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return url.trim()
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return url.trim()
    val port = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
    val path = (uri.rawPath ?: "").trimEnd('/')
    val query = uri.rawQuery
        ?.split('&')
        ?.filter { it.isNotEmpty() }
        ?.filterNot {
            val key = it.substringBefore('=').lowercase()
            key.startsWith("utm_") || key in TRACKING_PARAMS
        }
        ?.joinToString("&")
        .orEmpty()
    return "https://$host$port$path" + if (query.isNotEmpty()) "?$query" else ""
}

private val CHALLENGE_TITLES = listOf("just a moment", "attention required", "access denied", "verificação")
private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val CAPTCHA_IFRAME_REGEX =
    Regex("""<iframe[^>]*\ssrc\s*=\s*[\"'][^\"']*captcha-delivery\.com""", RegexOption.IGNORE_CASE)

/**
 * Strong signals only: a challenge title, a captcha iframe or Cloudflare's `cf-chl`. The bare anti-bot tag
 * (`js.datadome.co`) is on every page of some stores, so it is not a signal. Callers must try the price
 * first: a page with a readable price is never a challenge.
 */
fun isChallengePage(html: String): Boolean {
    val title = TITLE_REGEX.find(html)?.groupValues?.get(1)?.lowercase().orEmpty()
    if (CHALLENGE_TITLES.any { title.contains(it) }) return true
    if (CAPTCHA_IFRAME_REGEX.containsMatchIn(html)) return true
    return html.contains("cf-chl", ignoreCase = true)
}
