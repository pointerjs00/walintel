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

private val CHALLENGE_MARKERS = listOf("just a moment", "cf-chl", "captcha-delivery", "access denied", "datadome")

fun isChallengePage(html: String): Boolean {
    val lower = html.lowercase()
    return CHALLENGE_MARKERS.any { lower.contains(it) }
}
