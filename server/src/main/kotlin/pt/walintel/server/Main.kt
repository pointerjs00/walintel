package pt.walintel.server

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import pt.walintel.server.discover.adapters.defaultSources
import pt.walintel.server.read.BrowserFetcher
import pt.walintel.server.read.HttpFetcher
import pt.walintel.server.read.ProductReader
import pt.walintel.server.read.StorePacer
import pt.walintel.server.store.Backups
import pt.walintel.server.store.Token
import pt.walintel.server.store.WishlistStore
import java.net.URLEncoder
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Clock
import java.time.ZoneId
import java.util.Properties
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private object Env {
    val dataDir: Path get() = Paths.get(System.getenv("WALINTEL_DATA") ?: "/data")
    val port: Int get() = System.getenv("WALINTEL_PORT")?.toIntOrNull() ?: 8787
    val publicUrl: String? get() = System.getenv("WALINTEL_PUBLIC_URL")
    val zone: ZoneId get() = serverZone(System.getenv("TZ"))
}

/** O fuso dos dias do histórico e das cópias diárias: o de `TZ`, ou Europe/Lisbon se faltar ou não for válido. */
fun serverZone(tz: String?): ZoneId =
    tz?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.of("Europe/Lisbon")

fun serverVersion(): String =
    Properties().also { p ->
        object {}.javaClass.getResourceAsStream("/walintel-version.properties")?.use { p.load(it) }
    }.getProperty("version") ?: "dev"

fun pairingLink(publicUrl: String, token: String): String =
    "walintel://servidor?url=${URLEncoder.encode(publicUrl, Charsets.UTF_8)}&token=$token"

/**
 * O que o servidor escreve para ligar o telemóvel: a ligação e, em linhas à parte, o endereço e o
 * código (para copiar à mão). A app só aceita `https://`: sem [publicUrl] assim, avisa em vez de
 * escrever uma ligação que não serviria.
 */
fun pairingLines(publicUrl: String?, token: String): List<String> {
    val url = publicUrl?.trim()?.trimEnd('/')
    val host = url?.takeIf { it.startsWith("https://") }?.let { runCatching { java.net.URI(it).host }.getOrNull() }
    return if (url != null && !host.isNullOrBlank()) {
        listOf("Ligação para o telemóvel: ${pairingLink(url, token)}", "Endereço: $url", "Código: $token")
    } else {
        listOf("Aviso: Define WALINTEL_PUBLIC_URL com o endereço https do Tailscale para gerar a ligação", "Código: $token")
    }
}

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        null -> runServer()
        "new-token" -> {
            val token = Token.rotate(Env.dataDir)
            println("Código novo. O anterior deixou de valer.")
            pairingLines(Env.publicUrl, token).forEach(::println)
        }
        else -> {
            System.err.println("Uso: walintel-server [new-token]")
            exitProcess(2)
        }
    }
}

private fun runServer() {
    val dataDir = Env.dataDir
    val clock = Clock.system(Env.zone)
    val version = serverVersion()
    val token = Token.loadOrCreate(dataDir)

    val store = WishlistStore(dataDir.resolve("walintel.db"), clock)
    val client = OkHttpClient.Builder()
        .followRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    val http = HttpFetcher(client)
    val browser = BrowserFetcher()
    val pacer = StorePacer()
    val reader = ProductReader(http, browser, pacer)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val service = WishlistService(store, reader, defaultSources(http, browser, pacer), clock, scope)
    val scheduler = Scheduler(service, Backups(dataDir, clock), store, clock)

    val server = embeddedServer(CIO, port = Env.port, host = "127.0.0.1") {
        walintelApi(service, store, { Token.read(dataDir) }, version, clock, scope)
    }

    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { server.stop(500, 2_000) }
        scope.cancel()
        runCatching { browser.close() }
        runCatching { store.close() }
    })

    scheduler.start(scope)
    server.start(wait = false)
    println("WalIntel servidor $version a escutar em 127.0.0.1:${Env.port}")
    pairingLines(Env.publicUrl, token).forEach(::println)
    Thread.currentThread().join()
}
