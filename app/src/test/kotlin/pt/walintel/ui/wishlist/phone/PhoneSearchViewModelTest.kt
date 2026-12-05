package pt.walintel.ui.wishlist.phone

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.data.own
import pt.walintel.ui.wishlist.WishlistProblem
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneSearchTarget
import pt.walintel.wishlist.phone.PhonePageReader
import pt.walintel.wishlist.phone.SearchPhase
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** «Procurar noutras lojas»: the session lives in the view model, made once after the server check. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PhoneSearchViewModelTest {
    private val store = ViewModelStore()
    private val url = "https://www.worten.pt/p/teclado-exemplo-k1"
    private val good = """<script type="application/ld+json">{"@type":"Product","name":"Teclado Exemplo K1","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>"""

    private class Backend {
        val asked = mutableListOf<Long>()
        val sent = mutableListOf<Pair<Long, PhoneReadRequest>>()
        var check: Result<Unit> = Result.success(Unit)
        var checks = 0
        var target: PhoneSearchTarget? =
            PhoneSearchTarget(7, "Teclado Exemplo K1", "Teclado Exemplo K1", listOf("Worten", "FNAC"))
        val shared = mutableListOf<Pair<Long, String>>()
        var shareAnswer: Result<OfferDto>? = null
    }

    private fun dto() = OfferDto(
        1, 7, "https://www.worten.pt/p/teclado-exemplo-k1", "Worten", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.MANUAL, ReadMode.PHONE, 0, 0, null,
    )

    private fun viewModel(b: Backend) = store.own(
        PhoneSearchViewModel(
            productId = 7,
            target = { id -> b.asked += id; b.target },
            send = { id, request -> b.sent += id to request; Result.success(dto()) },
            addOffer = { id, link -> b.shared += id to link; b.shareAnswer ?: Result.success(dto()) },
            // The page is parsed right away here (in the app it goes to Dispatchers.Default).
            read = { html, url -> PhonePageReader.read(html, url) },
            checkServer = { b.checks++; b.check },
        ),
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @After
    fun tearDown() = store.clear()

    @Test
    fun theServerIsCheckedOnceAndThenTheProductsStoresAreAskedFor() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        assertEquals(1, b.checks)
        assertEquals(ServerCheck.Passed, vm.check.value)
        assertEquals(listOf(7L), b.asked)
        val state = vm.state.value!!
        assertEquals("Worten", state.store)
        assertEquals(0, state.index)
        assertEquals(2, state.total)
        assertEquals("https://www.worten.pt/search?query=Teclado+Exemplo+K1", state.searchUrl)
    }

    @Test
    fun anOldServerStartsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.Incompatible("0.7.0", 2)) }
        val vm = viewModel(b)
        idle()
        assertEquals(ServerCheck.Refused(WishlistProblem(WishlistProblem.Kind.UPDATE_SERVER)), vm.check.value)
        assertEquals(emptyList(), b.asked)
        assertNull(vm.state.value)
    }

    @Test
    fun withoutAConnectionTheCheckCanBeTriedAgain() {
        val b = Backend().apply { check = Result.failure(ApiError.Unreachable()) }
        val vm = viewModel(b)
        idle()
        assertEquals(ServerCheck.Unreachable, vm.check.value)
        b.check = Result.success(Unit)
        vm.retryCheck()
        idle()
        assertEquals(2, b.checks)
        assertEquals(ServerCheck.Passed, vm.check.value)
        assertEquals("Worten", vm.state.value!!.store)
    }

    @Test
    fun aPageWithAPriceIsOfferedAndAddingItSendsItForTheProduct() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.onSnapshot(0, good, url)
        idle()
        val candidate = assertNotNull(vm.state.value!!.candidate)
        assertEquals(3499L, candidate.priceCents)
        vm.add()
        idle()
        assertEquals(listOf(7L), b.sent.map { it.first })
        assertEquals(url, b.sent.single().second.finalUrl)
        assertEquals("FNAC", vm.state.value!!.store)
        assertEquals(1, vm.state.value!!.added)
    }

    @Test
    fun notThisAndNextAreTheSessions() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.onSnapshot(0, good, url)
        idle()
        vm.notThis()
        assertNull(vm.state.value!!.candidate)
        vm.next()
        assertEquals("FNAC", vm.state.value!!.store)
        vm.next()
        assertEquals(SearchPhase.DONE, vm.state.value!!.phase)
        assertEquals(emptyList(), b.sent)
    }

    /** A session that arrives while the screen is in the background starts paused: nothing is read. */
    @Test
    fun inTheBackgroundNothingIsRead() {
        val b = Backend().apply { check = Result.failure(ApiError.Unreachable()) }
        val vm = viewModel(b)
        idle()
        vm.onPause()
        b.check = Result.success(Unit)
        vm.retryCheck()
        idle()
        vm.onSnapshot(0, good, url)
        idle()
        assertNull(vm.state.value!!.candidate)
        vm.onResume()
        vm.onSnapshot(0, good, url)
        idle()
        assertNotNull(vm.state.value!!.candidate)
    }

    @Test
    fun aProductThatIsGoneHasNoStoresToSearch() {
        val b = Backend().apply { target = null }
        val vm = viewModel(b)
        idle()
        assertEquals(SearchPhase.DONE, vm.state.value!!.phase)
        assertEquals(0, vm.state.value!!.total)
    }

    /** Review Focus 4: a recreated screen (rotation) finds the same store; nothing is asked again. */
    @Test
    fun theSameInstanceKeepsItsPlace() = runBlocking {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.next()
        val again = vm.state.first { it != null }!!
        assertEquals("FNAC", again.store)
        assertEquals(1, b.asked.size)
        assertEquals(1, b.checks)
    }

    /** «Partilhar → WalIntel» while the search is open: the link goes to this product. */
    @Test
    fun aSharedLinkOfTheCurrentStoreIsAddedToTheProductAndTheNextStoreOpens() = runBlocking {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.addShared(url)
        idle()
        assertEquals(listOf(7L to url), b.shared)
        assertEquals("FNAC", vm.state.value!!.store)
        assertEquals(1, vm.state.value!!.added)
        assertEquals(ShareNotice.Added("Worten"), vm.notices.first())
        assertEquals(emptyList(), b.sent)
    }

    @Test
    fun aSharedLinkOfAnotherStoreIsAddedButTheStoreStays() = runBlocking {
        val b = Backend().apply { shareAnswer = Result.success(dto().copy(url = "https://www.fnac.pt/a1/teclado", store = "FNAC")) }
        val vm = viewModel(b)
        idle()
        vm.addShared("https://www.fnac.pt/a1/teclado")
        idle()
        assertEquals(listOf(7L to "https://www.fnac.pt/a1/teclado"), b.shared)
        assertEquals("Worten", vm.state.value!!.store)
        assertEquals(0, vm.state.value!!.added)
        assertEquals(ShareNotice.Added("FNAC"), vm.notices.first())
    }

    /** The store app's short link: the server follows it and names the store; that name decides. */
    @Test
    fun aSharedShortLinkTheServerNamesAsTheCurrentStoreCountsAndMovesOn() = runBlocking {
        val short = "https://curto-exemplo.pt/aB3xY"
        val b = Backend().apply { shareAnswer = Result.success(dto()) }
        val vm = viewModel(b)
        idle()
        vm.addShared(short)
        idle()
        assertEquals(listOf(7L to short), b.shared)
        assertEquals("FNAC", vm.state.value!!.store)
        assertEquals(1, vm.state.value!!.added)
        assertEquals(ShareNotice.Added("Worten"), vm.notices.first())
    }

    @Test
    fun aRefusedSharedLinkSaysWhyAndTheStoreStays() = runBlocking {
        val refusal = ApiError.Http(409, "Esta oferta já existe")
        val b = Backend().apply { shareAnswer = Result.failure(refusal) }
        val vm = viewModel(b)
        idle()
        vm.addShared(url)
        idle()
        assertEquals("Worten", vm.state.value!!.store)
        assertEquals(0, vm.state.value!!.added)
        assertEquals(ShareNotice.Failed(refusal), vm.notices.first())
    }
}
