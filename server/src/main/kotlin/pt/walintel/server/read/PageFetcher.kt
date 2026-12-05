package pt.walintel.server.read

const val FETCH_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/126.0.0.0 Mobile Safari/537.36"
const val FETCH_ACCEPT_LANGUAGE = "pt-PT,pt;q=0.9"
const val MAX_PAGE_BYTES = 2L * 1024 * 1024

data class FetchedPage(val finalUrl: String, val status: Int, val html: String)

/** Lê uma página. Lança excepção em erro de rede ou tempo esgotado. */
interface PageFetcher {
    suspend fun fetch(url: String): FetchedPage
}
