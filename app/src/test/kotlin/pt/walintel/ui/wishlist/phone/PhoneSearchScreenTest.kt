package pt.walintel.ui.wishlist.phone

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import pt.walintel.ui.navigation.PhoneSearchRoute
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.wishlist.ApiError
import pt.walintel.wishlist.PhoneSearchTarget
import pt.walintel.wishlist.phone.PhonePageReader
import kotlin.test.assertEquals

/** «Procurar noutras lojas» with a page that is not a browser: what it shows, loads, copies and sends. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class PhoneSearchScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = ViewModelStore()
    private val worten = "https://www.worten.pt/search?query=Teclado+Exemplo+K1"
    private val fnac = "https://www.fnac.pt/SearchResult/ResultList.aspx?Search=Teclado+Exemplo+K1"
    private val productPage = "https://www.worten.pt/p/teclado-exemplo-k1"
    private val good = """<script type="application/ld+json">{"@type":"Product","name":"Teclado Exemplo K1","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>"""
    private val challenge = "<html><title>Just a moment...</title></html>"

    /** Stands in for the WebView: what it was told to load, and the page the test puts on it. */
    private class FakePageHost : PageHost {
        val loads = mutableListOf<String>()
        var html: String? = null
        var url = ""
        var started: () -> Unit = {}
        var finished: () -> Unit = {}
        var pauses = 0
        var resumes = 0

        /** The view's back list, as the WebView keeps it: every page visited, [index] is on screen. */
        val history = mutableListOf<String>()
        var index = -1
        var backs = 0

        /** A new entry after the one on screen; the ones ahead of it are dropped, as in a browser. */
        private fun visit(at: String) {
            while (history.size > index + 1) history.removeAt(history.lastIndex)
            history += at
            index = history.lastIndex
        }

        override fun load(url: String) {
            loads += url
            this.url = url
            html = null
            visit(url)
        }

        override fun canGoBack() = index > 0

        override fun goBack() {
            backs++
            index--
            url = history[index]
            html = null
        }

        override fun historyIndex() = index

        override fun currentUrl(): String? = url.ifEmpty { null }

        var snapshots = 0

        override suspend fun snapshot(): Pair<String, String>? {
            snapshots++
            return html?.let { it to url }
        }

        override fun pause() {
            pauses++
        }

        override fun resume() {
            resumes++
        }

        @Composable
        override fun Page(onStarted: () -> Unit, onFinished: () -> Unit, modifier: Modifier) {
            started = onStarted
            finished = onFinished
            Box(modifier.testTag("page"))
        }

        /** The user taps a product: its page loads and shows [content]. */
        fun show(content: String, at: String) {
            started()
            url = at
            html = content
            visit(at)
            finished()
        }

        /** The page asked for with [load] (the store's search) finishes loading. */
        fun loaded() {
            started()
            finished()
        }
    }

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private class Backend {
        val sent = mutableListOf<String>()
        var answer: Result<OfferDto>? = null
        var sending: CompletableDeferred<Unit>? = null
        var check: Result<Unit> = Result.success(Unit)
        var stores = listOf("Worten", "FNAC", "Darty")
        val copied = mutableListOf<String>()
        val shared = mutableListOf<String>()
        var shareAnswer: Result<OfferDto>? = null
        val opened = mutableListOf<String>()
    }

    private fun dto() = OfferDto(
        1, 7, "https://www.worten.pt/p/teclado-exemplo-k1", "Worten", 3499, null, null, "EUR", true, null,
        OfferState.CONFIRMED, OfferSource.MANUAL, ReadMode.PHONE, 0, 0, null,
    )

    private fun viewModel(b: Backend) = store.own(
        PhoneSearchViewModel(
            productId = 7,
            target = { PhoneSearchTarget(7, "Teclado Exemplo K1", "Teclado Exemplo K1", b.stores) },
            send = { _, request ->
                b.sent += request.finalUrl
                b.sending?.await()
                b.answer ?: Result.success(dto())
            },
            addOffer = { _, link -> b.shared += link; b.shareAnswer ?: Result.success(dto()) },
            read = { html, url -> PhonePageReader.read(html, url) },
            checkServer = { b.check },
        ),
    )

    private var closed = 0
    private lateinit var back: OnBackPressedDispatcher

    private fun show(
        b: Backend = Backend(),
        host: FakePageHost = FakePageHost(),
        owner: Owner = Owner(),
        shared: androidx.compose.runtime.MutableState<String?> = androidx.compose.runtime.mutableStateOf(null),
    ): Pair<Backend, FakePageHost> {
        val vm = viewModel(b)
        compose.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            // What the navigation does with Back the screen does not take: it closes the screen.
            BackHandler { closed++ }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                WalIntelTheme {
                    PhoneSearchDestination(
                        PhoneSearchRoute(7), PaddingValues(), onClose = { closed++ },
                        viewModel = vm, host = host, copy = { b.copied += it },
                        openInBrowser = { b.opened += it },
                        sharedUrl = shared.value, onSharedUrlHandled = { shared.value = null },
                    )
                }
            }
        }
        compose.waitForIdle()
        return b to host
    }

    private fun page(host: FakePageHost, content: String = good, at: String = productPage) {
        compose.runOnIdle { host.show(content, at) }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun pressBack() {
        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = store.clear()

    @Test
    fun itOpensTheFirstStoresSearchAndCopiesTheSearch() {
        val (b, host) = show()
        compose.onNodeWithText("Procurar noutras lojas").assertIsDisplayed()
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        compose.onNodeWithText("Toca no produto certo. Quando abrir, eu leio o preço.").assertIsDisplayed()
        compose.onNodeWithText("Pesquisa copiada: Teclado Exemplo K1").assertIsDisplayed()
        compose.onNodeWithText("Seguinte").assertIsDisplayed()
        compose.onNodeWithTag("page").assertIsDisplayed()
        assertEquals(listOf(worten), host.loads)
        assertEquals(listOf("Teclado Exemplo K1"), b.copied)
    }

    @Test
    fun aPageWithAPriceOffersTheCardWithNameAndPrice() {
        val (b, host) = show()
        page(host)
        compose.onNodeWithText("Adicionar esta oferta?").assertIsDisplayed()
        compose.onNodeWithText("Teclado Exemplo K1 · 34,99 €").assertIsDisplayed()
        compose.onNodeWithText("Não é este").assertIsDisplayed()
        assertEquals(emptyList(), b.sent)
    }

    @Test
    fun withoutANameTheCardSaysTheStore() {
        val (_, host) = show()
        page(host, """<script type="application/ld+json">{"@type":"Product","offers":{"price":"34.99","priceCurrency":"EUR"}}</script>""")
        compose.onNodeWithText("Worten · 34,99 €").assertIsDisplayed()
    }

    @Test
    fun addingSendsTheOfferAndOpensTheNextStore() {
        val (b, host) = show()
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        assertEquals(listOf(productPage), b.sent)
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        assertEquals(listOf(worten, fnac), host.loads)
        assertEquals(listOf("Teclado Exemplo K1", "Teclado Exemplo K1"), b.copied)
    }

    @Test
    fun notThisHidesTheCard() {
        val (b, host) = show()
        page(host)
        compose.onNodeWithText("Não é este").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        // The same page read again does not bring it back.
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        assertEquals(emptyList(), b.sent)
    }

    @Test
    fun nextOpensTheNextStore() {
        val (_, host) = show()
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
        assertEquals(listOf(worten, fnac), host.loads)
    }

    @Test
    fun theSummaryCountsTheStoresAdded() {
        val (_, host) = show()
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.onNodeWithText("Seguinte").performClick()
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 loja adicionada").assertIsDisplayed()
        compose.onNodeWithTag("page").assertDoesNotExist()
        compose.onNodeWithText("Fechar").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun withNothingAddedTheSummarySaysSo() {
        show()
        repeat(3) { compose.onNodeWithText("Seguinte").performClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Nenhuma loja adicionada").assertIsDisplayed()
    }

    /** Review Focus 5: every store already there; no page is loaded and nothing is copied. */
    @Test
    fun withEveryStoreAlreadyThereNothingLoads() {
        val b = Backend().apply { stores = emptyList() }
        val (_, host) = show(b)
        compose.onNodeWithText("Já tens todas estas lojas").assertIsDisplayed()
        compose.onNodeWithText("Fechar").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList(), host.loads)
        assertEquals(emptyList(), b.copied)
    }

    /** Review Focus 4: in the background nothing is read or loaded; back in front, the same store goes on. */
    @Test
    fun inTheBackgroundNothingIsReadAndTheSameStoreGoesOn() {
        val owner = Owner()
        val (b, host) = show(owner = owner)
        assertEquals(1, host.resumes)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.waitForIdle()
        assertEquals(1, host.pauses)
        val before = host.snapshots
        page(host)
        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        // The page is not even looked at.
        assertEquals(before, host.snapshots)

        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals(2, host.resumes)
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        // Not loaded again: the user's page stays.
        assertEquals(listOf(worten), host.loads)
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertIsDisplayed()
        assertEquals(emptyList(), b.sent)
    }

    /** The answer to «Adicionar» arrives in the background: the next store waits for the app to be back. */
    @Test
    fun theNextStoreLoadsOnlyOnceTheAppIsBack() {
        val owner = Owner()
        val b = Backend().apply { sending = CompletableDeferred() }
        val (_, host) = show(b, owner = owner)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(PhoneSearchTags.SENDING).assertIsDisplayed()
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.waitForIdle()
        compose.runOnIdle { b.sending!!.complete(Unit) }
        compose.waitForIdle()
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
        assertEquals(listOf(worten), host.loads)
        assertEquals(listOf("Teclado Exemplo K1"), b.copied)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals(listOf(worten, fnac), host.loads)
        assertEquals(2, b.copied.size)
    }

    @Test
    fun aVerificationPageAsksTheUserToSolveIt() {
        val (_, host) = show()
        page(host, challenge)
        compose.onNodeWithText("Resolve a verificação da loja para continuar").assertIsDisplayed()
        compose.onNodeWithText("Seguinte").assertIsDisplayed()
    }

    @Test
    fun withoutTheServerTheOfferIsSentAgain() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        assertEquals(1, count("Seguinte"))
        b.answer = null
        compose.onNodeWithText("Tentar outra vez").performClick()
        compose.waitForIdle()
        assertEquals(listOf(productPage, productPage), b.sent)
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
    }

    @Test
    fun withoutTheServerTheStoreCanBeSkipped() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
    }

    @Test
    fun theServersRefusalIsShownAndTheCardGoes() {
        val b = Backend().apply { answer = Result.failure(ApiError.Http(422, "Esta página é de outro produto")) }
        val (_, host) = show(b)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Esta página é de outro produto").assertIsDisplayed()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
    }

    /** Before any page of the store loads, «Abrir no Chrome» opens the store's search. */
    @Test
    fun openInChromeOpensTheStoresSearchAtFirst() {
        val (b, _) = show()
        compose.onNodeWithText("Abrir no Chrome").performClick()
        compose.waitForIdle()
        assertEquals(listOf(worten), b.opened)
    }

    @Test
    fun openInChromeOpensThePageOnScreen() {
        val (b, host) = show()
        page(host)
        compose.onNodeWithText("Abrir no Chrome").performClick()
        compose.waitForIdle()
        assertEquals(listOf(productPage), b.opened)
        assertEquals(emptyList(), b.sent)
    }

    /** A product link shared to the app while the search is open goes to this product. */
    @Test
    fun aSharedLinkOfTheCurrentStoreIsAddedAndTheNextStoreOpens() {
        val shared = androidx.compose.runtime.mutableStateOf<String?>(productPage)
        val (b, host) = show(shared = shared)
        compose.waitUntil(5_000) { count("Oferta adicionada: Worten") > 0 }
        assertEquals(listOf(productPage), b.shared)
        assertEquals(null, shared.value)
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
        assertEquals(listOf(worten, fnac), host.loads)
        assertEquals(emptyList(), b.sent)
    }

    @Test
    fun aRefusedSharedLinkSaysTheServersText() {
        val b = Backend().apply { shareAnswer = Result.failure(ApiError.Http(422, "Esta página é de outro produto")) }
        val (_, _) = show(b, shared = androidx.compose.runtime.mutableStateOf(productPage))
        compose.waitUntil(5_000) { count("Esta página é de outro produto") > 0 }
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
    }

    @Test
    fun anOldServerSaysToUpdateItAndLoadsNothing() {
        val b = Backend().apply { check = Result.failure(ApiError.Incompatible("0.7.0", 2)) }
        val (_, host) = show(b)
        compose.onNodeWithText("Procurar noutras lojas").assertIsDisplayed()
        compose.onNodeWithText("Versão do servidor incompatível — atualiza o servidor").assertIsDisplayed()
        compose.onNodeWithText("Fechar").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList(), host.loads)
        assertEquals(emptyList(), b.copied)
    }

    @Test
    fun withoutAConnectionTheCheckIsTriedAgain() {
        val b = Backend().apply { check = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        assertEquals(emptyList(), host.loads)
        b.check = Result.success(Unit)
        compose.onNodeWithText("Tentar outra vez").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        assertEquals(listOf(worten), host.loads)
    }

    /** Back goes to the previous page of the store (the results), and the search stays open. */
    @Test
    fun backWithAPreviousPageGoesBackToIt() {
        val (_, host) = show()
        compose.runOnIdle { host.loaded() }
        page(host)
        pressBack()
        assertEquals(1, host.backs)
        assertEquals(0, closed)
        assertEquals(worten, host.history[host.index])
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        // Back at the store's first page closes the search.
        pressBack()
        assertEquals(1, host.backs)
        assertEquals(1, closed)
    }

    @Test
    fun backWithNoPreviousPageClosesTheSearch() {
        val (_, host) = show()
        compose.runOnIdle { host.loaded() }
        pressBack()
        assertEquals(0, host.backs)
        assertEquals(1, closed)
    }

    /** Back never walks into the previous store's pages, not even before the new store's page has loaded. */
    @Test
    fun backWhileTheNextStoreIsLoadingClosesTheSearch() {
        val (_, host) = show()
        compose.runOnIdle { host.loaded() }
        page(host)
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        // FNAC's search has started, not finished; the snapshot loop runs meanwhile.
        compose.runOnIdle { host.started() }
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        pressBack()
        assertEquals(0, host.backs)
        assertEquals(1, closed)
    }

    /** In the next store, Back goes from a product to its results, and then closes the search. */
    @Test
    fun inTheNextStoreBackStopsAtItsFirstPage() {
        val fnacProduct = "https://www.fnac.pt/a1/teclado-exemplo-k1"
        val (_, host) = show()
        compose.runOnIdle { host.loaded() }
        page(host)
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        // A result is tapped before the search page finished loading: the results stay in the history.
        compose.runOnIdle { host.started() }
        page(host, at = fnacProduct)
        pressBack()
        assertEquals(1, host.backs)
        assertEquals(0, closed)
        assertEquals(fnac, host.history[host.index])
        pressBack()
        assertEquals(1, host.backs)
        assertEquals(1, closed)
    }

    /** No answer from the server: the card is still seen, «Adicionar» waits for «Tentar outra vez». */
    @Test
    fun withoutTheServerTheCardStaysAndNotThisDropsIt() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unreachable()) }
        val (_, host) = show(b)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithText("Adicionar esta oferta?").assertIsDisplayed()
        compose.onNodeWithText("Teclado Exemplo K1 · 34,99 €").assertIsDisplayed()
        compose.onNodeWithText("Adicionar").assertIsNotEnabled()
        compose.onNodeWithText("Não é este").assertIsEnabled().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        compose.onNodeWithText("Sem ligação ao servidor").assertDoesNotExist()
        compose.onNodeWithText("Worten · 1 de 3").assertIsDisplayed()
        // The page read again does not bring it back.
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        compose.onNodeWithText("Adicionar esta oferta?").assertDoesNotExist()
        assertEquals(listOf(productPage), b.sent)
    }

    /** A wrong code is said in the app's words, as in «Atualizar preços», not the error's own text. */
    @Test
    fun aWrongCodeIsSaidInTheAppsWords() {
        val b = Backend().apply { answer = Result.failure(ApiError.Unauthorized()) }
        val (_, host) = show(b)
        page(host)
        compose.onNodeWithText("Adicionar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Código errado").assertIsDisplayed()
        compose.onNodeWithText("código errado").assertDoesNotExist()
    }

    /** Review Focus 4: after a rotation the same store is back on screen. */
    @Test
    fun aRotationKeepsTheStore() {
        val b = Backend()
        val host = FakePageHost()
        val vm = viewModel(b)
        val restore = StateRestorationTester(compose)
        restore.setContent {
            WalIntelTheme {
                PhoneSearchDestination(PhoneSearchRoute(7), PaddingValues(), onClose = {}, viewModel = vm, host = host, copy = { b.copied += it })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Seguinte").performClick()
        compose.waitForIdle()
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText("FNAC · 2 de 3").assertIsDisplayed()
    }
}
