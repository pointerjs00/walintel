package pt.walintel.server.read

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.PlaywrightException
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.WaitUntilState
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Tempo que resta até ao prazo, nunca negativo. */
fun remainingMs(deadlineMs: Long, nowMs: Long): Long = maxOf(0L, deadlineMs - nowMs)

/**
 * Se a página mostrou um intersticial 403/503 e depois se preencheu com os dados do produto
 * (o JS de "pronto" foi satisfeito), o DOM final é bom: devolve 200. Caso contrário mantém o estado real.
 */
fun effectiveStatus(firstStatus: Int, priceReady: Boolean): Int = if (priceReady) 200 else firstStatus

/** O Chromium está parado há [idleMs] ou mais desde o último uso ([lastUsedMs], null = nunca usado)? */
fun idleExpired(lastUsedMs: Long?, nowMs: Long, idleMs: Long): Boolean = lastUsedMs != null && nowMs - lastUsedMs >= idleMs

/**
 * Chromium headless por omissão (sem opções de disfarce), partilhado, uma página de cada vez.
 * O Playwright não é thread-safe, por isso tudo corre numa única thread. Fecha-se depois de
 * [idleCloseMs] sem uso (volta a abrir no pedido seguinte), para não ocupar memória no Pi.
 */
class BrowserFetcher(
    private val timeoutMs: Long = 15_000,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val idleCloseMs: Long = 10 * 60_000L,
) : PageFetcher, AutoCloseable {
    private val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "playwright").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var playwright: Playwright? = null
    private var browser: Browser? = null
    private var context: BrowserContext? = null

    /** Só lido e escrito na thread do Playwright. */
    private var lastUsed: Long? = null

    /** Corre na thread do Playwright, por isso nunca a meio de uma leitura. */
    private fun closeIfIdle() {
        if (playwright != null && idleExpired(lastUsed, nowMs(), idleCloseMs)) resetQuietly()
    }

    private fun resetQuietly() {
        runCatching { context?.close() }
        runCatching { browser?.close() }
        runCatching { playwright?.close() }
        context = null
        browser = null
        playwright = null
    }

    private fun ensureContext(): BrowserContext {
        if (browser?.isConnected == false) resetQuietly()
        context?.let { return it }
        val pw = playwright ?: Playwright.create().also { playwright = it }
        try {
            val b = pw.chromium().launch(BrowserType.LaunchOptions().setHeadless(true))
            browser = b
            return b.newContext(
                Browser.NewContextOptions().setUserAgent(FETCH_USER_AGENT).setLocale("pt-PT")
                    .setExtraHTTPHeaders(mapOf("Accept-Language" to FETCH_ACCEPT_LANGUAGE)),
            ).also { context = it }
        } catch (e: Exception) {
            resetQuietly()
            throw e
        }
    }

    private fun fetchOnce(url: String): FetchedPage {
        val deadline = nowMs() + timeoutMs
        val page = ensureContext().newPage()
        try {
            val resp = page.navigate(
                url,
                Page.NavigateOptions().setTimeout(maxOf(1L, remainingMs(deadline, nowMs())).toDouble())
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED),
            )
            val ready = try {
                page.waitForFunction(
                    PRICE_READY_JS, null,
                    Page.WaitForFunctionOptions().setTimeout(maxOf(1L, remainingMs(deadline, nowMs())).toDouble()),
                )
                true
            } catch (_: TimeoutError) {
                false // devolve o DOM como está
            }
            return FetchedPage(page.url(), effectiveStatus(resp?.status() ?: 200, ready), page.content())
        } finally {
            runCatching { page.close() }
        }
    }

    override suspend fun fetch(url: String): FetchedPage = mutex.withLock {
        withContext(dispatcher) {
            try {
                fetchOnce(url)
            } catch (e: TimeoutError) {
                throw e
            } catch (e: PlaywrightException) {
                // Chromium caiu ou desligou-se: recomeça do zero e tenta uma vez.
                resetQuietly()
                fetchOnce(url)
            } finally {
                lastUsed = nowMs()
                executor.schedule({ closeIfIdle() }, idleCloseMs, TimeUnit.MILLISECONDS)
            }
        }
    }

    override fun close() {
        try {
            executor.submit { resetQuietly() }.get()
        } finally {
            // Sem esperar pelas verificações de inactividade que ainda estão agendadas.
            executor.shutdownNow()
        }
    }

    private companion object {
        const val PRICE_READY_JS = """() => {
            if (document.querySelector('meta[property="og:price:amount"], meta[property="product:price:amount"], [itemprop="price"]')) return true;
            return Array.from(document.querySelectorAll('script[type="application/ld+json"]'))
                .some(s => /"@type"\s*:\s*\[?\s*"Product"/.test(s.textContent || ''));
        }"""
    }
}
