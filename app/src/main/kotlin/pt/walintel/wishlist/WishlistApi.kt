package pt.walintel.wishlist

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import pt.walintel.core.wishlist.*
import pt.walintel.data.ServerConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What can go wrong talking to the wishlist server. */
sealed class ApiError(message: String?) : Exception(message) {
    /** No answer: Tailscale off, server down, wrong address, timeout, TLS failure. */
    class Unreachable : ApiError("sem ligação ao servidor")

    /**
     * A search or a store link took too long (or got no answer): only that request failed, the
     * connection is not marked as down. See [WishlistRepository.search] and [WishlistRepository.addOffer].
     */
    class Slow : ApiError("o servidor está a demorar")

    /** No server is set up on this phone (not a connection problem: the state says `configured = false`). */
    class NotConfigured : ApiError("sem servidor configurado")

    /** 401: the access code is wrong (or was renewed). */
    class Unauthorized : ApiError("código errado")

    /** The server speaks another API version (or sent an answer this app cannot read). */
    class Incompatible(val serverVersion: String, val serverApiVersion: Int? = null) :
        ApiError("versão do servidor incompatível: $serverVersion")

    /** Any other error status; [message] is the server's pt-PT `error` text, ready to show. */
    class Http(val code: Int, override val message: String) : ApiError(message)
}

/** Lenient on purpose: a newer server may add fields. */
val WishlistJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

/** One method per route of the server's API (`/api/v1`). Never logs the token. */
class WishlistApi(
    private val client: OkHttpClient,
    private val json: Json = WishlistJson,
    private val slowCallMillis: Long = SLOW_CALL_SECONDS * 1_000,
) {
    /**
     * For the two calls the server answers only after reading the stores (a search, a store link):
     * up to [slowCallMillis] in all. Shares the pool of [client].
     */
    private val slowClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(slowCallMillis, TimeUnit.MILLISECONDS)
            .callTimeout(slowCallMillis, TimeUnit.MILLISECONDS)
            .build()
    }

    /** `GET /info` (no token). Throws [ApiError.Incompatible] when the API version differs. */
    suspend fun info(config: ServerConfig): InfoDto {
        val info = call(config, "GET", "info", auth = false) { json.decodeFromString<InfoDto>(it) }
        if (info.apiVersion != API_VERSION) throw ApiError.Incompatible(info.version, info.apiVersion)
        return info
    }

    suspend fun wishlist(config: ServerConfig): WishlistDto =
        call(config, "GET", "wishlist") { json.decodeFromString<WishlistDto>(it) }

    suspend fun createList(config: ServerConfig, request: NewListRequest): ListDto =
        call(config, "POST", "lists", body = json.encodeToString(request)) { json.decodeFromString<ListDto>(it) }

    suspend fun updateList(config: ServerConfig, id: Long, request: UpdateListRequest): ListDto =
        call(config, "PATCH", "lists/$id", body = json.encodeToString(request)) { json.decodeFromString<ListDto>(it) }

    suspend fun deleteList(config: ServerConfig, id: Long) {
        call(config, "DELETE", "lists/$id") { }
    }

    /** 202: the product exists at once; its offers are discovered in the background. */
    suspend fun addProduct(config: ServerConfig, request: AddProductRequest): ProductDto =
        call(config, "POST", "products", body = json.encodeToString(request)) { json.decodeFromString<ProductDto>(it) }

    suspend fun updateProduct(config: ServerConfig, id: Long, request: UpdateProductRequest): ProductDto =
        call(config, "PATCH", "products/$id", body = json.encodeToString(request)) { json.decodeFromString<ProductDto>(it) }

    suspend fun deleteProduct(config: ServerConfig, id: Long) {
        call(config, "DELETE", "products/$id") { }
    }

    suspend fun refresh(config: ServerConfig, productId: Long) {
        call(config, "POST", "products/$productId/refresh") { }
    }

    suspend fun history(config: ServerConfig, productId: Long): HistoryDto =
        call(config, "GET", "products/$productId/history") { json.decodeFromString<HistoryDto>(it) }

    /** Waits up to [SLOW_CALL_SECONDS]: the server reads the page before answering. */
    suspend fun addOffer(config: ServerConfig, productId: Long, url: String): OfferDto =
        call(config, "POST", "products/$productId/offers", body = json.encodeToString(AddOfferRequest(url)), slow = true) {
            json.decodeFromString<OfferDto>(it)
        }

    suspend fun confirm(config: ServerConfig, offerId: Long): OfferDto =
        call(config, "POST", "offers/$offerId/confirm") { json.decodeFromString<OfferDto>(it) }

    suspend fun reject(config: ServerConfig, offerId: Long): OfferDto =
        call(config, "POST", "offers/$offerId/reject") { json.decodeFromString<OfferDto>(it) }

    suspend fun manualPrice(config: ServerConfig, offerId: Long, priceCents: Long): OfferDto =
        call(config, "PUT", "offers/$offerId/manual", body = json.encodeToString(ManualPriceRequest(priceCents))) {
            json.decodeFromString<OfferDto>(it)
        }

    /** 200 the updated offer; 404 gone; 422 "Esta página é de outro produto" (an [ApiError.Http]). */
    suspend fun phoneRead(config: ServerConfig, offerId: Long, request: PhoneReadRequest): OfferDto =
        call(config, "POST", "offers/$offerId/phone-read", body = json.encodeToString(request)) {
            json.decodeFromString<OfferDto>(it)
        }

    /**
     * 201 a new offer, 200 the one already there; 404 gone; 422 "Esta página é de outro produto";
     * 409 "Já disseste que esta oferta não é o mesmo produto" (both [ApiError.Http]).
     */
    suspend fun addPhoneOffer(config: ServerConfig, productId: Long, request: PhoneReadRequest): OfferDto =
        call(config, "POST", "products/$productId/offers/phone", body = json.encodeToString(request)) {
            json.decodeFromString<OfferDto>(it)
        }

    suspend fun events(config: ServerConfig, since: Long? = null): List<EventDto> =
        call(config, "GET", "events", query = since?.let { "since" to it.toString() }) {
            json.decodeFromString<List<EventDto>>(it)
        }

    suspend fun storeHealth(config: ServerConfig): List<StoreHealthDto> =
        call(config, "GET", "health/stores") { json.decodeFromString<List<StoreHealthDto>>(it) }

    /** Waits up to [SLOW_CALL_SECONDS]: the server asks the stores before answering. */
    suspend fun search(config: ServerConfig, q: String): List<SearchResultDto> =
        call(config, "GET", "search", query = "q" to q, slow = true) { json.decodeFromString<List<SearchResultDto>>(it) }

    // ---------- plumbing ----------

    private suspend fun <T> call(
        config: ServerConfig,
        method: String,
        path: String,
        auth: Boolean = true,
        query: Pair<String, String>? = null,
        body: String? = null,
        slow: Boolean = false,
        parse: (String) -> T,
    ): T {
        val text = execute(config, method, path, auth, query, body, slow)
        return try {
            parse(text)
        } catch (_: SerializationException) {
            throw ApiError.Incompatible("?")
        } catch (_: IllegalArgumentException) {
            throw ApiError.Incompatible("?")
        }
    }

    private suspend fun execute(
        config: ServerConfig,
        method: String,
        path: String,
        auth: Boolean,
        query: Pair<String, String>?,
        body: String?,
        slow: Boolean,
    ): String {
        val base = config.url.trim().toHttpUrlOrNull() ?: throw ApiError.Unreachable()
        val url = base.newBuilder().addPathSegments("api/v1/$path").apply {
            query?.let { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val requestBody: RequestBody? = when {
            body != null -> body.toRequestBody(JSON_TYPE)
            method == "GET" || method == "DELETE" -> null
            else -> ByteArray(0).toRequestBody(null)
        }
        val request = Request.Builder().url(url).method(method, requestBody).apply {
            if (auth) header("Authorization", "Bearer ${config.token}")
            header("Accept", "application/json")
        }.build()
        val response = try {
            (if (slow) slowClient else client).newCall(request).await()
        } catch (_: IOException) {
            throw ApiError.Unreachable()
        }
        response.use { r ->
            val text = try {
                r.body.string()
            } catch (_: IOException) {
                throw ApiError.Unreachable()
            }
            if (r.isSuccessful) return text
            if (r.code == 401) throw ApiError.Unauthorized()
            throw ApiError.Http(r.code, errorText(text) ?: r.message.ifBlank { "erro ${r.code}" })
        }
    }

    private fun errorText(text: String): String? = try {
        json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content
    } catch (_: Exception) {
        null
    }

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** How long a search or a store link may take, all in. */
        const val SLOW_CALL_SECONDS = 90L
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}
