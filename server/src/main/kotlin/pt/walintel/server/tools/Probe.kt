package pt.walintel.server.tools

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.options.WaitUntilState
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.net.URLEncoder

const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/126.0.0.0 Mobile Safari/537.36"
private const val MAX_BYTES = 2L * 1024 * 1024
private val CHALLENGE = listOf("Just a moment", "cf-chl", "captcha-delivery", "Access Denied", "datadome")

fun isChallenge(html: String) = CHALLENGE.any { html.contains(it, ignoreCase = true) }

private val http = OkHttpClient.Builder().followRedirects(true).build()

private data class Http(val code: Int, val html: String)

private fun httpGet(url: String): Http = try {
    val req = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        .header("Accept-Language", "pt-PT,pt;q=0.9").build()
    http.newCall(req).execute().use { r ->
        val body = r.body?.source()?.let { s ->
            s.request(MAX_BYTES)
            s.buffer.readByteString(minOf(s.buffer.size, MAX_BYTES)).utf8()
        }.orEmpty()
        Http(r.code, body)
    }
} catch (e: Exception) {
    Http(-1, "")
}

private class Chromium : AutoCloseable {
    val pw: Playwright = Playwright.create()
    val browser: Browser = pw.chromium().launch(BrowserType.LaunchOptions().setHeadless(true))
    val ctx = browser.newContext(
        Browser.NewContextOptions().setUserAgent(USER_AGENT).setLocale("pt-PT")
            .setExtraHTTPHeaders(mapOf("Accept-Language" to "pt-PT,pt;q=0.9")),
    )

    fun load(url: String): Pair<Page, Int> {
        val page = ctx.newPage()
        val resp = page.navigate(url, Page.NavigateOptions().setTimeout(15000.0).setWaitUntil(WaitUntilState.DOMCONTENTLOADED))
        try {
            page.waitForLoadState(com.microsoft.playwright.options.LoadState.NETWORKIDLE, Page.WaitForLoadStateOptions().setTimeout(15000.0))
        } catch (_: Exception) {
        }
        return page to (resp?.status() ?: -1)
    }

    override fun close() {
        browser.close(); pw.close()
    }
}

private fun save(path: String, html: String) {
    val f = File(path); f.absoluteFile.parentFile.mkdirs(); f.writeText(html)
}

private fun fetch(url: String, out: String) {
    val h = httpGet(url)
    if (h.code in 200..299 && !isChallenge(h.html) && h.html.isNotBlank()) {
        save(out, h.html)
        println("RESULT code=${h.code} size=${h.html.length} mode=HTTP challenge=false file=$out")
        return
    }
    println("HTTP code=${h.code} size=${h.html.length} challenge=${isChallenge(h.html)} -> Chromium")
    Chromium().use { c ->
        try {
            val (page, code) = c.load(url)
            val html = page.content()
            save(out, html)
            println("RESULT code=$code size=${html.length} mode=Chromium challenge=${isChallenge(html)} title=${page.title()} file=$out")
        } catch (e: Exception) {
            println("RESULT code=-1 size=0 mode=Chromium challenge=unknown error=${e.message?.lines()?.firstOrNull()}")
        }
    }
}

private fun kk(query: String, dir: String, tag: String) {
    Chromium().use { c ->
        val q = URLEncoder.encode(query, "UTF-8")
        val (page, code) = c.load("https://www.kuantokusta.pt/search?q=$q")
        var html = page.content()
        save("$dir/search-$tag.html", html)
        println("SEARCH code=$code size=${html.length} challenge=${isChallenge(html)} url=${page.url()} title=${page.title()}")
        val doc = Jsoup.parse(html, page.url())
        val first = doc.select("a[href*=/p/]").firstOrNull()?.absUrl("href")
        if (first == null) { println("NO_PRODUCT_LINK"); return }
        Thread.sleep(3000)
        val (p2, code2) = c.load(first)
        html = p2.content()
        save("$dir/product-$tag.html", html)
        println("PRODUCT code=$code2 size=${html.length} challenge=${isChallenge(html)} url=${p2.url()} title=${p2.title()}")
        val d2 = Jsoup.parse(html, p2.url())
        d2.select("a[href]").filter { it.text().contains("€") }.take(25).forEach {
            println("OFFER ${it.text().replace(Regex("\\s+"), " ").take(90)} -> ${it.absUrl("href").take(140)}")
        }
    }
}

private val SENSITIVE = Regex("csrf|session|token|request-?id|ubid|cookie|x-amz", RegexOption.IGNORE_CASE)
private val SENSITIVE_VALUE = Regex("csrf|session-?id|request-?id|[?&;]token=", RegexOption.IGNORE_CASE)
private val PRODUCT_SCRIPT = Regex("""\bean\s*=\s*'\d+'""")

/** Remove scripts, estilos, svg, noscript, comentarios, inputs escondidos e atributos de sessao; guarda so HTML publico. */
fun trimHtml(html: String): String {
    val doc = Jsoup.parse(html)
    doc.select("script").forEach { s ->
        val keep = s.attr("type").equals("application/ld+json", true) ||
            (!s.hasAttr("src") && PRODUCT_SCRIPT.containsMatchIn(s.data()))
        if (!keep) s.remove()
    }
    doc.select("style, svg, noscript, input[type=hidden], link[rel=stylesheet], link[rel=preload]").remove()
    doc.select("meta").filter { SENSITIVE.containsMatchIn(it.attr("name")) || SENSITIVE.containsMatchIn(it.attr("http-equiv")) }
        .forEach { it.remove() }
    fun stripComments(n: org.jsoup.nodes.Node) {
        n.childNodes().toList().forEach { c ->
            if (c is org.jsoup.nodes.Comment) c.remove() else stripComments(c)
        }
    }
    stripComments(doc)
    doc.allElements.forEach { e ->
        e.attributes().asList().filter { SENSITIVE_VALUE.containsMatchIn(it.value) || SENSITIVE.containsMatchIn(it.key) }
            .map { it.key }.forEach { e.removeAttr(it) }
    }
    return doc.outerHtml()
}

private fun trim(dir: String) {
    File(dir).listFiles { f -> f.extension == "html" }?.sorted()?.forEach { f ->
        val before = f.length()
        f.writeText(trimHtml(f.readText()))
        println("TRIM ${f.name} $before -> ${f.length()}")
    }
}

private fun readProduct(url: String, forceBrowser: Boolean) {
    pt.walintel.server.read.BrowserFetcher().use { browser ->
        val reader = pt.walintel.server.read.ProductReader(
            pt.walintel.server.read.HttpFetcher(http), browser, pt.walintel.server.read.StorePacer(),
        )
        val result = kotlinx.coroutines.runBlocking { reader.read(url, forceBrowser) }
        println("READ $result")
    }
}

/** Guarda a pagina tal como o BrowserFetcher (Chromium por omissao) a devolve; so para paginas publicas. */
private fun fetchBrowser(url: String, out: String) {
    pt.walintel.server.read.BrowserFetcher().use { b ->
        val p = kotlinx.coroutines.runBlocking { b.fetch(url) }
        save(out, p.html)
        println("RESULT code=${p.status} size=${p.html.length} mode=Chromium challenge=${isChallenge(p.html)} file=$out")
    }
}

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "fetchb" -> fetchBrowser(args[1], args[2])
        "trim" -> trim(args[1])
        "fetch" -> fetch(args[1], args[2])
        "read" -> readProduct(args[1], args.drop(2).contains("--browser"))
        "kk" -> kk(args[1], args.getOrElse(2) { "server/src/test/resources/kuantokusta" }, args.getOrElse(3) { "x" })
        else -> println("uso: fetch <url> <ficheiro> | fetchb <url> <ficheiro> | read <url> [--browser] | kk <consulta> [dir] [etiqueta]")
    }
}
