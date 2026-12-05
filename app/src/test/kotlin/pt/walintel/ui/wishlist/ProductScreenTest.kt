package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.wishlist.DiscoveryState
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.ui.components.EuroSheetTags
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.wishlist.ApiError
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A product's page: the stores' table, proposals, history, tip, purchase link and the writes it offers. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2000dp")
class ProductScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private class Recorder {
        val added = mutableListOf<String>()
        val confirmed = mutableListOf<Long>()
        val rejected = mutableListOf<Long>()
        val manual = mutableListOf<Pair<Long, Long>>()
        val targets = mutableListOf<Long?>()
        val notes = mutableListOf<String>()
        var refreshed = 0
        var bought = 0
        var gaveUp = 0
        val opened = mutableListOf<Pair<Long, YearMonth>>()
        val updated = mutableListOf<Long>()
        var addAnswer: Result<Unit> = Result.success(Unit)
        var searched = 0

        val actions = ProductActions(
            addOffer = {
                added += it
                addAnswer
            },
            confirm = { confirmed += it },
            reject = { rejected += it },
            manualPrice = { id, cents -> manual += id to cents },
            refresh = { refreshed++ },
            setTarget = { targets += it },
            setNotes = { notes += it },
            markBought = { bought++ },
            giveUp = { gaveUp++ },
        )
    }

    private fun show(state: ProductUiState = sampleProduct(), r: Recorder = Recorder()): Recorder {
        compose.setContent {
            WalIntelTheme {
                ProductScreen(
                    state, PaddingValues(), r.actions, onBack = {},
                    onOpenTransaction = { id, month -> r.opened += id to month },
                    onUpdateOffer = { r.updated += it },
                    onSearchPhone = { r.searched++ },
                )
            }
        }
        return r
    }

    private fun text(text: String) = compose.onAllNodesWithText(text)[0].also { it.performScrollTo() }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    fun theTableIsSortedByPriceWithShippingAndSoldOutAndFailingStoresLast() {
        val order = sampleProduct().offers.map { it.store }
        assertEquals(
            listOf("Outra Loja Exemplo", "Loja Exemplo", "Terceira Loja Exemplo", "Quarta Loja Exemplo"),
            order,
        )
        show()
        for (store in order) text(store).assertIsDisplayed()
        // The cheapest is the headline: 125,00 € at Outra Loja Exemplo.
        assertTrue(count("125,00 €") >= 2)
    }

    /** «Procurar no telemóvel» next to «Adicionar outra loja», while there is a search store left. */
    @Test
    fun theSearchButtonShowsWithStoresLeftAndOpensTheSearch() {
        val r = show(sampleProduct().copy(searchStores = listOf("FNAC", "PCDiga")))
        text("Adicionar outra loja").assertIsDisplayed()
        text("Procurar no telemóvel").assertIsDisplayed().performClick()
        assertEquals(1, r.searched)
    }

    /** Review Focus 5: every search store already there, no button. */
    @Test
    fun theSearchButtonIsHiddenWithoutStoresLeft() {
        show(sampleProduct().copy(searchStores = emptyList()))
        text("Adicionar outra loja").assertIsDisplayed()
        compose.onNodeWithText("Procurar no telemóvel").assertDoesNotExist()
    }

    @Test
    fun theUpdateButtonShowsOnAFailingOfferAndNotOnAGoodOne() {
        show()
        // Offer 4 (HTTP, failing) has it; offers 1 to 3 (HTTP, good) do not.
        compose.onNodeWithTag(OfferTags.update(4)).performScrollTo().assertIsDisplayed()
        for (id in 1L..3L) compose.onNodeWithTag(OfferTags.update(id)).assertDoesNotExist()
    }

    @Test
    fun theUpdateButtonOpensTheUpdateScreenForThatOffer() {
        val r = show()
        compose.onNodeWithTag(OfferTags.update(4)).performScrollTo().performClick()
        assertEquals(listOf(4L), r.updated)
    }

    @Test
    fun shippingIsUnknownOrAddedAndSoldOutAndFailingSayWhy() {
        show()
        assertTrue(count("portes ?") >= 1)
        text("+ 4,99 € portes").assertIsDisplayed()
        text("Esgotado").assertIsDisplayed()
        text("Não consegui ler desde 28 nov").assertIsDisplayed()
        // Read a day ago.
        assertTrue(count("há 1 dia") >= 2)
    }

    @Test
    fun anOfferWithAnErrorButARecentGoodReadIsStillShownNormally() {
        val offers = SampleProductCopy.second.map { if (it.id == 4L) it.copy(lastSuccessAt = Now - 3_600_000L * 3) else it }
        show(sampleProduct(offers = offers))
        text("há 3 h").assertIsDisplayed()
        compose.onNodeWithText("Não consegui ler", substring = true).assertDoesNotExist()
    }

    @Test
    fun onlyProposalsAreToConfirmAndTheButtonsAnswer() {
        val r = show()
        text("Confirma se é o mesmo").assertIsDisplayed()
        text("Loja Proposta Exemplo").assertIsDisplayed()
        compose.onNodeWithTag(OfferTags.confirm(5)).performScrollTo().performClick()
        compose.onNodeWithTag(OfferTags.reject(5)).performScrollTo().performClick()
        assertEquals(listOf(5L), r.confirmed)
        assertEquals(listOf(5L), r.rejected)
    }

    @Test
    fun withoutProposalsThereIsNoConfirmSection() {
        show(sampleProduct(offers = SampleProductCopy.second.filter { it.id != 5L }))
        compose.onNodeWithText("Confirma se é o mesmo").assertDoesNotExist()
    }

    @Test
    fun whileTheServerSearchesItSaysSo() {
        show(sampleProduct(product = SampleProductCopy.first.copy(discovery = DiscoveryState.RUNNING)))
        text("A procurar noutras lojas…").assertIsDisplayed()
    }

    @Test
    fun refreshAddStoreGiveUpAndBoughtCallTheirActions() {
        val r = show()
        compose.onNodeWithTag(ProductTags.REFRESH).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.GIVE_UP).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.BOUGHT).performScrollTo().performClick()
        assertEquals(1, r.refreshed)
        assertEquals(1, r.gaveUp)
        assertEquals(1, r.bought)
    }

    @Test
    fun anotherStoreIsAddedByPastingItsLink() {
        val r = show()
        compose.onNodeWithTag(ProductTags.ADD_STORE).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.STORE_LINK).performTextInput("https://loja-nova-exemplo.pt/p/9")
        compose.onNodeWithTag(ProductTags.STORE_ADD).performClick()
        compose.waitUntil(5_000) { r.added.isNotEmpty() }
        assertEquals(listOf("https://loja-nova-exemplo.pt/p/9"), r.added)
    }

    @Test
    fun aRefusedStoreLinkKeepsTheSheetOpenWithTheLinkAndTheReason() {
        val r = Recorder().apply { addAnswer = Result.failure(ApiError.Http(409, "Esta loja já está neste produto")) }
        show(r = r)
        compose.onNodeWithTag(ProductTags.ADD_STORE).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.STORE_LINK).performTextInput("https://loja-nova-exemplo.pt/p/9")
        compose.onNodeWithTag(ProductTags.STORE_ADD).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Esta loja já está neste produto")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(ProductTags.STORE_LINK).assert(hasText("https://loja-nova-exemplo.pt/p/9"))
        // Corrected and sent again, from the same sheet.
        r.addAnswer = Result.success(Unit)
        compose.onNodeWithTag(ProductTags.STORE_ADD).performClick()
        compose.waitUntil(5_000) { r.added.size == 2 }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(ProductTags.STORE_LINK)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aSlowStoreLinkSaysTheServerIsSlowAndKeepsTheLink() {
        val r = Recorder().apply { addAnswer = Result.failure(ApiError.Slow()) }
        show(r = r)
        compose.onNodeWithTag(ProductTags.ADD_STORE).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.STORE_LINK).performTextInput("https://loja-nova-exemplo.pt/p/9")
        compose.onNodeWithTag(ProductTags.STORE_ADD).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("O servidor está a demorar — tenta outra vez")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(ProductTags.STORE_LINK).assert(hasText("https://loja-nova-exemplo.pt/p/9"))
    }

    @Test
    fun tappingAPriceTypesItByHand() {
        val r = show()
        compose.onNodeWithTag(OfferTags.price(2)).performScrollTo().performClick()
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("109,99")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitUntil(5_000) { r.manual.isNotEmpty() }
        assertEquals(listOf(2L to 10_999L), r.manual)
    }

    @Test
    fun theTargetCanBeSetAndRemoved() {
        val withTarget = sampleProduct(product = SampleProductCopy.first.copy(targetPriceCents = 9_000))
        val r = show(withTarget)
        text("90,00 €").assertIsDisplayed()
        compose.onNodeWithTag(ProductTags.TARGET).performScrollTo().performClick()
        compose.onNodeWithTag(EuroSheetTags.AMOUNT).performTextReplacement("85")
        compose.onNodeWithTag(EuroSheetTags.SAVE).performClick()
        compose.waitUntil(5_000) { r.targets.isNotEmpty() }
        assertEquals(listOf<Long?>(8_500L), r.targets)
    }

    @Test
    fun notesAreEdited() {
        val r = show()
        compose.onNodeWithTag(ProductTags.NOTES).performScrollTo().performClick()
        compose.onNodeWithTag(ProductTags.NOTES_FIELD).performTextInput("Preto, layout PT")
        compose.onNodeWithTag(ProductTags.NOTES_SAVE).performClick()
        compose.waitUntil(5_000) { r.notes.isNotEmpty() }
        assertEquals(listOf("Preto, layout PT"), r.notes)
    }

    @Test
    fun withoutAConnectionEveryWriteIsDisabledWithTheReason() {
        val r = show(sampleProduct(problem = ApiError.Unreachable().toProblem(), history = HistoryUi.Unavailable))
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        for (t in listOf(ProductTags.ADD_STORE, ProductTags.REFRESH, ProductTags.BOUGHT, ProductTags.GIVE_UP, ProductTags.TARGET, ProductTags.NOTES)) {
            compose.onNodeWithTag(t).performScrollTo().assertIsNotEnabled()
        }
        compose.onNodeWithTag(OfferTags.confirm(5)).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag(OfferTags.reject(5)).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag(OfferTags.price(2)).performScrollTo().assertIsNotEnabled()
        // The copy is still shown.
        text("Outra Loja Exemplo").assertIsDisplayed()
        assertTrue(r.refreshed == 0 && r.bought == 0 && r.manual.isEmpty())
    }

    @Test
    fun withAConnectionTheWritesAreOn() {
        show()
        compose.onNodeWithText("Sem ligação ao servidor").assertDoesNotExist()
        compose.onNodeWithTag(ProductTags.BOUGHT).performScrollTo().assertIsEnabled()
        compose.onNodeWithTag(OfferTags.price(2)).performScrollTo().assertIsEnabled()
    }

    @Test
    fun theHistoryShowsItsMinimumOrNeedsTheServer() {
        show()
        text("Mínimo dos 90 dias: 89,99 €").assertIsDisplayed()
    }

    @Test
    fun withoutAConnectionTheHistoryNeedsTheServer() {
        show(sampleProduct(history = HistoryUi.Unavailable))
        text("O histórico precisa de ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithText("Mínimo dos 90 dias", substring = true).assertDoesNotExist()
    }

    @Test
    fun theSavingTipSaysHowManyWeeksAndHowManyOutings() {
        show()
        text("Ao teu ritmo de poupança, juntas isto em 6 semanas").assertIsDisplayed()
        text("≈ 4,2 × o teu gasto médio numa ida a Supermercado").assertIsDisplayed()
    }

    @Test
    fun withoutSavingsThereIsNoTip() {
        show(sampleProduct(saving = null))
        compose.onNodeWithTag(ProductTags.TIP).assertDoesNotExist()
    }

    @Test
    fun aBoughtProductShowsItsLinkedDebitAndTappingOpensTheMovement() {
        val bought = SampleProductCopy.first.copy(status = ProductStatus.BOUGHT)
        val purchase = PurchaseUi(transactionId = 42, amountCents = 9_800, date = LocalDate.of(2026, 12, 4))
        val r = show(sampleProduct(product = bought, purchase = purchase))
        text("Comprado: 98,00 € a 4 dez").assertIsDisplayed()
        compose.onNodeWithTag(ProductTags.PURCHASE).performClick()
        assertEquals(listOf(42L to YearMonth.of(2026, 12)), r.opened)
        // A product already bought cannot be marked again and has no tip.
        compose.onNodeWithTag(ProductTags.BOUGHT).assertDoesNotExist()
        compose.onNodeWithTag(ProductTags.TIP).assertDoesNotExist()
    }

    @Test
    fun aProductThatIsNoLongerThereSaysSo() {
        compose.setContent {
            WalIntelTheme { ProductScreen(productUi(null, emptyList()), PaddingValues(), ProductActions(), onBack = {}) }
        }
        compose.onNodeWithText("Este produto já não existe.").assertIsDisplayed()
    }
}
