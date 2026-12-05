package pt.walintel.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.ContentTransformationException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.routing.RoutingCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import pt.walintel.core.wishlist.*
import pt.walintel.server.store.WishlistStore
import java.security.MessageDigest
import java.time.Clock
import java.util.logging.Level
import java.util.logging.Logger

@Serializable data class ErrorDto(val error: String)

private val log = Logger.getLogger("pt.walintel.server.Api")

val ApiJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

private fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

/**
 * A API HTTP. [token] é lido a cada pedido (só leitura; null = nenhum código, tudo 401), para que `new-token` produza efeito sem reiniciar.
 * [scope] corre o trabalho que continua depois da resposta (actualizações pedidas pela app).
 */
fun Application.walintelApi(
    service: WishlistService,
    store: WishlistStore,
    token: () -> String?,
    version: String,
    clock: Clock,
    scope: CoroutineScope,
) {
    install(ContentNegotiation) { json(ApiJson) }
    install(Authentication) {
        bearer("api") {
            authenticate { cred -> token()?.let { t -> if (constantTimeEquals(cred.token, t)) Unit else null } }
        }
    }
    install(StatusPages) {
        status(HttpStatusCode.Unauthorized) { call, _ ->
            call.respond(HttpStatusCode.Unauthorized, ErrorDto("não autorizado"))
        }
        exception<IllegalArgumentException> { call, e -> call.respond(HttpStatusCode.BadRequest, ErrorDto(e.message ?: "pedido inválido")) }
        exception<UnsupportedMediaTypeException> { call, _ -> call.respond(HttpStatusCode.UnsupportedMediaType, ErrorDto("pedido inválido")) }
        exception<ContentTransformationException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ErrorDto("pedido inválido")) }
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ErrorDto("pedido inválido")) }
        exception<SerializationException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ErrorDto("pedido inválido")) }
        exception<NoSuchElementException> { call, _ -> call.respond(HttpStatusCode.NotFound, ErrorDto("não encontrado")) }
        exception<Throwable> { call, e ->
            if (e is CancellationException) throw e
            log.log(Level.SEVERE, "Erro interno", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorDto("erro interno"))
        }
    }

    suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    fun idOf(call: RoutingCall): Long =
        call.parameters["id"]?.toLongOrNull() ?: throw NoSuchElementException("id")

    suspend fun requireProduct(id: Long) {
        if (io { store.snapshot().products.none { it.id == id } }) throw NoSuchElementException("produto $id")
    }

    suspend fun requireList(id: Long) {
        if (io { store.snapshot().lists.none { it.id == id } }) throw NoSuchElementException("lista $id")
    }

    suspend fun offerDto(id: Long): OfferDto =
        io { store.snapshot().offers.firstOrNull { it.id == id } } ?: throw NoSuchElementException("oferta $id")

    routing {
        route("/api/v1") {
            get("/info") { call.respond(InfoDto(version, API_VERSION)) }

            authenticate("api") {
                get("/wishlist") { call.respond(io { store.snapshot() }) }

                // ---------- listas ----------
                post("/lists") {
                    val req = call.receive<NewListRequest>()
                    if (req.name.isBlank()) throw IllegalArgumentException("nome da lista em falta")
                    call.respond(HttpStatusCode.Created, io { store.createList(req) })
                }
                patch("/lists/{id}") {
                    val req = call.receive<UpdateListRequest>()
                    call.respond(io { store.updateList(idOf(call), req) })
                }
                delete("/lists/{id}") {
                    val id = idOf(call)
                    requireList(id)
                    io { store.deleteList(id) }
                    call.respond(HttpStatusCode.NoContent)
                }

                // ---------- produtos ----------
                post("/products") {
                    val req = call.receive<AddProductRequest>()
                    if (io { store.snapshot().lists.none { it.id == req.listId } }) throw IllegalArgumentException("lista inexistente")
                    call.respond(HttpStatusCode.Accepted, service.addProduct(req))
                }
                patch("/products/{id}") {
                    val id = idOf(call)
                    val req = call.receive<UpdateProductRequest>()
                    requireProduct(id)
                    req.listId?.let { if (io { store.snapshot().lists.none { l -> l.id == it } }) throw IllegalArgumentException("lista inexistente") }
                    call.respond(service.updateProduct(id, req))
                }
                delete("/products/{id}") {
                    val id = idOf(call)
                    requireProduct(id)
                    io { store.deleteProduct(id) }
                    call.respond(HttpStatusCode.NoContent)
                }
                post("/products/{id}/refresh") {
                    val id = idOf(call)
                    requireProduct(id)
                    scope.launch {
                        try {
                            service.refreshProduct(id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            log.log(Level.WARNING, "Actualização do produto $id falhou", e)
                        }
                    }
                    call.respond(HttpStatusCode.Accepted)
                }
                get("/products/{id}/history") {
                    val id = idOf(call)
                    requireProduct(id)
                    call.respond(io { store.history(id) })
                }

                // ---------- ofertas ----------
                post("/products/{id}/offers") {
                    val id = idOf(call)
                    val req = call.receive<AddOfferRequest>()
                    when (val r = service.addOffer(id, req.url)) {
                        is AddOfferResult.Added -> call.respond(HttpStatusCode.Created, r.offer)
                        AddOfferResult.Duplicate -> call.respond(HttpStatusCode.Conflict, ErrorDto("Esta loja já está neste produto"))
                        AddOfferResult.DifferentProduct ->
                            call.respond(HttpStatusCode.UnprocessableEntity, ErrorDto("Esta página é de outro produto"))
                    }
                }
                post("/products/{id}/offers/phone") {
                    val id = idOf(call)
                    val req = call.receive<PhoneReadRequest>()
                    when (val r = service.addPhoneOffer(id, req)) {
                        is PhoneOfferResult.Created -> call.respond(HttpStatusCode.Created, r.offer)
                        is PhoneOfferResult.Updated -> call.respond(r.offer)
                        PhoneOfferResult.DifferentProduct ->
                            call.respond(HttpStatusCode.UnprocessableEntity, ErrorDto("Esta página é de outro produto"))
                        PhoneOfferResult.Rejected ->
                            call.respond(HttpStatusCode.Conflict, ErrorDto("Já disseste que esta oferta não é o mesmo produto"))
                    }
                }
                post("/offers/{id}/confirm") {
                    val id = idOf(call)
                    offerDto(id)
                    service.confirm(id)
                    call.respond(offerDto(id))
                }
                post("/offers/{id}/reject") {
                    val id = idOf(call)
                    offerDto(id)
                    service.reject(id)
                    call.respond(offerDto(id))
                }
                put("/offers/{id}/manual") {
                    val id = idOf(call)
                    val req = call.receive<ManualPriceRequest>()
                    offerDto(id)
                    call.respond(service.setManualPrice(id, req.priceCents))
                }

                post("/offers/{id}/phone-read") {
                    val id = idOf(call)
                    val req = call.receive<PhoneReadRequest>()
                    offerDto(id)
                    when (val r = service.recordPhoneRead(id, req)) {
                        is PhoneReadResult.Recorded -> call.respond(r.offer)
                        PhoneReadResult.DifferentProduct ->
                            call.respond(HttpStatusCode.UnprocessableEntity, ErrorDto("Esta página é de outro produto"))
                    }
                }

                // ---------- o resto ----------
                get("/events") {
                    val since = call.request.queryParameters["since"]?.let {
                        it.toLongOrNull() ?: throw IllegalArgumentException("since inválido")
                    }
                    call.respond(io { store.events(since) })
                }
                get("/health/stores") { call.respond(io { store.storeHealth(clock.millis()) }) }
                get("/search") {
                    val q = call.request.queryParameters["q"].orEmpty().trim()
                    if (q.isEmpty()) {
                        call.respond(emptyList<SearchResultDto>())
                    } else {
                        try {
                            call.respond(service.search(q))
                        } catch (e: SearchFailedException) {
                            call.respond(HttpStatusCode.BadGateway, ErrorDto(e.message ?: "Não consegui pesquisar nas lojas"))
                        }
                    }
                }
            }
        }
    }
}
