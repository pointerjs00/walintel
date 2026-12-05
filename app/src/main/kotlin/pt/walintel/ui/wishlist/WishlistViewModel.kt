package pt.walintel.ui.wishlist

import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.walintel.core.wishlist.NewListRequest
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.core.wishlist.UpdateListRequest
import pt.walintel.core.wishlist.needsPhone
import pt.walintel.data.db.toDto
import pt.walintel.ui.theme.WalPalette
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.WishlistRepository
import java.time.Clock
import javax.inject.Inject

internal const val DEFAULT_LIST_NAME = "Wishlist"
internal const val DEFAULT_LIST_ICON = "favorite"

/**
 * The lists and their products from the phone's copy ([WishlistRepository.state]), for the
 * Wishlist tab and a list's grid. Writes go to the server; one that fails leaves a [notice] to
 * show once (the server's own pt-PT text for an answer, or the connection's state).
 */
@HiltViewModel
class WishlistViewModel @Inject constructor(
    private val repository: WishlistRepository,
    private val clock: Clock,
) : ViewModel() {
    private val notice = MutableStateFlow<WishlistProblem?>(null)
    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<WishlistUiState> = combine(
        repository.state,
        notice,
        refreshing,
        repository.observePhoneDue(clock::millis),
    ) { state, notice, refreshing, due ->
        buildWishlistUi(state, clock.millis())
            .copy(notice = notice, refreshing = refreshing, phoneDueIds = due.map { it.offerId })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WishlistUiState())

    val actions = WishlistActions(
        refresh = ::refresh,
        pullRefresh = ::pullRefresh,
        search = ::search,
        addProduct = ::addProduct,
        createList = ::createList,
        updateList = ::updateList,
        deleteList = ::deleteList,
        noticeShown = { notice.value = null },
        sharedLink = ::sharedLink,
    )

    /** Pulls the server's lists; a failure shows as the state's problem, the copy stays. */
    fun refresh() {
        viewModelScope.launch { repository.sync() }
    }

    /** Pull-to-refresh: like [refresh], with [WishlistUiState.refreshing] on while it runs. */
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

    /**
     * Re-syncs while the screen is started and a product it shows (of [listId], or of any list) is
     * still being looked for in other stores, or just after an add or a refresh. Until cancelled.
     */
    suspend fun keepFresh(listId: Long? = null) {
        repository.keepFresh {
            state.value.lists.any { (listId == null || it.id == listId) && it.discovering }
        }
    }

    /**
     * Where a shared link of an offer already stored goes: «Atualizar preços» only if the offer needs
     * the phone ([needsPhone]); otherwise its product. Null for a link that is not in the wishlist.
     */
    suspend fun sharedLink(url: String): SharedLink? {
        val offer = repository.offerForUrl(url) ?: return null
        return if (needsPhone(offer.toDto())) SharedLink.PhoneRead(offer.id) else SharedLink.Product(offer.productId)
    }

    suspend fun search(query: String): Result<List<SearchResultDto>> = repository.search(query)

    /** The server answers at once; it looks for the other stores on its own afterwards. */
    suspend fun addProduct(listId: Long?, url: String): Result<Unit> {
        // First use: no list to put it in, so the first one is made here and the link is kept. A
        // retry after a failed add reuses the list an earlier attempt made instead of making another.
        val target = listId
            ?: repository.state.first().lists.firstOrNull { it.name == DEFAULT_LIST_NAME }?.id
            ?: repository.createList(NewListRequest(DEFAULT_LIST_NAME, DEFAULT_LIST_ICON, WalPalette.CategoryColors[0].toArgb()))
                .getOrElse { return Result.failure(it) }.id
        return repository.addProduct(target, url).map { }
    }

    fun createList(name: String, icon: String, color: Int) {
        viewModelScope.launch { report(repository.createList(NewListRequest(name.trim(), icon, color))) }
    }

    fun updateList(id: Long, name: String, icon: String, color: Int) {
        viewModelScope.launch {
            report(repository.updateList(id, UpdateListRequest(name = name.trim(), icon = icon, color = color)))
        }
    }

    fun deleteList(id: Long, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val result = repository.deleteList(id)
            report(result)
            if (result.isSuccess) onDeleted()
        }
    }

    private fun report(result: Result<*>) {
        result.exceptionOrNull()?.let { notice.value = (it as? ApiError)?.toProblem() }
    }
}
