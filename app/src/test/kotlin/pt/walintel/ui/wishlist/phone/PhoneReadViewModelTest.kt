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
import pt.walintel.wishlist.PhoneDueOffer
import pt.walintel.wishlist.phone.PhonePageReader
import pt.walintel.wishlist.phone.Phase
import kotlin.test.assertEquals

/** The session lives in the view model: made once from the targets, kept while the screen comes and goes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PhoneReadViewModelTest {
    private val store = ViewModelStore()
    private val good = """<script type="application/ld+json">{"@type":"Product","name":"Teclado Exemplo K1","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>"""

    private class Backend {
        val asked = mutableListOf<List<Long>>()
        val sent = mutableListOf<Pair<Long, PhoneReadRequest>>()
        val manual = mutableListOf<Pair<Long, Long>>()
        var now = 0L
        var check: Result<Unit> = Result.success(Unit)
        var checks = 0
        val targets = listOf(
            PhoneDueOffer(11, 1, "Teclado Exemplo K1", "Loja Exemplo", "https://loja.exemplo/k1"),
            PhoneDueOffer(12, 2, "Rato Exemplo M2", "Outra Loja Exemplo", "https://outra.exemplo/m2"),
        )
    }

    private fun dto(id: Long) = OfferDto(
        id, id, "https://loja.exemplo/k1", "Loja Exemplo", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.PHONE, 0, 0, null,
    )

    private fun viewModel(b: Backend, offerIds: List<Long> = emptyList()) = store.own(
        PhoneReadViewModel(
            offerIds = offerIds,
            targets = { ids -> b.asked += ids; b.targets },
            send = { id, request -> b.sent += id to request; Result.success(dto(id)) },
            saveManual = { id, cents -> b.manual += id to cents; Result.success(dto(id)) },
            now = { b.now },
            // The page is parsed right away here (in the app it goes to Dispatchers.Default).
            read = { html, url -> PhonePageReader.read(html, url) },
            checkServer = { b.checks++; b.check },
        ),
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @After
    fun tearDown() = store.clear()

    @Test
    fun theSessionIsMadeFromTheRoutesOffers() {
        val b = Backend()
        val vm = viewModel(b, listOf(11, 12))
        idle()
        assertEquals(listOf(listOf(11L, 12L)), b.asked)
        val state = vm.state.value!!
        assertEquals(0, state.index)
        assertEquals(2, state.total)
        assertEquals("Loja Exemplo", state.current?.store)
    }

    @Test
    fun aPriceOnThePageIsSentForTheOfferOnThePage() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.onPageStarted(11)
        vm.onSnapshot(11, good, "https://loja.exemplo/k1")
        idle()
        assertEquals(listOf(11L), b.sent.map { it.first })
        assertEquals(1, vm.state.value!!.index)
        assertEquals(1, vm.state.value!!.updated)
    }

    @Test
    fun aSnapshotOfTheOldPageIsIgnored() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.skip()
        vm.onSnapshot(11, good, "https://loja.exemplo/k1")
        idle()
        assertEquals(emptyList(), b.sent)
        assertEquals(1, vm.state.value!!.index)
    }

    @Test
    fun aPriceWrittenByHandIsSavedAndCounts() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.onPageStarted(11)
        b.now = 20_000
        vm.onTick()
        assertEquals(Phase.NO_PRICE, vm.state.value!!.phase)
        vm.manualPrice(1_234)
        idle()
        assertEquals(listOf(11L to 1_234L), b.manual)
        assertEquals(1, vm.state.value!!.index)
        assertEquals(1, vm.state.value!!.updated)
    }

    @Test
    fun aPriceByHandThatFailsLeavesANoticeAndStays() {
        val b = Backend()
        val vm = store.own(
            PhoneReadViewModel(
                offerIds = emptyList(),
                targets = { b.targets },
                send = { id, _ -> Result.success(dto(id)) },
                saveManual = { _, _ -> Result.failure(ApiError.Unreachable()) },
                now = { b.now },
            // The page is parsed right away here (in the app it goes to Dispatchers.Default).
            read = { html, url -> PhonePageReader.read(html, url) },
            ),
        )
        idle()
        vm.onPageStarted(11)
        b.now = 20_000
        vm.onTick()
        vm.manualPrice(1_234)
        idle()
        assertEquals(WishlistProblem(WishlistProblem.Kind.UNREACHABLE), vm.notice.value)
        assertEquals(Phase.NO_PRICE, vm.state.value!!.phase)
        assertEquals(0, vm.state.value!!.index)
        vm.noticeShown()
        assertEquals(null, vm.notice.value)
    }

    /** Away from the screen the session's clock stands still. */
    @Test
    fun pausedTimeDoesNotCount() {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.onPageStarted(11)
        b.now = 5_000
        vm.onPause()
        b.now = 500_000
        vm.onTick()
        vm.onResume()
        b.now = 510_000
        vm.onTick()
        assertEquals(Phase.LOADING, vm.state.value!!.phase)
    }

    /** Review Focus 4:the screen going away and coming back (rotation) finds the same offer. */
    @Test
    fun theSameInstanceKeepsItsPlaceAndDoesNotAskAgain() = runBlocking {
        val b = Backend()
        val vm = viewModel(b)
        idle()
        vm.skip()
        idle()
        // A new collector, as a recreated screen would be.
        val again = vm.state.first { it != null }!!
        assertEquals(1, again.index)
        assertEquals("Outra Loja Exemplo", again.current?.store)
        assertEquals(1, b.asked.size)
    }

    // ---------- F1: the server is checked once, before any page ----------

    @Test
    fun theServerIsCheckedOnceBeforeAnyTarget() {
        val b = Backend()
        val vm = viewModel(b, listOf(11))
        idle()
        assertEquals(1, b.checks)
        assertEquals(ServerCheck.Passed, vm.check.value)
        assertEquals(1, b.asked.size)
    }

    @Test
    fun anOldServerStartsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.Incompatible("0.6.0", 1)) }
        val vm = viewModel(b)
        idle()
        assertEquals(ServerCheck.Refused(WishlistProblem(WishlistProblem.Kind.UPDATE_SERVER)), vm.check.value)
        assertEquals(emptyList(), b.asked)
        assertEquals(null, vm.state.value)
    }

    @Test
    fun noServerSetUpStartsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.NotConfigured()) }
        val vm = viewModel(b)
        idle()
        assertEquals(ServerCheck.NotConfigured, vm.check.value)
        assertEquals(emptyList(), b.asked)
        assertEquals(null, vm.state.value)
    }

    @Test
    fun withoutAConnectionTheCheckCanBeTriedAgain() {
        for (e in listOf(ApiError.Unreachable(), ApiError.Slow())) {
            val b = Backend().apply { check = Result.failure(e) }
            val vm = viewModel(b)
            idle()
            assertEquals(ServerCheck.Unreachable, vm.check.value)
            assertEquals(emptyList(), b.asked)
            b.check = Result.success(Unit)
            vm.retryCheck()
            idle()
            assertEquals(2, b.checks)
            assertEquals(ServerCheck.Passed, vm.check.value)
            assertEquals(1, b.asked.size)
            assertEquals(0, vm.state.value!!.index)
        }
    }
}
