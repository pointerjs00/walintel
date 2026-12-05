package pt.walintel.server.read

import kotlinx.coroutines.CancellationException
import pt.walintel.core.wishlist.ProductInfo
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.core.wishlist.extractProduct
import pt.walintel.core.wishlist.isChallengePage
import pt.walintel.core.wishlist.storeNameFor
import java.net.SocketTimeoutException

sealed interface ReadResult {
    data class Ok(val info: ProductInfo, val finalUrl: String, val mode: ReadMode) : ReadResult
    data class Failed(val reason: String, val mode: ReadMode) : ReadResult
}

class ProductReader(
    private val http: PageFetcher,
    private val browser: PageFetcher,
    private val pacer: StorePacer,
) {
    suspend fun read(url: String, forceBrowser: Boolean = false): ReadResult {
        if (!forceBrowser) {
            val first = attempt(http, url, ReadMode.HTTP)
            if (first is ReadResult.Ok) return first
        }
        return attempt(browser, url, ReadMode.BROWSER)
    }

    private suspend fun attempt(fetcher: PageFetcher, url: String, mode: ReadMode): ReadResult {
        val page = try {
            pacer.paced(storeNameFor(url)) { fetcher.fetch(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ReadResult.Failed(if (isTimeout(e)) "tempo esgotado" else "erro de rede", mode)
        }
        if (page.status !in 200..299) return ReadResult.Failed("bloqueado (${page.status})", mode)
        if (isChallengePage(page.html)) return ReadResult.Failed("página de desafio", mode)
        val info = try {
            extractProduct(page.html, page.finalUrl)
        } catch (e: Exception) {
            return ReadResult.Failed("sem preço", mode)
        }
        val price = info.priceCents
        if (price == null || price <= 0) return ReadResult.Failed("sem preço", mode)
        return ReadResult.Ok(info, page.finalUrl, mode)
    }

    private fun isTimeout(e: Throwable): Boolean =
        e is SocketTimeoutException || e is com.microsoft.playwright.TimeoutError ||
            e.javaClass.simpleName.contains("Timeout") || e.cause?.let { isTimeout(it) } == true
}
