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
import pt.walintel.wishlist.PhoneDueOffer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PhoneReadSessionTest {
    private val url = "https://loja.exemplo/teclado-k1"
    private val good = """<script type="application/ld+json">{"@type":"Product","name":"Teclado Exemplo K1","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>"""
    private val noPrice = "<html><body>Loja Exemplo</body></html>"
    private val challenge = "<html><title>Just a moment...</title></html>"

    private fun target(id: Long) = PhoneDueOffer(id, id, "Teclado Exemplo K$id", "Loja Exemplo", url)
    private fun dto(id: Long) = OfferDto(
        id, id, url, "Loja Exemplo", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.PHONE, 0, 0, null,
    )

    private class Fake(val results: MutableList<Result<OfferDto>>) {
        val sent = mutableListOf<Pair<Long, PhoneReadRequest>>()
    }

    private fun session(n: Int, vararg results: Any): Pair<PhoneReadSession, Fake> {
        val fake = Fake(results.map { it as Result<OfferDto> }.toMutableList())
        // The page is parsed right away here (in the app it goes to Dispatchers.Default).
        val s = PhoneReadSession((1..n).map { target(it.toLong()) }, read = { h, u -> PhonePageReader.read(h, u) }) { id, req ->
            fake.sent += id to req
            if (fake.results.size > 1) fake.results.removeAt(0) else fake.results.first()
        }
        return s to fake
    }

    private val ok get() = Result.success(dto(1))
    private fun http(code: Int) = Result.failure<OfferDto>(ApiError.Http(code, "erro"))

    @Test
    fun emptyListIsDoneAtOnce() {
        val (s, _) = session(0, ok)
        assertEquals(Phase.DONE, s.state.value.phase)
        assertEquals(0, s.state.value.total)
    }

    @Test
    fun readThenSuccessAdvances() = runTest {
        val (s, fake) = session(2, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(1, s.state.value.updated)
        assertEquals(1, s.state.value.index)
        assertEquals(Phase.LOADING, s.state.value.phase)
        assertEquals(1L, fake.sent[0].first)
        assertEquals(3499L, fake.sent[0].second.priceCents)
    }

    @Test
    fun lastSuccessIsDone() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(Phase.DONE, s.state.value.phase)
        assertEquals(1, s.state.value.updated)
    }

    @Test
    fun http422IsOtherProduct() = runTest {
        val (s, _) = session(2, http(422))
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(Phase.OTHER_PRODUCT, s.state.value.phase)
        assertEquals(0, s.state.value.index)
        s.skip()
        assertEquals(1, s.state.value.failed)
        assertEquals(1, s.state.value.index)
    }

    @Test
    fun http404FailsAndMovesOn() = runTest {
        val (s, _) = session(2, http(404))
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(1, s.state.value.failed)
        assertEquals(1, s.state.value.index)
        assertEquals(Phase.LOADING, s.state.value.phase)
    }

    @Test
    fun unreachableKeepsReadingAndRetryResendsIt() = runTest {
        val (s, fake) = session(2, Result.failure<OfferDto>(ApiError.Unreachable()), ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(Phase.UNREACHABLE, s.state.value.phase)
        assertTrue(s.state.value.canRetry)
        s.retry()
        assertEquals(2, fake.sent.size)
        assertEquals(fake.sent[0], fake.sent[1])
        assertEquals(1, s.state.value.updated)
        assertEquals(1, s.state.value.index)
    }

    @Test
    fun slowAndUnreachableSkip() = runTest {
        val (s, _) = session(2, Result.failure<OfferDto>(ApiError.Slow()))
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        assertEquals(Phase.UNREACHABLE, s.state.value.phase)
        s.skip()
        assertEquals(1, s.state.value.failed)
        assertEquals(1, s.state.value.index)
    }

    /** Only a lost connection is «Sem ligação ao servidor»; the server's other answers say what they are. */
    @Test
    fun otherServerErrorsAreServerErrorsAndCanBeSkipped() = runTest {
        val errors = listOf(ApiError.Unauthorized(), ApiError.NotConfigured(), ApiError.Http(400, "pedido inválido"), ApiError.Http(500, "erro interno"))
        for (e in errors) {
            val (s, _) = session(2, Result.failure<OfferDto>(e))
            s.onPageStarted(1, 0)
            s.onSnapshot(1, good, url, 100)
            assertEquals(Phase.SERVER_ERROR, s.state.value.phase, "$e")
            assertSame(e, s.state.value.error)
            s.skip()
            assertEquals(1, s.state.value.failed)
            assertEquals(1, s.state.value.index)
            assertEquals(null, s.state.value.error)
        }
    }

    @Test
    fun retryResendsAfterA5xxButNotA4xx() = runTest {
        val (s4, fake4) = session(2, Result.failure<OfferDto>(ApiError.Http(400, "pedido inválido")), ok)
        s4.onPageStarted(1, 0)
        s4.onSnapshot(1, good, url, 100)
        assertFalse(s4.state.value.canRetry)
        s4.retry()
        assertEquals(1, fake4.sent.size)
        assertEquals(Phase.SERVER_ERROR, s4.state.value.phase)

        val (s5, fake5) = session(2, Result.failure<OfferDto>(ApiError.Http(503, "indisponível")), ok)
        s5.onPageStarted(1, 0)
        s5.onSnapshot(1, good, url, 100)
        assertTrue(s5.state.value.canRetry)
        s5.retry()
        assertEquals(2, fake5.sent.size)
        assertEquals(1, s5.state.value.updated)

        val (su, _) = session(2, Result.failure<OfferDto>(ApiError.Unauthorized()))
        su.onPageStarted(1, 0)
        su.onSnapshot(1, good, url, 100)
        assertFalse(su.state.value.canRetry)
    }

    @Test
    fun challengeDoesNotCountToTwentySeconds() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, challenge, url, 1_000)
        assertEquals(Phase.CHALLENGE, s.state.value.phase)
        s.onTick(60_000)
        assertEquals(Phase.CHALLENGE, s.state.value.phase)
        s.onSnapshot(1, noPrice, url, 61_000) // 1 s of loading so far
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(61_000 + 18_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(61_000 + 19_500)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun challengeThenPriceIsRead() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, challenge, url, 1_000)
        s.onSnapshot(1, good, url, 30_000)
        assertEquals(Phase.DONE, s.state.value.phase)
        assertEquals(1, s.state.value.updated)
    }

    @Test
    fun challengeOverTwoMinutesIsNoPrice() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, challenge, url, 1_000)
        s.onTick(1_000 + 119_000)
        assertEquals(Phase.CHALLENGE, s.state.value.phase)
        s.onTick(1_000 + 121_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun twentySecondsWithoutPriceIsNoPrice() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 5_000)
        s.onSnapshot(1, noPrice, url, 10_000)
        s.onTick(24_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(25_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun skipFromLoadingChallengeAndNoPrice() = runTest {
        val (s, _) = session(4, ok)
        s.onPageStarted(1, 0)
        s.skip()
        assertEquals(1, s.state.value.failed)
        s.onPageStarted(2, 0)
        s.onSnapshot(2, challenge, url, 1)
        s.skip()
        assertEquals(2, s.state.value.failed)
        s.onPageStarted(3, 0)
        s.onTick(20_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
        s.skip()
        assertEquals(3, s.state.value.failed)
        assertEquals(3, s.state.value.index)
    }

    @Test
    fun manualPriceSavedCountsAsUpdated() = runTest {
        val (s, _) = session(2, ok)
        s.onPageStarted(1, 0)
        s.onTick(20_000)
        s.onManualPriceSaved()
        assertEquals(1, s.state.value.updated)
        assertEquals(1, s.state.value.index)
        assertEquals(Phase.LOADING, s.state.value.phase)
    }

    @Test
    fun nextOfferGetsFreshClock() = runTest {
        val (s, _) = session(2, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100)
        s.onPageStarted(2, 50_000)
        s.onTick(60_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
    }

    @Test
    fun clockStartsLazilyWhenPageNeverReportsAStart() = runTest {
        val (s, _) = session(1, ok)
        s.onTick(10_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(29_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(30_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun staleEventsFromAnotherOfferAreIgnored() = runTest {
        val (s, fake) = session(2, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, good, url, 100) // offer 1 done, offer 2 is current
        s.onSnapshot(1, good, url, 200) // stale
        s.onPageStarted(1, 300) // stale
        assertEquals(1, fake.sent.size)
        assertEquals(1, s.state.value.updated)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(10_000) // starts offer 2's clock at 10 s (stale start ignored)
        s.onTick(29_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(30_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun aReadThatEndsAfterTheOfferChangedIsDropped() = runTest {
        val sent = mutableListOf<Long>()
        val gate = CompletableDeferred<Unit>()
        val s = PhoneReadSession(
            listOf(target(1), target(2)),
            read = { h, u -> gate.await(); PhonePageReader.read(h, u) },
        ) { id, _ -> sent += id; ok }
        s.onPageStarted(1, 0)
        val reading = launch { s.onSnapshot(1, good, url, 100) }
        runCurrent()
        s.skip()
        gate.complete(Unit)
        reading.join()
        assertEquals(emptyList(), sent)
        assertEquals(1, s.state.value.index)
        assertEquals(Phase.LOADING, s.state.value.phase)
        assertEquals(0, s.state.value.updated)
    }

    @Test
    fun aReadThatEndsWhileAnotherIsBeingSentIsDropped() = runTest {
        val sent = mutableListOf<Long>()
        val gate = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Result<OfferDto>>()
        var first = true
        val s = PhoneReadSession(
            listOf(target(1), target(2)),
            read = { h, u ->
                if (first) {
                    first = false
                    gate.await()
                }
                PhonePageReader.read(h, u)
            },
        ) { id, _ -> sent += id; answer.await() }
        s.onPageStarted(1, 0)
        val late = launch { s.onSnapshot(1, good, url, 50) }
        runCurrent()
        val sending = launch { s.onSnapshot(1, good, url, 100) }
        runCurrent()
        assertEquals(Phase.SENDING, s.state.value.phase)
        gate.complete(Unit)
        runCurrent()
        answer.complete(ok)
        sending.join()
        late.join()
        assertEquals(listOf(1L), sent)
    }

    @Test
    fun timeInTheBackgroundDoesNotCount() = runTest {
        val (s, _) = session(2, ok)
        s.onPageStarted(1, 0)
        s.onPause(5_000)
        s.onTick(60_000)
        s.onSnapshot(1, noPrice, url, 60_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onResume(100_000)
        s.onTick(114_000)
        assertEquals(Phase.LOADING, s.state.value.phase)
        s.onTick(115_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }

    @Test
    fun nothingIsReadInTheBackground() = runTest {
        val (s, fake) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onPause(100)
        s.onSnapshot(1, good, url, 200)
        assertEquals(emptyList(), fake.sent)
        s.onResume(300)
        s.onSnapshot(1, good, url, 400)
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun aVerificationPausedInTheBackgroundKeepsItsTwoMinutes() = runTest {
        val (s, _) = session(1, ok)
        s.onPageStarted(1, 0)
        s.onSnapshot(1, challenge, url, 1_000)
        s.onPause(60_000)
        s.onResume(600_000)
        s.onSnapshot(1, challenge, url, 660_000)
        assertEquals(Phase.CHALLENGE, s.state.value.phase)
        s.onTick(662_000)
        assertEquals(Phase.NO_PRICE, s.state.value.phase)
    }
}
