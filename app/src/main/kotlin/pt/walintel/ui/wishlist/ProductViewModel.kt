package pt.walintel.ui.wishlist

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import pt.walintel.analysis.AnalysisRepository
import pt.walintel.analysis.SavingContext
import pt.walintel.core.wishlist.DiscoveryState
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.core.wishlist.UpdateProductRequest
import pt.walintel.core.wishlist.effectiveCents
import pt.walintel.core.wishlist.needsPhone
import pt.walintel.core.wishlist.lowestOffer
import pt.walintel.core.wishlist.visitsEquivalent
import pt.walintel.core.wishlist.weeksToSave
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WishOfferEntity
import pt.walintel.data.db.toDto
import pt.walintel.data.db.WishProductEntity
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PurchaseLinker
import pt.walintel.wishlist.WishlistRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** An error with no good read for this long, and no good price either, makes an offer «Não consegui ler». */
private val STALE_MS = Duration.ofHours(24).toMillis()

/** The price history from the server, or why there is none. */
sealed interface HistoryUi {
    data object Loading : HistoryUi

    /** The server could not be reached (or answered with an error): the history needs it. */
    data object Unavailable : HistoryUi

    /** The cheapest known price per day (oldest first) and the lowest of the last 90 days. */
    data class Loaded(val points: List<Pair<LocalDate, Long>>, val min90Cents: Long?) : HistoryUi
}

/** «Ao teu ritmo de poupança, juntas isto em [weeks] semanas», and, when known, how many average outings it is worth. */
@Immutable
data class SavingTipUi(val weeks: Int, val visits: Double?, val categoryName: String?)

/** The bank debit linked to a product bought: its amount (as a magnitude) and day. */
@Immutable
data class PurchaseUi(val transactionId: Long, val amountCents: Long, val date: LocalDate) {
    val month: YearMonth get() = YearMonth.from(date)
}

/** An offer found but not yet confirmed as the same product. */
@Immutable
data class ProposalRow(val id: Long, val store: String, val priceCents: Long?)

@Immutable
data class ProductUiState(
    val loaded: Boolean = false,
    val name: String? = null,
    val imageUrl: String? = null,
    val status: ProductStatus = ProductStatus.WANT,
    val targetPriceCents: Long? = null,
    val notes: String? = null,
    /** The server is still looking for the product in other stores. */
    val discovering: Boolean = false,
    /** Confirmed offers: the cheapest first, then dearer ones, without price, sold out, failing to read. */
    val offers: List<OfferRow> = emptyList(),
    val proposals: List<ProposalRow> = emptyList(),
    val history: HistoryUi = HistoryUi.Loading,
    val tip: SavingTipUi? = null,
    val purchase: PurchaseUi? = null,
    /** Epoch millis of the moment this was built, for «há 3 h». */
    val now: Long = 0L,
    /** The server cannot be reached: every write is off. */
    val problem: WishlistProblem? = null,
    /** The answer to the last write that failed, to show once. */
    val notice: WishlistProblem? = null,
    /** The search stores the product has no offer in yet, for «Procurar no telemóvel» (hidden when empty). */
    val searchStores: List<String> = emptyList(),
    /** A pull-to-refresh is syncing. */
    val refreshing: Boolean = false,
) {
    /** What the product costs: the cheapest confirmed offer's price and known shipping. */
    val cheapest: OfferRow? get() = offers.firstOrNull { it.cheapest }
}

/** What the product page can do; the real ones go through the repository (see [ProductViewModel]). */
@Immutable
class ProductActions(
    /** «Adicionar outra loja»; the failure is the sheet's to show (it stays open with the link). */
    val addOffer: suspend (url: String) -> Result<Unit> = { Result.success(Unit) },
    val confirm: (offerId: Long) -> Unit = {},
    val reject: (offerId: Long) -> Unit = {},
    val manualPrice: (offerId: Long, cents: Long) -> Unit = { _, _ -> },
    val refresh: () -> Unit = {},
    /** Pull-to-refresh: a sync that shows [ProductUiState.refreshing] while it runs. */
    val pullRefresh: () -> Unit = {},
    /** Null clears the target. */
    val setTarget: (cents: Long?) -> Unit = {},
    val setNotes: (notes: String) -> Unit = {},
    val markBought: () -> Unit = {},
    val giveUp: () -> Unit = {},
    val noticeShown: () -> Unit = {},
)

/** The product page's state from the phone's copy; [now] is epoch millis. */
internal fun productUi(
    product: WishProductEntity?,
    offers: List<WishOfferEntity>,
    now: Long = 0L,
    zone: ZoneId = ZoneId.systemDefault(),
    history: HistoryUi = HistoryUi.Loading,
    purchase: PurchaseUi? = null,
    saving: SavingContext? = null,
    problem: WishlistProblem? = null,
    notice: WishlistProblem? = null,
): ProductUiState {
    val dtos = offers.map { it.toDto() }
    val lowest = lowestOffer(dtos, now)
    fun failing(o: pt.walintel.core.wishlist.OfferDto) =
        o.lastError != null && (o.lastSuccessAt == null || now - o.lastSuccessAt!! > STALE_MS)

    fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val rows = dtos.filter { it.state == OfferState.CONFIRMED }.map {
        OfferRow(
            id = it.id,
            store = it.store,
            url = it.url,
            priceCents = it.priceCents,
            shippingCents = it.shippingCents,
            effectiveCents = effectiveCents(it),
            available = it.available,
            cheapest = it.id == lowest?.id,
            lastSuccessAt = it.lastSuccessAt,
            failing = failing(it),
            failingSince = if (failing(it)) (it.lastSuccessAt ?: it.lastReadAt)?.let(::day) else null,
            needsPhone = needsPhone(it),
        )
    }.sortedWith(compareBy({ it.group }, { it.effectiveCents ?: Long.MAX_VALUE }, { it.id }))
    val price = lowest?.let(::effectiveCents)
    val tip = if (product?.status == ProductStatus.WANT && price != null && saving != null) {
        weeksToSave(price, saving.avgSavedPerMonthCents)?.let { weeks ->
            SavingTipUi(
                weeks = weeks,
                visits = saving.avgVisitCents?.let { visitsEquivalent(price, it) },
                categoryName = saving.topCategoryName,
            )
        }
    } else {
        null
    }
    return ProductUiState(
        loaded = true,
        name = product?.name,
        imageUrl = product?.imageUrl,
        status = product?.status ?: ProductStatus.WANT,
        targetPriceCents = product?.targetPriceCents,
        notes = product?.notes,
        discovering = product?.discovery == DiscoveryState.RUNNING,
        offers = rows,
        proposals = dtos.filter { it.state == OfferState.PROPOSED }.map { ProposalRow(it.id, it.store, it.priceCents) },
        history = history,
        tip = tip,
        // The link is shown only while the product is bought (not after it goes back to wanted or given up).
        purchase = purchase?.takeIf { product?.status == ProductStatus.BOUGHT },
        now = now,
        problem = problem,
        notice = notice,
    )
}

internal fun TransactionEntity.toPurchase() = PurchaseUi(id, kotlin.math.abs(amountCents), bookingDate)

/**
 * One product from the phone's copy, its price history (from the server), the debit linked to it
 * and the saving tip (from the bank data on the phone). Writes go to the server; one that fails
 * leaves a [ProductUiState.notice] to show once.
 */
@HiltViewModel(assistedFactory = ProductViewModel.Factory::class)
class ProductViewModel @AssistedInject constructor(
    @Assisted private val productId: Long,
    private val repository: WishlistRepository,
    private val linker: PurchaseLinker,
    analysis: AnalysisRepository,
    private val clock: Clock,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(productId: Long): ProductViewModel
    }

    private val notice = MutableStateFlow<WishlistProblem?>(null)
    private val refreshing = MutableStateFlow(false)

    private val problem: Flow<WishlistProblem?> =
        repository.state.map { (it.problem as? ApiError)?.toProblem() }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val history: Flow<HistoryUi> = problem.map { it == null }.distinctUntilChanged().transformLatest { online ->
        if (!online) {
            emit(HistoryUi.Unavailable)
            return@transformLatest
        }
        emit(HistoryUi.Loading)
        emit(
            repository.history(productId).fold(
                onSuccess = { dto ->
                    HistoryUi.Loaded(dto.points.map { LocalDate.parse(it.day) to it.lowestCents }, dto.min90Cents)
                },
                onFailure = { HistoryUi.Unavailable },
            ),
        )
    }

    private val saving: Flow<SavingContext?> = analysis.observeSavingContext().map { it.getOrNull() }

    private val extras = combine(history, linker.observe(productId), saving) { history, link, saving ->
        Triple(history, link?.toPurchase(), saving)
    }

    internal val uiState: Flow<ProductUiState> = combine(
        repository.observeProduct(productId),
        repository.observeOffersOf(productId),
        combine(problem, notice, refreshing, ::Triple),
        extras,
        repository.observePhoneSearchStores(productId),
    ) { product, offers, (problem, notice, refreshing), (history, purchase, saving), searchStores ->
        productUi(product, offers, clock.millis(), clock.zone, history, purchase, saving, problem, notice)
            .copy(refreshing = refreshing, searchStores = searchStores)
    }

    val state: StateFlow<ProductUiState> =
        uiState.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductUiState())

    val actions = ProductActions(
        addOffer = { url -> repository.addOffer(productId, url.trim()).map { } },
        confirm = { id -> launchReport { repository.confirm(id) } },
        reject = { id -> launchReport { repository.reject(id) } },
        manualPrice = { id, cents -> launchReport { repository.manualPrice(id, cents) } },
        refresh = { launchReport { repository.refresh(productId) } },
        pullRefresh = ::pullRefresh,
        setTarget = { cents ->
            launchReport {
                repository.update(
                    productId,
                    if (cents == null) UpdateProductRequest(clearTarget = true) else UpdateProductRequest(targetPriceCents = cents),
                )
            }
        },
        setNotes = { text -> launchReport { repository.update(productId, UpdateProductRequest(notes = text.trim())) } },
        markBought = { viewModelScope.launch { markBoughtNow() } },
        giveUp = { launchReport { repository.update(productId, UpdateProductRequest(status = ProductStatus.GAVE_UP)) } },
        noticeShown = { notice.value = null },
    )

    /** Pull-to-refresh: a sync, with [ProductUiState.refreshing] on while it runs. */
    fun pullRefresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                repository.sync()
            } finally {
                refreshing.value = false
            }
        }
    }

    /** Re-syncs while the screen is started and the product is still being looked for, or just after a refresh. */
    suspend fun keepFresh() {
        repository.keepFresh { state.value.discovering }
    }

    /** Bought: the server learns it, then the phone looks for the debit that paid for it. */
    internal suspend fun markBoughtNow() {
        val result = repository.update(productId, UpdateProductRequest(status = ProductStatus.BOUGHT))
        report(result)
        if (result.isSuccess) {
            try {
                linker.run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("WalIntel", "Purchase linking failed", e)
            }
        }
    }

    private fun launchReport(call: suspend () -> Result<*>) {
        viewModelScope.launch { report(call()) }
    }

    private fun report(result: Result<*>) {
        result.exceptionOrNull()?.let { notice.value = (it as? ApiError)?.toProblem() }
    }
}
