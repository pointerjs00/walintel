package pt.walintel.wishlist.phone

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.PhoneReadRequest
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneSearchTarget
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PhoneSearchSessionTest {
    private val url1 = "https://www.worten.pt/p/teclado-k1"
    private val url2 = "https://www.worten.pt/p/teclado-k2"
    private val fnacUrl = "https://www.fnac.pt/a1/teclado-exemplo-k1"
    private fun page(name: String, price: String) =
        """<script type="application/ld+json">{"@type":"Product","name":"$name","offers":{"price":"$price","priceCurrency":"EUR"}}</script>"""
    private val k1 = page("Teclado Exemplo K1", "34.99")
    private val k2 = page("Teclado Exemplo K2", "44.99")
    private val noPrice = "<html><body>Loja Exemplo</body></html>"
    private val challenge = "<html><title>Just a moment...</title></html>"

    private fun target(vararg stores: String) = PhoneSearchTarget(7, "Teclado Exemplo K1", "Teclado Exemplo K1", stores.toList())
    private fun dto() = OfferDto(
        1, 7, url1, "Worten", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.PHONE, 0, 0, null,
    )
    private fun http(code: Int, msg: String = "erro") = Result.failure<OfferDto>(ApiError.Http(code, msg))

    private class Fake(val results: MutableList<Result<OfferDto>>) {
        val sent = mutableListOf<PhoneReadRequest>()
    }

    private fun session(vararg stores: String, results: List<Result<OfferDto>> = listOf(Result.success(dto()))): Pair<PhoneSearchSession, Fake> {
        val fake = Fake(results.toMutableList())
        val s = PhoneSearchSession(target(*stores), read = { h, u -> PhonePageReader.read(h, u) }) { req ->
            fake.sent += req
            if (fake.results.size > 1) fake.results.removeAt(0) else fake.results.first()
        }
        return s to fake
    }

    @Test
    fun emptyListIsDoneAtOnce() {
        val (s, _) = session()
        assertEquals(SearchPhase.DONE, s.state.value.phase)
        assertEquals(0, s.state.value.total)
        assertNull(s.state.value.store)
        assertNull(s.state.value.searchUrl)
    }

    @Test
    fun startsOnTheFirstStoreWithItsSearchUrl() {
        val (s, _) = session("Worten", "FNAC")
        val st = s.state.value
        assertEquals(SearchPhase.BROWSING, st.phase)
        assertEquals("Worten", st.store)
        assertEquals(2, st.total)
        assertEquals("https://www.worten.pt/search?query=Teclado+Exemplo+K1", st.searchUrl)
    }

    @Test
    fun readGivesACandidate() = runTest {
        val (s, _) = session("Worten")
        s.onSnapshot(0, k1, url1)
        val c = assertNotNull(s.state.value.candidate)
        assertEquals(3499L, c.priceCents)
        assertEquals("Teclado Exemplo K1", c.name)
        assertEquals(url1, c.url)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
    }

    @Test
    fun noPriceHasNoCandidateAndClearsThePreviousOne() = runTest {
        val (s, _) = session("Worten")
        s.onSnapshot(0, k1, url1)
        s.onSnapshot(0, noPrice, "https://www.worten.pt/lista")
        assertNull(s.state.value.candidate)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
    }

    @Test
    fun challengeThenReadGoesBackToBrowsing() = runTest {
        val (s, _) = session("Worten")
        s.onSnapshot(0, challenge, url1)
        assertEquals(SearchPhase.CHALLENGE, s.state.value.phase)
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k1, url1)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertNotNull(s.state.value.candidate)
    }

    @Test
    fun snapshotOfAnotherStoreIsIgnored() = runTest {
        val (s, _) = session("Worten", "FNAC")
        s.onSnapshot(1, k1, url1)
        assertNull(s.state.value.candidate)
        s.onSnapshot(-1, k1, url1)
        assertNull(s.state.value.candidate)
    }

    @Test
    fun notThisHidesThatUrlOnlyForTheRestOfTheStore() = runTest {
        val (s, _) = session("Worten", "FNAC")
        s.onSnapshot(0, k1, url1)
        s.notThis()
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        // another page of the same store is offered, and a refused one is not offered later either
        s.onSnapshot(0, k2, url2)
        assertEquals(url2, s.state.value.candidate?.url)
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k2, url2)
        assertEquals(url2, s.state.value.candidate?.url)
        // the next store offers its own pages: nothing refused there
        s.next()
        s.onSnapshot(1, k1, fnacUrl)
        assertEquals(fnacUrl, s.state.value.candidate?.url)
    }

    /** A page of another store's site (a link followed out of the store) is not offered. */
    @Test
    fun aPageOfAnotherStoreIsNotOffered() = runTest {
        val (s, _) = session("Worten", "FNAC")
        s.onSnapshot(0, k1, fnacUrl)
        assertNull(s.state.value.candidate)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        s.onSnapshot(0, k1, url1)
        assertNotNull(s.state.value.candidate)
        // and it takes the card away, as a page with no price does
        s.onSnapshot(0, k1, "https://loja.exemplo/teclado-k1")
        assertNull(s.state.value.candidate)
        s.next()
        s.onSnapshot(1, k1, url1)
        assertNull(s.state.value.candidate)
    }

    /** No answer from the server: the card stays to be seen, and «Não é este» drops it and its request. */
    @Test
    fun notThisWithoutTheServerDropsTheRequestAndTheUrl() = runTest {
        val (s, fake) = session("Worten", "FNAC", results = listOf(Result.failure(ApiError.Unreachable()), Result.success(dto())))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(SearchPhase.UNREACHABLE, s.state.value.phase)
        assertEquals(url1, s.state.value.candidate?.url)
        s.notThis()
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertNull(s.state.value.candidate)
        // nothing is left to send again
        s.retry()
        assertEquals(1, fake.sent.size)
        assertEquals(0, s.state.value.index)
        // the page does not come back
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k2, url2)
        assertNotNull(s.state.value.candidate)
    }

    /** Review focus 1: a results page with product data; «Não é este» hides it until the URL changes. */
    @Test
    fun aResultsPageCardStaysHiddenUntilTheUrlChanges() = runTest {
        val (s, _) = session("Worten")
        val list = "https://www.worten.pt/search?query=k1"
        s.onSnapshot(0, k1, list)
        assertNotNull(s.state.value.candidate)
        s.notThis()
        s.onSnapshot(0, k1, list)
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k1, url1)
        assertNotNull(s.state.value.candidate)
    }

    @Test
    fun successCountsAndMovesToTheNextStore() = runTest {
        val (s, fake) = session("Worten", "FNAC")
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(1, fake.sent.size)
        assertEquals(3499L, fake.sent[0].priceCents)
        assertEquals(1, s.state.value.added)
        assertEquals(1, s.state.value.index)
        assertEquals("FNAC", s.state.value.store)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertNull(s.state.value.candidate)
    }

    /** Review focus 2: the offer already existed; the server answers 200 and it counts as added. */
    @Test
    fun anExistingOfferAnsweredWith200CountsAsAdded() = runTest {
        val (s, _) = session("Worten")
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(1, s.state.value.added)
        assertEquals(SearchPhase.DONE, s.state.value.phase)
    }

    @Test
    fun http422DiscardsTheCandidateAndRemembersTheUrl() = runTest {
        val (s, _) = session("Worten", results = listOf(http(422, "Esta página é de outro produto")))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertNull(s.state.value.candidate)
        assertEquals("Esta página é de outro produto", s.state.value.message)
        assertEquals(0, s.state.value.added)
        assertEquals(0, s.state.value.index)
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
    }

    @Test
    fun otherHttpErrorsGoBackToBrowsingWithTheMessage() = runTest {
        for (code in listOf(409, 400)) {
            val (s, _) = session("Worten", results = listOf(http(code, "texto $code")))
            s.onSnapshot(0, k1, url1)
            s.add()
            assertEquals(SearchPhase.BROWSING, s.state.value.phase, "$code")
            assertEquals("texto $code", s.state.value.message)
            assertEquals(0, s.state.value.index)
            assertEquals(0, s.state.value.added)
        }
    }

    @Test
    fun unreachableAndSlowKeepTheRequestAndRetryResendsIt() = runTest {
        for (e in listOf(ApiError.Unreachable(), ApiError.Slow())) {
            val (s, fake) = session("Worten", "FNAC", results = listOf(Result.failure(e), Result.success(dto())))
            s.onSnapshot(0, k1, url1)
            s.add()
            assertEquals(SearchPhase.UNREACHABLE, s.state.value.phase)
            s.retry()
            assertEquals(2, fake.sent.size)
            assertEquals(fake.sent[0], fake.sent[1])
            assertEquals(1, s.state.value.added)
            assertEquals(1, s.state.value.index)
            assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        }
    }

    @Test
    fun nextMovesOnClearingCandidateAndMessage() = runTest {
        val (s, _) = session("Worten", "FNAC", results = listOf(http(409, "texto")))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals("texto", s.state.value.message)
        s.next()
        assertEquals(1, s.state.value.index)
        assertNull(s.state.value.message)
        assertNull(s.state.value.candidate)
        assertEquals("FNAC", s.state.value.store)
        assertEquals(0, s.state.value.added)
    }

    @Test
    fun nextAfterTheLastStoreIsDone() = runTest {
        val (s, _) = session("Worten")
        s.next()
        assertEquals(SearchPhase.DONE, s.state.value.phase)
        assertNull(s.state.value.store)
        assertNull(s.state.value.searchUrl)
    }

    /** Review focus 3: a snapshot of the previous store arrives after next(). */
    @Test
    fun aSnapshotOfThePreviousStoreAfterNextIsIgnored() = runTest {
        val (s, _) = session("Worten", "FNAC")
        s.next()
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        assertEquals(1, s.state.value.index)
    }

    @Test
    fun aReadThatEndsAfterNextIsDropped() = runTest {
        val gate = CompletableDeferred<Unit>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> gate.await(); PhonePageReader.read(h, u) }) { Result.success(dto()) }
        val reading = launch { s.onSnapshot(0, k1, url1) }
        runCurrent()
        s.next()
        gate.complete(Unit)
        reading.join()
        assertNull(s.state.value.candidate)
        assertEquals(1, s.state.value.index)
    }

    /** Review focus 3: the user taps another product while the request is going. */
    @Test
    fun theUserTapsAnotherProductWhileSending() = runTest {
        val answer = CompletableDeferred<Result<OfferDto>>()
        val sent = mutableListOf<PhoneReadRequest>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> PhonePageReader.read(h, u) }) { req -> sent += req; answer.await() }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        assertEquals(SearchPhase.SENDING, s.state.value.phase)
        s.onSnapshot(0, k2, url2) // other page loaded meanwhile: ignored, the card being sent stays
        assertEquals(url1, s.state.value.candidate?.url)
        answer.complete(http(422, "outro produto"))
        sending.join()
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertEquals(0, s.state.value.index)
        assertNull(s.state.value.candidate)
        // the old page's card does not come back; the new page's does
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k2, url2)
        assertEquals(url2, s.state.value.candidate?.url)
        assertEquals(1, sent.size)
    }

    @Test
    fun theResultAppliesToTheStoreItCameFromEvenIfNextWasCalled() = runTest {
        val answer = CompletableDeferred<Result<OfferDto>>()
        val s = PhoneSearchSession(target("Worten", "FNAC", "Darty"), read = { h, u -> PhonePageReader.read(h, u) }) { answer.await() }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        s.next() // ignored while sending
        assertEquals(0, s.state.value.index)
        answer.complete(Result.success(dto()))
        sending.join()
        assertEquals(1, s.state.value.added)
        assertEquals(1, s.state.value.index)
    }

    @Test
    fun addTwiceSendsOnce() = runTest {
        val answer = CompletableDeferred<Result<OfferDto>>()
        val sent = mutableListOf<PhoneReadRequest>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> PhonePageReader.read(h, u) }) { req -> sent += req; answer.await() }
        s.onSnapshot(0, k1, url1)
        val first = launch { s.add() }
        runCurrent()
        val second = launch { s.add() }
        runCurrent()
        answer.complete(Result.success(dto()))
        first.join()
        second.join()
        assertEquals(1, sent.size)
        assertEquals(1, s.state.value.added)
    }

    @Test
    fun aReadThatEndsWhileSendingIsDropped() = runTest {
        val gate = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Result<OfferDto>>()
        var first = true
        val s = PhoneSearchSession(
            target("Worten", "FNAC"),
            read = { h, u ->
                if (first) {
                    first = false
                    gate.await()
                }
                PhonePageReader.read(h, u)
            },
        ) { answer.await() }
        val late = launch { s.onSnapshot(0, k2, url2) }
        runCurrent()
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        assertEquals(SearchPhase.SENDING, s.state.value.phase)
        gate.complete(Unit)
        runCurrent()
        assertEquals(SearchPhase.SENDING, s.state.value.phase)
        answer.complete(http(409, "texto"))
        sending.join()
        late.join()
        assertNull(s.state.value.candidate)
    }

    @Test
    fun aServerErrorKeepsTheCardAndAllowsAResend() = runTest {
        val (s, fake) = session("Worten", results = listOf(http(500, "erro interno"), Result.success(dto())))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertEquals("erro interno", s.state.value.message)
        assertEquals(url1, s.state.value.candidate?.url)
        s.add()
        assertEquals(2, fake.sent.size)
        assertEquals(1, s.state.value.added)
        // the page is not hidden either
        val (s2, _) = session("Worten", results = listOf(http(503, "x")))
        s2.onSnapshot(0, k1, url1)
        s2.add()
        s2.onSnapshot(0, k1, url1)
        assertNotNull(s2.state.value.candidate)
    }

    @Test
    fun a409StillHidesTheCard() = runTest {
        val (s, _) = session("Worten", results = listOf(http(409, "já disseste")))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertNull(s.state.value.candidate)
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
    }

    @Test
    fun notThisDoesNothingWhileSending() = runTest {
        val answer = CompletableDeferred<Result<OfferDto>>()
        val s = PhoneSearchSession(target("Worten"), read = { h, u -> PhonePageReader.read(h, u) }) { answer.await() }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        s.notThis()
        assertEquals(url1, s.state.value.candidate?.url)
        answer.complete(http(500, "erro"))
        sending.join()
        s.onSnapshot(0, k1, url1)
        assertNotNull(s.state.value.candidate)
    }

    @Test
    fun wrongCodeAndNoServerKeepTheCardWithTheErrorText() = runTest {
        for (e in listOf(ApiError.Unauthorized(), ApiError.NotConfigured())) {
            val (s, _) = session("Worten", results = listOf(Result.failure(e)))
            s.onSnapshot(0, k1, url1)
            s.add()
            assertEquals(SearchPhase.BROWSING, s.state.value.phase)
            assertEquals(e.message, s.state.value.message)
            assertNotNull(s.state.value.candidate)
        }
    }

    /** The error itself is kept with its text, so the screen can say it in the app's words. */
    @Test
    fun theErrorIsKeptUntilTheNextCardOrStore() = runTest {
        val e = ApiError.Unauthorized()
        val (s, _) = session("Worten", "FNAC", results = listOf(Result.failure(e)))
        s.onSnapshot(0, k1, url1)
        s.add()
        assertEquals(e, s.state.value.error)
        s.onSnapshot(0, k2, url2)
        assertNull(s.state.value.error)
        assertNull(s.state.value.message)
        val refused = ApiError.Http(422, "Esta página é de outro produto")
        val (s2, _) = session("Worten", "FNAC", results = listOf(Result.failure(refused)))
        s2.onSnapshot(0, k1, url1)
        s2.add()
        assertEquals(refused, s2.state.value.error)
        s2.next()
        assertNull(s2.state.value.error)
    }

    @Test
    fun aReadThatEndsAfterANewerReadStartedIsDropped() = runTest {
        val gate = CompletableDeferred<Unit>()
        var first = true
        val s = PhoneSearchSession(
            target("Worten"),
            read = { h, u ->
                if (first) {
                    first = false
                    gate.await()
                }
                PhonePageReader.read(h, u)
            },
        ) { Result.success(dto()) }
        val old = launch { s.onSnapshot(0, k1, url1) }
        runCurrent()
        s.onSnapshot(0, k2, url2)
        gate.complete(Unit)
        old.join()
        assertEquals(url2, s.state.value.candidate?.url)
    }

    @Test
    fun nothingIsReadInTheBackground() = runTest {
        val (s, _) = session("Worten")
        s.onPause()
        s.onSnapshot(0, k1, url1)
        assertNull(s.state.value.candidate)
        s.onResume()
        s.onSnapshot(0, k1, url1)
        assertNotNull(s.state.value.candidate)
        assertEquals(0, s.state.value.index)
    }

    @Test
    fun aReadThatEndsInTheBackgroundIsDropped() = runTest {
        val gate = CompletableDeferred<Unit>()
        val s = PhoneSearchSession(target("Worten"), read = { h, u -> gate.await(); PhonePageReader.read(h, u) }) { Result.success(dto()) }
        val reading = launch { s.onSnapshot(0, k1, url1) }
        runCurrent()
        s.onPause()
        gate.complete(Unit)
        reading.join()
        assertNull(s.state.value.candidate)
    }

    /** A link of the current store shared to the app and added: counted, and the next store opens. */
    @Test
    fun aSharedLinkOfTheCurrentStoreCountsAndMovesOn() {
        val (s, _) = session("Worten", "FNAC")
        s.addedByShare("Worten")
        assertEquals("FNAC", s.state.value.store)
        assertEquals(1, s.state.value.added)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
    }

    @Test
    fun aSharedLinkOfAnotherStoreLeavesTheCurrentOne() {
        val (s, _) = session("Worten", "FNAC")
        s.addedByShare("FNAC")
        assertEquals("Worten", s.state.value.store)
        assertEquals(0, s.state.value.added)
    }

    @Test
    fun aSharedLinkOnTheLastStoreEndsTheSearchAndNothingMovesAfterIt() {
        val (s, _) = session("Worten")
        s.addedByShare("Worten")
        assertEquals(SearchPhase.DONE, s.state.value.phase)
        assertEquals(1, s.state.value.added)
        s.addedByShare("Worten")
        assertEquals(1, s.state.value.added)
    }

    /**
     * A share of the current store while the card's own request goes: counted at once, and the
     * request's answer only moves on (not counted twice), whether it is an offer or a refusal.
     */
    @Test
    fun aSharedLinkWhileSendingCountsOnceWhenTheCardIsAdded() = runTest {
        val gate = CompletableDeferred<Unit>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> PhonePageReader.read(h, u) }) {
            gate.await()
            Result.success(dto())
        }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        s.addedByShare("Worten")
        assertEquals("Worten", s.state.value.store)
        assertEquals(SearchPhase.SENDING, s.state.value.phase)
        assertEquals(1, s.state.value.added)
        s.addedByShare("Worten")
        assertEquals(1, s.state.value.added)
        gate.complete(Unit)
        sending.join()
        assertEquals("FNAC", s.state.value.store)
        assertEquals(1, s.state.value.added)
    }

    @Test
    fun aSharedLinkWhileSendingMovesOnEvenIfTheCardIsRefused() = runTest {
        val gate = CompletableDeferred<Unit>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> PhonePageReader.read(h, u) }) {
            gate.await()
            http(409, "Esta oferta já existe")
        }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        s.addedByShare("Worten")
        gate.complete(Unit)
        sending.join()
        assertEquals("FNAC", s.state.value.store)
        assertEquals(SearchPhase.BROWSING, s.state.value.phase)
        assertEquals(1, s.state.value.added)
        assertNull(s.state.value.message)
    }

    @Test
    fun aSharedLinkOfAnotherStoreWhileSendingChangesNothing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val s = PhoneSearchSession(target("Worten", "FNAC"), read = { h, u -> PhonePageReader.read(h, u) }) {
            gate.await()
            Result.success(dto())
        }
        s.onSnapshot(0, k1, url1)
        val sending = launch { s.add() }
        runCurrent()
        s.addedByShare("FNAC")
        assertEquals(0, s.state.value.added)
        gate.complete(Unit)
        sending.join()
        assertEquals("FNAC", s.state.value.store)
        assertEquals(1, s.state.value.added)
    }
}
