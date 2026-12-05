package pt.walintel.wishlist

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import pt.walintel.data.ServerConfig
import java.net.URI
import java.net.URLDecoder

/**
 * The link the server writes in its log: `walintel://servidor?url=https://…&token=…`. Only an
 * `https://` address is accepted (the code travels in every request); anything else gives null.
 */
fun parseServerLink(uri: String): ServerConfig? = try {
    parse(uri)
} catch (_: IllegalArgumentException) {
    // A malformed escape (e.g. token=%zz): external input must never crash the app.
    null
}

private fun parse(uri: String): ServerConfig? {
    val parsed = try {
        URI(uri.trim())
    } catch (_: Exception) {
        return null
    }
    if (parsed.scheme != "walintel" || parsed.host != "servidor") return null
    val params = parsed.rawQuery.orEmpty().split('&').mapNotNull { part ->
        val i = part.indexOf('=')
        if (i <= 0) null else part.substring(0, i) to URLDecoder.decode(part.substring(i + 1), "UTF-8")
    }.toMap()
    val url = params["url"]?.trim()?.trimEnd('/') ?: return null
    val token = params["token"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!url.startsWith("https://") || url.toHttpUrlOrNull() == null) return null
    return ServerConfig(url, token)
}
