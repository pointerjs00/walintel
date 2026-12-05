package pt.walintel.wishlist

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.walintel.core.wishlist.*
import pt.walintel.data.ServerConfig
import pt.walintel.data.SettingsRepository
import pt.walintel.data.db.WishListEntity
import pt.walintel.data.db.WishOfferEntity
import pt.walintel.data.db.WishProductEntity
import pt.walintel.data.db.WishlistDao
import pt.walintel.data.db.toDto
import pt.walintel.data.db.toEntity
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the screens show: the phone's copy, whether a server is set, when the copy was made and
 * the last problem reaching the server (the copy is kept regardless).
 */
data class WishlistState(
    val configured: Boolean,
    val lists: List<WishListEntity>,
    val products: List<WishProductEntity>,
    val offers: List<WishOfferEntity>,
    val syncedAt: Long?,
    val problem: ApiError?,
)

/** An offer waiting for a read on the phone. */
data class PhoneDueOffer(val offerId: Long, val productId: Long, val productName: String, val store: String, val url: String)

/** A product to look for in the stores it has no offer in yet. */
data class PhoneSearchTarget(val productId: Long, val productName: String, val query: String, val stores: List<String>)

private val PHONE_ORDER = compareBy<PhoneDueOffer>({ it.store.lowercase() }, { it.productName.lowercase() }, { it.offerId })

/**
 * The wishlist the server keeps, mirrored in Room. Reads come from the copy; every write goes to
 * the server and then re-syncs. A network failure never clears the copy.
 */
@Singleton
class WishlistRepository(
    private val api: WishlistApi,
    private val dao: WishlistDao,
    private val settings: SettingsRepository,
    private val clock: Clock,
    /** Told how many offers are due, after a successful sync or phone read (the home-screen widget). */
    private val onPhoneDue: (Int) -> Unit = {},
) {
    @Inject
    constructor(
        api: WishlistApi,
        dao: WishlistDao,
        settings: SettingsRepository,
        clock: Clock,
        @ApplicationContext context: Context,
    ) : this(api, dao, settings, clock, { PhoneReadWidget.update(context, it) })

    private val problem = MutableStateFlow<ApiError?>(null)
    private val syncLock = Mutex()
    private val polling = SyncPolling(clock::millis)

    val state: Flow<WishlistState> = combine(
        settings.wishlistServer,
        dao.observeLists(),
        dao.observeProducts(),
        dao.observeOffers(),
        settings.wishlistSyncedAt,
    ) { server, lists, products, offers, syncedAt ->
        StateParts(server != null, lists, products, offers, syncedAt)
    }.combine(problem) { p, problem ->
        WishlistState(p.configured, p.lists, p.products, p.offers, p.syncedAt, problem.takeIf { p.configured })
    }

    private class StateParts(
        val configured: Boolean,
        val lists: List<WishListEntity>,
        val products: List<WishProductEntity>,
        val offers: List<WishOfferEntity>,
        val syncedAt: Long?,
    )

    fun observeProductsOf(listId: Long): Flow<List<WishProductEntity>> = dao.observeProductsOf(listId)

    fun observeProduct(id: Long): Flow<WishProductEntity?> = dao.observeProduct(id)

    fun observeOffersOf(productId: Long): Flow<List<WishOfferEntity>> = dao.observeOffersOf(productId)

    /** `GET /wishlist` → replaces the copy. On failure the copy stays and [WishlistState.problem] says why. */
    suspend fun sync(): Result<Unit> {
        val config = settings.wishlistServer.first() ?: return Result.success(Unit)
        return syncLock.withLock {
            try {
                val dto = api.wishlist(config)
                dao.replaceAll(dto.lists.map { it.toEntity() }, dto.products.map { it.toEntity() }, dto.offers.map { it.toEntity() })
                settings.setWishlistSyncedAt(clock.millis())
                problem.value = null
                updateWidget()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                problem.value = e
                Result.failure(e)
            }
        }
    }

    /**
     * `/info` of the saved server: whether it is there and speaks this app's API version. Fails with
     * [ApiError.NotConfigured] when none is set up, [ApiError.Incompatible] for another version.
     */
    suspend fun checkServer(): Result<InfoDto> = read { api.info(it) }

    /** `/info` (version) then `/wishlist` (the code). Touches neither the copy nor the settings. */
    suspend fun testConnection(config: ServerConfig): Result<InfoDto> = try {
        val info = api.info(config)
        api.wishlist(config)
        Result.success(info)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiError) {
        Result.failure(e)
    }

    /**
     * Tests [config] and, only if it passes, saves it and syncs. A different address than the one
     * saved starts from an empty copy (its cursor and sync time too), so nothing of the old
     * server's lists lingers.
     */
    suspend fun connect(config: ServerConfig): Result<InfoDto> {
        val result = testConnection(config)
        if (result.isFailure) return result
        val current = settings.wishlistServer.first()
        syncLock.withLock {
            if (current?.url != config.url) clearCopy()
            settings.setWishlistServer(config)
            problem.value = null
        }
        sync()
        return result
    }

    /** Forgets the server: its address and code, the local copy, the event cursor and the sync time. */
    suspend fun disconnect() {
        syncLock.withLock {
            settings.setWishlistServer(null)
            clearCopy()
            problem.value = null
        }
        // The widget has nothing left to count.
        try {
            onPhoneDue(0)
        } catch (e: Exception) {
            Log.e("WalIntel", "Widget update failed", e)
        }
    }

    private suspend fun clearCopy() {
        dao.replaceAll(emptyList(), emptyList(), emptyList())
        settings.setWishlistEventCursor(null)
        settings.setWishlistSyncedAt(null)
    }

    // ---------- writes: server first, then a sync ----------

    suspend fun createList(request: NewListRequest): Result<ListDto> = write { api.createList(it, request) }

    suspend fun updateList(id: Long, request: UpdateListRequest): Result<ListDto> = write { api.updateList(it, id, request) }

    suspend fun deleteList(id: Long): Result<Unit> = write { api.deleteList(it, id) }

    /** 202: the server looks for the other stores afterwards, so the screens re-sync for a while ([keepFresh]). */
    suspend fun addProduct(listId: Long, url: String): Result<ProductDto> =
        write { api.addProduct(it, AddProductRequest(listId, url)) }.also { if (it.isSuccess) polling.kick() }

    suspend fun update(id: Long, request: UpdateProductRequest): Result<ProductDto> =
        write { api.updateProduct(it, id, request) }

    suspend fun delete(id: Long): Result<Unit> = write { api.deleteProduct(it, id) }

    /**
     * The server reads the store's page before answering. A timeout or no answer is this call's
     * failure only ([ApiError.Slow]): the connection is not marked as down.
     */
    suspend fun addOffer(productId: Long, url: String): Result<OfferDto> {
        val result = slowRead { api.addOffer(it, productId, url) }
        if (result.isSuccess) sync()
        return result
    }

    suspend fun confirm(offerId: Long): Result<OfferDto> = write { api.confirm(it, offerId) }

    suspend fun reject(offerId: Long): Result<OfferDto> = write { api.reject(it, offerId) }

    suspend fun manualPrice(offerId: Long, priceCents: Long): Result<OfferDto> =
        write { api.manualPrice(it, offerId, priceCents) }

    /**
     * Sends a read made on the phone. The returned offer goes into the copy at once; a follow-up
     * sync (and a short polling) brings the rest.
     */
    suspend fun phoneRead(offerId: Long, request: PhoneReadRequest): Result<OfferDto> =
        write {
            api.phoneRead(it, offerId, request).also { offer -> dao.upsertOffer(offer.toEntity()) }
        }.also {
            if (it.isSuccess) {
                polling.kick()
                updateWidget()
            }
        }

    /**
     * Sends a page read on the phone as a new offer of [productId] (or the one already there). Like
     * [phoneRead], the returned offer goes into the copy at once.
     */
    suspend fun addPhoneOffer(productId: Long, request: PhoneReadRequest): Result<OfferDto> =
        write {
            api.addPhoneOffer(it, productId, request).also { offer -> dao.upsertOffer(offer.toEntity()) }
        }.also {
            if (it.isSuccess) {
                polling.kick()
                updateWidget()
            }
        }

    /** The widget shows how many offers are due; a failure there never fails the call. */
    private suspend fun updateWidget() {
        try {
            onPhoneDue(phoneTargets(emptyList()).size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WalIntel", "Widget update failed", e)
        }
    }

    /** 202: the server reads the stores afterwards, so the screens re-sync for a while ([keepFresh]). */
    suspend fun refresh(productId: Long): Result<Unit> = write { api.refresh(it, productId) }.also { if (it.isSuccess) polling.kick() }

    // ---------- reads that go straight to the server ----------

    suspend fun history(productId: Long): Result<HistoryDto> = read { api.history(it, productId) }

    /** As [addOffer]: a timeout or no answer is [ApiError.Slow], and not the connection's problem. */
    suspend fun search(q: String): Result<List<SearchResultDto>> = slowRead { api.search(it, q) }

    suspend fun events(since: Long?): Result<List<EventDto>> = read { api.events(it, since) }

    suspend fun storeHealth(): Result<List<StoreHealthDto>> = read { api.storeHealth(it) }

    private suspend fun <T> read(call: suspend (ServerConfig) -> T): Result<T> {
        val config = settings.wishlistServer.first() ?: return Result.failure(ApiError.NotConfigured())
        return try {
            Result.success(call(config))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            note(e)
            Result.failure(e)
        }
    }

    private suspend fun <T> slowRead(call: suspend (ServerConfig) -> T): Result<T> {
        val config = settings.wishlistServer.first() ?: return Result.failure(ApiError.NotConfigured())
        return try {
            Result.success(call(config))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError.Unreachable) {
            Result.failure(ApiError.Slow())
        } catch (e: ApiError) {
            note(e)
            Result.failure(e)
        }
    }

    /**
     * Re-syncs every 5 s while a shown product is still being looked for in other stores
     * ([running]) or for 60 s after an add or a refresh, for at most 3 min at a time. Runs until
     * cancelled (the screen stopped or left).
     */
    suspend fun keepFresh(running: () -> Boolean) = polling.run(running) { sync() }

    // ---------- reads on the phone ----------

    /** Offers waiting for a phone read ([phoneReadDue]), by store and then product name. */
    fun observePhoneDue(now: () -> Long = System::currentTimeMillis): Flow<List<PhoneDueOffer>> =
        combine(dao.observeProducts(), dao.observeOffers()) { products, offers ->
            dueOffers(products, offers, now())
        }

    /** The asked offers that exist and are not rejected; an empty [offerIds] means every one due now. */
    suspend fun phoneTargets(offerIds: List<Long>): List<PhoneDueOffer> {
        val products = dao.observeProducts().first()
        val offers = dao.observeOffers().first()
        if (offerIds.isEmpty()) return dueOffers(products, offers, clock.millis())
        val byId = products.associateBy { it.id }
        return offers
            .filter { it.id in offerIds && it.state != OfferState.REJECTED }
            .mapNotNull { offer -> byId[offer.productId]?.let { offer.toPhoneDue(it) } }
            .sortedWith(PHONE_ORDER)
    }

    /** What to search for [productId] and where; null if the product is not in the copy. */
    suspend fun phoneSearchTarget(productId: Long): PhoneSearchTarget? {
        val product = dao.observeProducts().first().firstOrNull { it.id == productId } ?: return null
        val offers = dao.observeOffersOf(productId).first()
        return PhoneSearchTarget(product.id, product.name, phoneSearchQuery(product.name, product.brand), searchStores(offers))
    }

    /** The stores of [PHONE_SEARCH_STORES] the product still has no live offer in. */
    fun observePhoneSearchStores(productId: Long): Flow<List<String>> =
        dao.observeOffersOf(productId).map { searchStores(it) }

    private fun searchStores(offers: List<WishOfferEntity>) =
        phoneSearchStoresFor(offers.filter { it.state != OfferState.REJECTED }.map { it.store })

    /** The non-rejected offer whose [canonicalOfferUrl] equals that of [url], or null. */
    suspend fun offerForUrl(url: String): WishOfferEntity? {
        val wanted = canonicalOfferUrl(url)
        return dao.observeOffers().first()
            .firstOrNull { it.state != OfferState.REJECTED && canonicalOfferUrl(it.url) == wanted }
    }

    private fun dueOffers(products: List<WishProductEntity>, offers: List<WishOfferEntity>, now: Long): List<PhoneDueOffer> {
        val byId = products.associateBy { it.id }
        return offers
            .mapNotNull { offer ->
                val product = byId[offer.productId] ?: return@mapNotNull null
                if (phoneReadDue(offer.toDto(), product.toDto(), now)) offer.toPhoneDue(product) else null
            }
            .sortedWith(PHONE_ORDER)
    }

    private fun WishOfferEntity.toPhoneDue(product: WishProductEntity) =
        PhoneDueOffer(id, product.id, product.name, store, url)

    /** The write's own result is returned even if the follow-up sync fails (that sets the problem). */
    private suspend fun <T> write(call: suspend (ServerConfig) -> T): Result<T> {
        val result = read(call)
        if (result.isSuccess) sync()
        return result
    }

    /** Only "cannot reach / wrong code / wrong version" are the connection's state; the rest are answers to show. */
    private fun note(e: ApiError) {
        if (e !is ApiError.Http && e !is ApiError.NotConfigured && e !is ApiError.Slow) problem.value = e
    }
}
