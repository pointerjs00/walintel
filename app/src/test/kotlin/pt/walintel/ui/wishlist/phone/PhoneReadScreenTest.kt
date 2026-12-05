package pt.walintel.ui.wishlist.phone

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ReadMode
import pt.walintel.data.own
import pt.walintel.ui.components.EuroSheetTags
import pt.walintel.ui.navigation.PhoneReadRoute
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneDueOffer
import pt.walintel.wishlist.phone.PhonePageReader
import kotlin.test.assertEquals

/** «Atualizar preços» with a page that is not a browser: what it shows at each step and what it sends. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class PhoneReadScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = ViewModelStore()
    private val url1 = "https://loja.exemplo/k1"
    private val url2 = "https://outra.exemplo/m2"
    private val good = """<script type="application/ld+json">{"@type":"Product","name":"Teclado Exemplo K1","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>"""
    private val challenge = "<html><title>Just a moment...</title></html>"

    /** Stands in for the WebView: what it was told to load, and the page the test puts on it. */
    private class FakePageHost : PageHost {
        val loads = mutableListOf<String>()
        var html: String? = null
        private var url = ""
        var started: () -> Unit = {}
        var finished: () -> Unit = {}

        override fun load(url: String) {
            loads += url
            this.url = url
            html = null
        }

        override suspend fun snapshot(): Pair<String, String>? = html?.let { it to url }

        var pauses = 0
        var resumes = 0

        override fun pause() {
            pauses++
        }

        override fun resume() {
            resumes++
        }

        // «Atualizar preços» keeps its 0.7.0 Back: these are not used.
        override fun canGoBack() = false

        override fun goBack() = Unit

        override fun historyIndex() = 0

        override fun currentUrl(): String? = null

        @Composable
        override fun Page(onStarted: () -> Unit, onFinished: () -> Unit, modifier: Modifier) {
            started = onStarted
            finished = onFinished
            Box(modifier.testTag("page"))
        }

        /** The page loads and shows [content]. */
        fun show(content: String) {
            started()
            html = content
            finished()
        }
    }

    /** The screen's lifecycle, moved by the test (the app going to the background and back). */
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private class Backend {
        val sent = mutableListOf<Long>()
        val manual = mutableListOf<Pair<Long, Long>>()
        var answer: Result<OfferDto>? = null
        var manualAnswer: Result<OfferDto>? = null
        var sending: CompletableDeferred<Unit>? = null
        var now = 0L
        var check: Result<Unit> = Result.success(Unit)
    }

    private fun dto(id: Long) = OfferDto(
        id, id, url1, "Loja Exemplo", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.ORIGIN, ReadMode.PHONE, 0, 0, null,
    )

    private val targets = listOf(
        PhoneDueOffer(11, 1, "Teclado Exemplo K1", "Loja Exemplo", url1),
        PhoneDueOffer(12, 2, "Rato Exemplo M2", "Outra Loja Exemplo", url2),
    )

    private fun viewModel(b: Backend) = store.own(
        PhoneReadViewModel(
            offerIds = emptyList(),
            targets = { targets },
            send = { id, _ ->
                b.sent += id
                b.sending?.await()
                b.answer ?: Result.success(dto(id))
            },
            saveManual = { id, cents -> b.manual += id to cents; b.manualAnswer ?: Result.success(dto(id)) },
            now = { b.now },
            // The page is parsed right away here (in the app it goes to Dispatchers.Default).
            read = { html, url -> PhonePageReader.read(html, url) },
            checkServer = { b.check },
        ),
    )

    private var closed = 0

    private fun show(
        b: Backend = Backend(),
        host: FakePageHost = FakePageHost(),
        owner: Owner = Owner(),
    ): Pair<Backend, FakePageHost> {
        val vm = viewModel(b)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                WalIntelTheme {
                    PhoneReadDestination(PhoneReadRoute(), PaddingValues(), onClose = { closed++ }, viewModel = vm, host = host)
                }
            }
        }
        compose.waitForIdle()
        return b to host
    }

    private fun page(host: FakePageHost, content: String) {
        compose.runOnIdle { host.show(content) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = store.clear()

    @Test
    fun itStartsOnTheFirstOfferAndLoadsItsPage() {
        val (_, host) = show()
        compose.onNodeWithText("Atualizar preços").assertIsDisplayed()
        compose.onNodeWithText("1 de 2 · Loja Exemplo").assertIsDisplayed()
        compose.onNodeWithTag("page").assertIsDisplayed()
        assertEquals(listOf(url1), host.loads)
    }

    @Test
    fun aPriceOnThePageIsSentAndTheNextOfferOpens() {
        val (b, host) = show()
        page(host, good)
        assertEquals(listOf(11L), b.sent)
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
        assertEquals(listOf(url1, url2), host.loads)
    }

    /** Until the next page starts, the view still shows the previous one: it is not read for the next offer. */
    @Test
    fun thePreviousPageIsNotReadForTheNextOffer() {
        val (b, host) = show()
        page(host, good)
        compose.runOnIdle {
            host.html = good
            host.finished()
        }
        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()
        assertEquals(listOf(11L), b.sent)
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    @Test
    fun theSnapshotLoopReadsAPageThatNeverFinishes() {
        val (b, host) = show()
        compose.runOnIdle {
            host.started()
            host.html = good
        }
        compose.waitForIdle()
        assertEquals(emptyList(), b.sent)
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        assertEquals(listOf(11L), b.sent)
    }

    @Test
    fun aVerificationPageAsksTheUserToSolveIt() {
        val (_, host) = show()
        page(host, challenge)
        compose.onNodeWithText("Resolve a verificação da loja para continuar").assertIsDisplayed()
        compose.onNodeWithText("Saltar").assertIsDisplayed()
    }

    @Test
    fun theSummaryCountsWhatWasUpdatedAndWhatFailed() {
        val (_, host) = show()
        page(host, good)
        compose.onNodeWithText("Saltar").performClick()
        compose.onNodeWithText("1 atualizado · 1 falhou").assertIsDisplayed()
        compose.onNodeWithText("Fechar").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun withNothingDueItSaysSo() {
        val vm = store.own(PhoneReadViewModel(emptyList(), { emptyList() }, { _, _ -> error("não") }, { _, _ -> error("não") }, { 0L }))
        compose.setContent {
            WalIntelTheme { PhoneReadDestination(PhoneReadRoute(), PaddingValues(), onClose = {}, viewModel = vm, host = FakePageHost()) }
        }
        compose.onNodeWithText("Nada para atualizar").assertIsDisplayed()
    }

    @Test
    fun aPriceWrittenByHandThatIsNotSavedSaysWhy() {
        val b = Backend().apply { manualAnswer = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        compose.runOnIdle { host.started() }
        b.now = 20_000
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.onNodeWithText("Escrever preço").performClick()
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("34,99")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTextCount("Sem ligação ao servidor") > 0 }
        assertEquals(listOf(11L to 3_499L), b.manual)
        compose.onNodeWithText("1 de 2 · Loja Exemplo").assertIsDisplayed()
        compose.onNodeWithText("Não consegui ler o preço").assertIsDisplayed()
    }

    @Test
    fun whileThePriceIsSentItShows() {
        val b = Backend().apply { sending = CompletableDeferred() }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithTag(PhoneReadTags.SENDING).assertIsDisplayed()
        compose.runOnIdle { b.sending!!.complete(Unit) }
        compose.waitForIdle()
        compose.onNodeWithTag(PhoneReadTags.SENDING).assertDoesNotExist()
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    /** «Nem leituras em segundo plano»: in the background nothing is read and the 20 s stand still. */
    @Test
    fun inTheBackgroundNothingIsReadAndTheClockStops() {
        val owner = Owner()
        val (b, host) = show(owner = owner)
        compose.runOnIdle { host.started() }
        compose.waitForIdle()
        assertEquals(1, host.resumes)
        b.now = 1_000
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.waitForIdle()
        assertEquals(1, host.pauses)
        compose.runOnIdle {
            host.html = good
            host.finished()
        }
        b.now = 60_000
        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()
        assertEquals(emptyList(), b.sent)

        compose.runOnIdle {
            host.html = null
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        compose.waitForIdle()
        assertEquals(2, host.resumes)
        // Back in front at 60 s with 1 s of reading before: far from the 20 s.
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.onNodeWithText("Não consegui ler o preço").assertDoesNotExist()
        compose.runOnIdle { host.html = good }
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        assertEquals(listOf(11L), b.sent)
    }

    @Test
    fun withoutAPriceTheUserCanWriteIt() {
        val (b, host) = show()
        compose.runOnIdle { host.started() }
        b.now = 20_000
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.onNodeWithText("Não consegui ler o preço").assertIsDisplayed()
        compose.onNodeWithText("Escrever preço").performClick()
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("34,99")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitUntil(5_000) { b.manual.isNotEmpty() }
        assertEquals(listOf(11L to 3_499L), b.manual)
        compose.waitUntil(5_000) { compose.onAllNodesWithTextCount("2 de 2 · Outra Loja Exemplo") > 0 }
    }

    @Test
    fun withoutTheServerTheSameReadingIsSentAgain() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        b.answer = null
        compose.onNodeWithText("Tentar outra vez").performClick()
        compose.waitForIdle()
        assertEquals(listOf(11L, 11L), b.sent)
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    @Test
    fun anotherProductsPageCanBeSkipped() {
        val b = Backend().apply { answer = Result.failure(ApiError.Http(422, "outro")) }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithText("Esta página é de outro produto").assertIsDisplayed()
        compose.onNodeWithText("Saltar").performClick()
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    /** Review Focus 4: after a rotation the same offer is back on screen and its page loads again. */
    @Test
    fun aRotationKeepsTheOfferAndReloadsItsPage() {
        val b = Backend()
        val host = FakePageHost()
        val vm = viewModel(b)
        val restore = StateRestorationTester(compose)
        restore.setContent {
            WalIntelTheme { PhoneReadDestination(PhoneReadRoute(), PaddingValues(), onClose = {}, viewModel = vm, host = host) }
        }
        page(host, good)
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
        assertEquals(listOf(url1, url2, url2), host.loads)
        assertEquals(listOf(11L), b.sent)
    }

    // ---------- F1: the server check before the first page ----------

    @Test
    fun anOldServerSaysToUpdateItAndLoadsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.Incompatible("0.6.0", 1)) }
        val (_, host) = show(b)
        compose.onNodeWithText("Versão do servidor incompatível — atualiza o servidor").assertIsDisplayed()
        compose.onNodeWithText("Tentar outra vez").assertDoesNotExist()
        compose.onNodeWithText("Fechar").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList(), host.loads)
        assertEquals(emptyList(), b.sent)
    }

    @Test
    fun withoutAServerSetUpItSaysSoAndLoadsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.NotConfigured()) }
        val (_, host) = show(b)
        compose.onNodeWithText("Configura o servidor da wishlist").assertIsDisplayed()
        compose.onNodeWithText("Tentar outra vez").assertDoesNotExist()
        compose.onNodeWithText("Fechar").assertIsDisplayed()
        assertEquals(emptyList(), host.loads)
    }

    @Test
    fun withoutAConnectionTheCheckIsTriedAgain() {
        val b = Backend().apply { check = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithText("Fechar").assertIsDisplayed()
        assertEquals(emptyList(), host.loads)
        b.check = Result.success(Unit)
        compose.onNodeWithText("Tentar outra vez").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 de 2 · Loja Exemplo").assertIsDisplayed()
        assertEquals(listOf(url1), host.loads)
    }

    // ---------- F3: no page loads in the background ----------

    @Test
    fun theNextPageLoadsOnlyOnceTheAppIsBack() {
        val owner = Owner()
        val (_, host) = show(owner = owner)
        assertEquals(listOf(url1), host.loads)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.waitForIdle()
        compose.onNodeWithText("Saltar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
        assertEquals(listOf(url1), host.loads)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals(listOf(url1, url2), host.loads)
        // Pausing and coming back on the same offer does not load it again.
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.waitForIdle()
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals(listOf(url1, url2), host.loads)
    }

    // ---------- F4: the server's other errors ----------

    @Test
    fun aServerFailureShowsItsMessageAndCanBeTriedAgain() {
        val b = Backend().apply { answer = Result.failure(ApiError.Http(500, "Erro interno do servidor")) }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithText("Erro interno do servidor").assertIsDisplayed()
        compose.onNodeWithText("Sem ligação ao servidor").assertDoesNotExist()
        b.answer = null
        compose.onNodeWithText("Tentar outra vez").performClick()
        compose.waitForIdle()
        assertEquals(listOf(11L, 11L), b.sent)
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    @Test
    fun aRefusedRequestShowsItsMessageWithoutTryingAgain() {
        val b = Backend().apply { answer = Result.failure(ApiError.Http(400, "Pedido inválido")) }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithText("Pedido inválido").assertIsDisplayed()
        compose.onNodeWithText("Tentar outra vez").assertDoesNotExist()
        compose.onNodeWithText("Saltar").performClick()
        compose.onNodeWithText("2 de 2 · Outra Loja Exemplo").assertIsDisplayed()
    }

    @Test
    fun aWrongCodeSaysSoWithoutTryingAgain() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unauthorized()) }
        val (_, host) = show(b)
        page(host, good)
        compose.onNodeWithText("Código errado").assertIsDisplayed()
        compose.onNodeWithText("Sem ligação ao servidor").assertDoesNotExist()
        compose.onNodeWithText("Tentar outra vez").assertDoesNotExist()
        compose.onNodeWithText("Saltar").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
