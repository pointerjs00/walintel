package pt.walintel.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pt.walintel.core.wishlist.*
import pt.walintel.core.wishlist.OfferSource as OfferOrigin
import pt.walintel.server.discover.OfferSource
import pt.walintel.server.read.ProductReader
import pt.walintel.server.read.ReadResult
import pt.walintel.server.store.WishlistStore
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.util.logging.Level
import java.util.logging.Logger

/** Nenhuma loja respondeu à pesquisa (todas falharam ou não acabaram a tempo). */
class SearchFailedException : RuntimeException("Não consegui pesquisar nas lojas")

sealed interface AddOfferResult {
    data class Added(val offer: OfferDto) : AddOfferResult
    data object Duplicate : AddOfferResult
    data object DifferentProduct : AddOfferResult
}

sealed interface PhoneReadResult {
    data class Recorded(val offer: OfferDto) : PhoneReadResult
    data object DifferentProduct : PhoneReadResult
}

sealed interface PhoneOfferResult {
    data class Created(val offer: OfferDto) : PhoneOfferResult
    data class Updated(val offer: OfferDto) : PhoneOfferResult
    data object DifferentProduct : PhoneOfferResult
    data object Rejected : PhoneOfferResult
}

/**
 * Adiciona produtos, descobre a mesma coisa noutras lojas, actualiza preços e regista eventos.
 * As chamadas ao [store] são bloqueantes e correm em [io].
 */
class WishlistService(
    private val store: WishlistStore,
    private val reader: ProductReader,
    private val sources: List<OfferSource>,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : DueWork {
    private val log = Logger.getLogger(WishlistService::class.java.name)

    private suspend fun <T> db(block: () -> T): T = withContext(io) { block() }

    // ---------- adicionar ----------

    private fun requireValidUrl(url: String) {
        val uri = runCatching { URI(url.trim()) }.getOrNull()
        val ok = uri != null && uri.scheme?.lowercase() in setOf("http", "https") &&
            !uri.host.isNullOrBlank() && storeNameFor(url).isNotBlank()
        if (!ok) throw IllegalArgumentException("link inválido")
    }

    suspend fun addProduct(req: AddProductRequest): ProductDto {
        requireValidUrl(req.url)
        val product = db { store.createProduct(req.listId, provisionalName(req.url), req.url) }
        scope.launch {
            try {
                discoverNew(product.id, req.url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.log(Level.WARNING, "Descoberta falhou (produto ${product.id})", e)
            }
        }
        return product
    }

    /** A descoberta inicial; o estado final fica sempre gravado, haja o que houver. */
    private suspend fun discoverNew(productId: Long, url: String) {
        var state = DiscoveryState.FAILED
        try {
            val read = reader.read(url)
            val originOk = read is ReadResult.Ok
            var ref = ProductInfo(provisionalName(url), null, null, null, null, null, null, null, null)
            // Um link de partilha da app da loja fica com o endereço e a loja para onde redirecionou.
            val offerUrl = if (read is ReadResult.Ok) finalOfferUrl(url, read) else url
            val offer = db { store.upsertOffer(productId, offerUrl, storeNameFor(offerUrl), OfferOrigin.ORIGIN, OfferState.CONFIRMED) }
            if (read is ReadResult.Ok) {
                ref = read.info
                // O nome provisório (do URL) dá lugar ao nome lido da loja.
                read.info.name?.takeIf { it.isNotBlank() }?.let { n ->
                    db { store.renameIfEquals(productId, provisionalName(url), n) }
                }
                db { store.setProductInfo(productId, read.info) }
                if (offer != null) db { store.recordRead(offer.id, read.info, read.mode, null) }
            } else if (read is ReadResult.Failed && offer != null) {
                db { store.recordRead(offer.id, null, read.mode, read.reason) }
                checkStoreFailing(offer.store)
            }
            // Sem recompute por oferta: o que se encontra ao adicionar não pode gerar avisos.
            val found = discover(productId, ref, offerUrl, recomputeEach = false)
            silentWatch(productId)
            state = if (originOk || found > 0) DiscoveryState.DONE else DiscoveryState.FAILED
        } finally {
            withContext(NonCancellable) { db { store.setDiscovery(productId, state) } }
        }
    }

    /** Fixa a referência do watch no mais barato actual, sem eventos. */
    private suspend fun silentWatch(productId: Long) = db {
        synchronized(store) {
            val snap = store.snapshot()
            val product = snap.products.firstOrNull { it.id == productId } ?: return@synchronized
            val confirmed = snap.offers.filter { it.productId == productId && it.state == OfferState.CONFIRMED && it.priceCents != null }
            if (confirmed.isEmpty()) return@synchronized
            val lowestCents = lowestOffer(confirmed, clock.millis())?.let { effectiveCents(it) }
            val (next, _) = advanceWatch(PriceWatch(null, null, false), lowestCents, confirmed.any { it.available != false }, product.targetPriceCents)
            store.saveWatch(productId, next)
        }
    }

    /** Pergunta a cada fonte e guarda as ofertas novas. Devolve quantas ofertas novas ficaram guardadas. */
    private suspend fun discover(productId: Long, ref: ProductInfo, sourceUrl: String?, recomputeEach: Boolean = true): Int {
        val originStore = sourceUrl?.let { storeNameFor(it) }
        var added = 0
        for (src in sources) {
            if (originStore != null && src.name.equals(originStore, ignoreCase = true)) continue
            val found = try {
                src.offersFor(ref, sourceUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.log(Level.WARNING, "Fonte ${src.name} falhou", e)
                continue
            }
            for (f in found) {
                try {
                    if (addCandidate(productId, ref, f.url, f.store, OfferOrigin.ADAPTER, userPasted = false, recompute = recomputeEach) is Candidate.Stored) added++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.log(Level.WARNING, "Oferta ${f.url} falhou", e)
                }
            }
        }
        return added
    }

    private fun knownUrls(productId: Long): Set<String> =
        store.snapshot().offers.filter { it.productId == productId }.map { canonicalOfferUrl(it.url) }.toSet()

    /**
     * O endereço a guardar para uma oferta lida: o canónico do URL final quando a leitura foi
     * redirecionada para outra página (um link de partilha da app da loja), senão [requested].
     */
    private fun finalOfferUrl(requested: String, read: ReadResult.Ok): String {
        val final = canonicalOfferUrl(read.finalUrl)
        if (final == canonicalOfferUrl(requested)) return requested
        val host = runCatching { URI(final).host }.getOrNull()
        return if (!host.isNullOrBlank() && storeNameFor(final).isNotBlank()) final else requested
    }

    private sealed interface Candidate {
        data class Stored(val offer: OfferDto) : Candidate

        /** Já existia (o URL pedido ou o URL final), incluindo rejeitada. */
        data object Known : Candidate
        data object Other : Candidate
        data object Unread : Candidate
    }

    /**
     * Lê [url] e guarda-a segundo o [matchProduct], com o endereço e a loja do URL final
     * ([finalOfferUrl]). Só [Candidate.Stored] guardou alguma coisa.
     */
    private suspend fun addCandidate(
        productId: Long,
        ref: ProductInfo,
        url: String,
        storeName: String,
        source: OfferOrigin,
        userPasted: Boolean,
        preRead: ReadResult? = null,
        recompute: Boolean = true,
    ): Candidate {
        if (canonicalOfferUrl(url) in db { knownUrls(productId) }) return Candidate.Known
        val read = (preRead ?: reader.read(url)) as? ReadResult.Ok ?: return Candidate.Unread
        val offerUrl = finalOfferUrl(url, read)
        val offerStore = if (offerUrl == url) storeName else storeNameFor(offerUrl)
        if (offerUrl != url && canonicalOfferUrl(offerUrl) in db { knownUrls(productId) }) return Candidate.Known
        val state = when (matchProduct(ref, read.info)) {
            Match.SAME -> OfferState.CONFIRMED
            Match.DIFFERENT -> return Candidate.Other
            Match.UNKNOWN ->
                if (userPasted && normalizeGtin(ref.gtin) == null && normalizeMpn(ref.mpn) == null) OfferState.CONFIRMED
                else OfferState.PROPOSED
        }
        val offer = db { store.upsertOffer(productId, offerUrl, offerStore, source, state) } ?: return Candidate.Known
        db { store.recordRead(offer.id, read.info, read.mode, null) }
        if (state == OfferState.PROPOSED) {
            db { store.addEvent(EventType.OFFER_PROPOSED, productId, offer.id, offer.store, read.info.priceCents) }
        }
        if (recompute) recompute(productId)
        return Candidate.Stored(db { store.snapshot().offers.first { it.id == offer.id } })
    }

    private fun productRef(p: ProductDto) = ProductInfo(p.name, p.brand, p.imageUrl, null, null, null, null, p.ean, p.mpn)

    /**
     * Uma oferta que o utilizador colou. Se a página não se deixa ler (uma loja que bloqueia os
     * pedidos), a oferta fica na mesma, confirmada, sem preço e com o erro: a app mostra «Não
     * consegui ler…» e aceita um preço escrito à mão.
     */
    suspend fun addOffer(productId: Long, url: String): AddOfferResult {
        requireValidUrl(url)
        val product = db { store.snapshot().products.firstOrNull { it.id == productId } }
            ?: throw NoSuchElementException("produto $productId")
        if (canonicalOfferUrl(url) in db { knownUrls(productId) }) return AddOfferResult.Duplicate
        val read = reader.read(url)
        if (read is ReadResult.Failed) {
            val offer = db { store.upsertOffer(productId, url, storeNameFor(url), OfferOrigin.ORIGIN, OfferState.CONFIRMED) }
                ?: return AddOfferResult.Duplicate
            db { store.recordRead(offer.id, null, read.mode, read.reason) }
            checkStoreFailing(offer.store)
            return AddOfferResult.Added(db { store.snapshot().offers.first { it.id == offer.id } })
        }
        val candidate = addCandidate(productId, productRef(product), url, storeNameFor(url), OfferOrigin.ORIGIN, userPasted = true, preRead = read)
        return when (candidate) {
            is Candidate.Stored -> AddOfferResult.Added(candidate.offer)
            Candidate.Known -> AddOfferResult.Duplicate
            Candidate.Other, Candidate.Unread -> AddOfferResult.DifferentProduct
        }
    }

    suspend fun confirm(offerId: Long) {
        db { store.setOfferState(offerId, OfferState.CONFIRMED) }
        recomputeOf(offerId)
    }

    suspend fun reject(offerId: Long) {
        db { store.setOfferState(offerId, OfferState.REJECTED) }
        recomputeOf(offerId)
    }

    private suspend fun recomputeOf(offerId: Long) {
        val productId = db { store.snapshot().offers.firstOrNull { it.id == offerId }?.productId } ?: return
        recompute(productId)
    }

    // ---------- actualizar ----------

    suspend fun refreshProduct(id: Long) {
        val offers = db {
            store.snapshot().offers.filter {
                it.productId == id && it.state != OfferState.REJECTED && it.source != OfferOrigin.MANUAL &&
                    it.mode != ReadMode.MANUAL && it.mode != ReadMode.PHONE
            }
        }
        for (o in offers) refreshOffer(o)
    }

    override suspend fun refreshDue() {
        for (o in db { store.offersDue(clock.millis(), REFRESH_EVERY) }) {
            try {
                refreshOffer(o)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.log(Level.WARNING, "Leitura da oferta ${o.id} falhou", e)
            }
        }
    }

    /**
     * Lê [o] no servidor. Uma oferta PHONE só chega aqui como sonda semanal ([WishlistStore.offersDue]):
     * se a leitura correr bem a oferta volta a ser lida pelo servidor; se falhar, fica como estava
     * (o store não lhe escreve o erro) e não conta para STORE_FAILING.
     */
    private suspend fun refreshOffer(o: OfferDto) {
        when (val r = reader.read(o.url)) {
            is ReadResult.Ok -> db { store.recordRead(o.id, r.info, r.mode, null) }
            is ReadResult.Failed -> {
                db { store.recordRead(o.id, null, r.mode, r.reason) }
                if (o.mode != ReadMode.PHONE) checkStoreFailing(o.store)
            }
        }
        recompute(o.productId)
    }

    override suspend fun rediscoverDue() {
        for (p in db { store.productsForRediscovery(clock.millis(), REDISCOVER_EVERY) }) {
            db { store.setDiscovery(p.id, DiscoveryState.RUNNING) }
            var state = DiscoveryState.FAILED
            try {
                discover(p.id, productRef(p), db { store.sourceUrl(p.id) })
                state = DiscoveryState.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.log(Level.WARNING, "Redescoberta falhou (produto ${p.id})", e)
            } finally {
                withContext(NonCancellable) { db { store.setDiscovery(p.id, state) } }
            }
        }
    }

    // ---------- pesquisa ----------

    /**
     * Pergunta a todas as fontes ao mesmo tempo (cada uma já vai ao ritmo da sua loja) e espera no
     * máximo [SEARCH_LIMIT_MS]; devolve o que chegou, pela ordem das fontes. As que não acabaram a
     * tempo são canceladas. Lança [SearchFailedException] se nenhuma respondeu.
     */
    suspend fun search(q: String): List<SearchResultDto> {
        if (sources.isEmpty()) return emptyList()
        // No âmbito do serviço: uma leitura bloqueante que demora a parar não atrasa a resposta.
        val jobs = sources.map { src ->
            scope.async {
                try {
                    src.search(q)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.log(Level.WARNING, "Pesquisa na fonte ${src.name} falhou", e)
                    null
                }
            }
        }
        try {
            withTimeoutOrNull(SEARCH_LIMIT_MS) { jobs.joinAll() }
            val answers = jobs.map { j -> if (j.isCompleted && !j.isCancelled) j.await() else null }
            if (answers.all { it == null }) throw SearchFailedException()
            return answers.filterNotNull().flatten().take(MAX_SEARCH)
        } finally {
            jobs.forEach { if (!it.isCompleted) it.cancel() }
        }
    }

    // ---------- watch e saúde ----------

    /** Recalcula o mais barato e grava os eventos que daí resultem. */
    // synchronized(store): lê-e-grava em várias chamadas ao store; o lock é o mesmo dos métodos
    // @Synchronized do store (reentrante), por isso duas actualizações concorrentes não duplicam eventos.
    private suspend fun recompute(productId: Long) = db { synchronized(store) { recomputeLocked(productId) } }

    /**
     * Chamar com o lock do store. Só há PRICE_DROP ou BELOW_TARGET se o preço da oferta mais barata
     * mudou (ou ela foi confirmada) desde a última gravação do watch: uma loja que volta de uma falha
     * ou de esgotado ao preço que tinha só reajusta a referência. [targetChanged]: o utilizador
     * acabou de mudar o preço-alvo (BELOW_TARGET pode disparar já).
     */
    private fun recomputeLocked(productId: Long, targetChanged: Boolean = false) {
        val snap = store.snapshot()
        val product = snap.products.firstOrNull { it.id == productId } ?: return
        val confirmed = snap.offers.filter { it.productId == productId && it.state == OfferState.CONFIRMED && it.priceCents != null }
        if (confirmed.isEmpty()) return
        val lowest = lowestOffer(confirmed, clock.millis())
        val anyAvailable = confirmed.any { it.available != false }
        val lowestCents = lowest?.let { effectiveCents(it) }
        val savedAt = store.watchSavedAt(productId)
        val priceMoved = lowest == null || savedAt == null ||
            (lowest.priceChangedAt ?: Long.MIN_VALUE) >= savedAt ||
            (store.offerConfirmedAt(lowest.id) ?: Long.MIN_VALUE) >= savedAt
        val (next, events) =
            advanceWatch(store.watch(productId), lowestCents, anyAvailable, product.targetPriceCents, priceMoved, targetChanged)
        events.forEach { store.addEvent(it, productId, lowest?.id, lowest?.store, lowestCents) }
        store.saveWatch(productId, next)
    }

    /** Actualiza o produto; se o preço-alvo mudou, reavalia o watch (BELOW_TARGET pode disparar já). */
    suspend fun updateProduct(id: Long, req: UpdateProductRequest): ProductDto = db {
        synchronized(store) {
            val updated = store.updateProduct(id, req)
            if (req.clearTarget || req.targetPriceCents != null) recomputeLocked(id, targetChanged = true)
            updated
        }
    }

    /** Preço escrito à mão: a oferta passa a MANUAL e o watch é reavaliado. */
    suspend fun setManualPrice(offerId: Long, cents: Long): OfferDto {
        if (cents <= 0) throw IllegalArgumentException("preço inválido")
        return db {
            synchronized(store) {
                store.setManualPrice(offerId, cents)
                val offer = store.snapshot().offers.first { it.id == offerId }
                recomputeLocked(offer.productId)
                offer
            }
        }
    }

    /**
     * Uma leitura feita no telemóvel (a loja bloqueia o servidor). Não mexe no estado nem no URL da
     * oferta; a oferta passa a PHONE, por isso o servidor deixa de a ler (salvo a sonda semanal).
     */
    suspend fun recordPhoneRead(offerId: Long, req: PhoneReadRequest): PhoneReadResult {
        if (req.priceCents <= 0) throw IllegalArgumentException("preço inválido")
        return db {
            synchronized(store) {
                val snap = store.snapshot()
                val offer = snap.offers.firstOrNull { it.id == offerId } ?: throw NoSuchElementException("oferta $offerId")
                val product = snap.products.first { it.id == offer.productId }
                val info = req.toProductInfo()
                if (matchProduct(productRef(product), info) == Match.DIFFERENT) return@synchronized PhoneReadResult.DifferentProduct
                store.recordRead(offerId, info, ReadMode.PHONE, null)
                recomputeLocked(offer.productId)
                PhoneReadResult.Recorded(store.snapshot().offers.first { it.id == offerId })
            }
        }
    }

    /**
     * Uma oferta encontrada no telemóvel (a loja bloqueia o servidor): cria-a CONFIRMED com a leitura
     * feita lá. Se o URL canónico já existe, grava a leitura nessa oferta (sem duplicar); se o
     * utilizador a rejeitou, [PhoneOfferResult.Rejected].
     *
     * Fica PHONE: [refreshProduct] não a lê. Como o servidor nunca a tentou, a próxima ronda de
     * [refreshDue] sonda-a uma vez (depois, de semana a semana): se a leitura falhar fica PHONE com o
     * preço do telemóvel; se correr bem passa a HTTP e a ser lida pelo servidor.
     */
    suspend fun addPhoneOffer(productId: Long, req: PhoneReadRequest): PhoneOfferResult {
        if (req.priceCents <= 0) throw IllegalArgumentException("preço inválido")
        requireValidUrl(req.finalUrl)
        return db {
            synchronized(store) {
                val snap = store.snapshot()
                val product = snap.products.firstOrNull { it.id == productId } ?: throw NoSuchElementException("produto $productId")
                val canonical = canonicalOfferUrl(req.finalUrl)
                val existing = snap.offers.firstOrNull { it.productId == productId && canonicalOfferUrl(it.url) == canonical }
                if (existing?.state == OfferState.REJECTED) return@synchronized PhoneOfferResult.Rejected
                val info = req.toProductInfo()
                if (matchProduct(productRef(product), info) == Match.DIFFERENT) return@synchronized PhoneOfferResult.DifferentProduct
                val offer = existing
                    ?: store.upsertOffer(productId, req.finalUrl, storeNameFor(req.finalUrl), OfferOrigin.ORIGIN, OfferState.CONFIRMED)!!
                // Tocar em «Adicionar» nesta página confirma a oferta que estava proposta.
                if (existing?.state == OfferState.PROPOSED) store.setOfferState(offer.id, OfferState.CONFIRMED)
                // recordRead passa de propósito uma oferta HTTP/MANUAL existente a PHONE.
                store.recordRead(offer.id, info, ReadMode.PHONE, null)
                recomputeLocked(productId)
                val saved = store.snapshot().offers.first { it.id == offer.id }
                if (existing == null) PhoneOfferResult.Created(saved) else PhoneOfferResult.Updated(saved)
            }
        }
    }

    /** Grava STORE_FAILING uma vez por período de falha: só se não houve leitura boa desde o último evento. */
    private suspend fun checkStoreFailing(storeName: String) = db {
        synchronized(store) {
            failingSince(store.readOutcomes(storeName)) ?: return@synchronized
            val lastEvent = store.lastEventAt(EventType.STORE_FAILING, storeName)
            val lastGood = store.lastGoodReadAt(storeName)
            if (lastEvent == null || (lastGood != null && lastGood > lastEvent)) {
                store.addEvent(EventType.STORE_FAILING, null, null, storeName, null)
            }
        }
    }

    private fun provisionalName(url: String): String {
        val slug = runCatching { URI(url.trim()).path }.getOrNull().orEmpty()
            .trimEnd('/').substringAfterLast('/').substringBeforeLast('.')
        val words = slug.replace('-', ' ').replace('_', ' ').trim()
        val name = words.replaceFirstChar { it.uppercase() }
        return name.ifBlank { storeNameFor(url).ifBlank { "Produto" } }
    }

    private companion object {
        val REFRESH_EVERY: Duration = Duration.ofHours(6)
        val REDISCOVER_EVERY: Duration = Duration.ofDays(7)
        const val MAX_SEARCH = 10
        const val SEARCH_LIMIT_MS = 45_000L
    }
}
