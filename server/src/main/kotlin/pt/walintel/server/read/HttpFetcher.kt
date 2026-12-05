package pt.walintel.server.read

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class HttpFetcher(private val client: OkHttpClient) : PageFetcher {
    override suspend fun fetch(url: String): FetchedPage = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .header("User-Agent", FETCH_USER_AGENT)
            .header("Accept-Language", FETCH_ACCEPT_LANGUAGE)
            .build()
        client.newCall(req).execute().use { r ->
            val body = r.body
            val html = if (body == null) "" else {
                val source = body.source()
                source.request(MAX_PAGE_BYTES)
                val bytes = source.buffer.readByteArray(minOf(source.buffer.size, MAX_PAGE_BYTES))
                // Charset do Content-Type; nunca o do sistema.
                String(bytes, body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
            }
            FetchedPage(r.request.url.toString(), r.code, html)
        }
    }
}
