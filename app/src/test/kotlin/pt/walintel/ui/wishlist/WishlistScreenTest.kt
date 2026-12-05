package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.theme.WalPalette
import pt.walintel.wishlist.ApiError
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Wishlist tab and a list's grid: states, the lists' menu and the sheets they open. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h860dp")
class WishlistScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private class Recorder {
        val created = mutableListOf<Triple<String, String, Int>>()
        val updated = mutableListOf<List<Any>>()
        val deleted = mutableListOf<Long>()
        var refreshed = 0
        var serverSettings = 0
        val handled = mutableListOf<Unit>()
        val opened = mutableListOf<Long>()
        val products = mutableListOf<Long>()
        val phoneReads = mutableListOf<List<Long>>()
        var known = mapOf<String, SharedLink>()

        val actions = WishlistActions(
            refresh = { refreshed++ },
            sharedLink = { known[it] },
            createList = { n, i, c -> created += Triple(n, i, c) },
            updateList = { id, n, i, c -> updated += listOf(id, n, i, c) },
            deleteList = { id, _ -> deleted += id },
        )

        fun navigation(pending: String? = null) = WishlistNavigation(
            openList = { opened += it },
            openProduct = { products += it },
            openServerSettings = { serverSettings++ },
            openPhoneRead = { phoneReads += it },
            pendingAdd = { pending },
            onPendingAddHandled = { handled += Unit },
        )
    }

    private fun show(state: WishlistUiState, r: Recorder = Recorder(), pending: String? = null): Recorder {
        compose.setContent {
            WalIntelTheme {
                WishlistScreen(state, PaddingValues(), r.actions, r.navigation(pending))
            }
        }
        return r
    }

    private fun showList(state: WishlistUiState, listId: Long, r: Recorder = Recorder()): Recorder {
        compose.setContent {
            WalIntelTheme {
                WishlistListScreen(state, listId, PaddingValues(), r.actions, r.navigation())
            }
        }
        return r
    }

    private fun fieldText(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode()
        .config[SemanticsProperties.EditableText].text

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(5_000) { condition() }

    private fun waitForText(text: String) =
        waitFor { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun withoutAServerItSaysHowToSetOneUp() {
        val r = show(NoServer)
        compose.onNodeWithText("Configura o servidor da wishlist").assertIsDisplayed()
        compose.onNodeWithText("A wishlist usa um servidor teu", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(WishlistTags.ADD).assertDoesNotExist()
        compose.onNodeWithTag(WishlistTags.SERVER_SETTINGS).performClick()
        assertEquals(1, r.serverSettings)
    }

    @Test
    fun theListsShowTheirProductsAndTheirTotal() {
        show(SampleWishlist)
        compose.onNodeWithText("Computador").assertIsDisplayed()
        compose.onNodeWithText("2 produtos · 189,98 €").assertIsDisplayed()
        compose.onNodeWithText("Casa").assertIsDisplayed()
        // No wanted product of «Casa» has a price: just the count.
        compose.onNodeWithText("1 produto").assertIsDisplayed()
        compose.onNodeWithText("Atualizado há 5 min").assertIsDisplayed()
    }

    @Test
    fun tappingAListOpensIt() {
        val r = show(SampleWishlist)
        compose.onNodeWithTag(WishlistTags.LIST + 2).performClick()
        assertEquals(listOf(2L), r.opened)
    }

    @Test
    fun anUnreachableServerKeepsTheCopyAndOffersToTryAgain() {
        val r = show(SampleWishlist.copy(problem = ApiError.Unreachable().toProblem()))
        compose.onNodeWithText("Computador").assertIsDisplayed()
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithText("Tentar outra vez").performClick()
        assertEquals(1, r.refreshed)
    }

    @Test
    fun withoutAConnectionEveryWriteIsDisabled() {
        val r = show(SampleWishlist.copy(problem = ApiError.Unreachable().toProblem()))
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithTag(WishlistTags.ADD).assertIsNotEnabled()
        compose.onNodeWithTag(WishlistTags.NEW_LIST).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Opções de Computador").performClick()
        compose.onNodeWithText("Renomear").assertIsNotEnabled()
        compose.onNodeWithText("Apagar").assertIsNotEnabled()
        assertTrue(r.created.isEmpty() && r.deleted.isEmpty())
    }

    @Test
    fun withoutAConnectionTheEmptyStateCannotMakeAList() {
        show(SampleWishlist.copy(lists = emptyList(), problem = ApiError.Unreachable().toProblem()))
        compose.onNodeWithTag(WishlistTags.NEW_LIST).assertIsNotEnabled()
    }

    @Test
    fun withoutAConnectionAListCannotBeAddedToOrChanged() {
        showList(SampleWishlist.copy(problem = ApiError.Unreachable().toProblem()), 1)
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithTag(ListTags.ADD).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Opções de Computador").performClick()
        compose.onNodeWithText("Renomear").assertIsNotEnabled()
        compose.onNodeWithText("Apagar").assertIsNotEnabled()
    }

    @Test
    fun aLinkSharedWhileOfflineOpensTheSheetSayingSoAtOnce() {
        val r = show(SampleWishlist.copy(problem = ApiError.Unreachable().toProblem()), pending = "https://loja-exemplo.pt/p/1")
        waitFor { r.handled.isNotEmpty() }
        assertEquals("https://loja-exemplo.pt/p/1", fieldText(AddSheetTags.LINK))
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsNotEnabled()
        // The banner and the sheet both say it; the sheet offers to try again too.
        assertTrue(compose.onAllNodes(hasText("Sem ligação ao servidor")).fetchSemanticsNodes().size >= 2)
        assertTrue(compose.onAllNodes(hasText("Tentar outra vez")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aWrongCodeIsSaidToo() {
        show(SampleWishlist.copy(problem = ApiError.Unauthorized().toProblem()))
        compose.onNodeWithText("Código errado").assertIsDisplayed()
    }

    @Test
    fun aServerAnswerShowsInASnackbarOnce() {
        var shown = 0
        val r = Recorder()
        compose.setContent {
            WalIntelTheme {
                WishlistScreen(
                    SampleWishlist.copy(notice = ApiError.Http(409, "Já existe uma lista com esse nome").toProblem()),
                    PaddingValues(),
                    WishlistActions(noticeShown = { shown++ }),
                    r.navigation(),
                )
            }
        }
        compose.onNodeWithText("Já existe uma lista com esse nome").assertIsDisplayed()
        waitFor { shown == 1 }
    }

    @Test
    fun aNewListTakesANameAnIconAndAColour() {
        val r = show(SampleWishlist)
        compose.onNodeWithTag(WishlistTags.NEW_LIST).performClick()
        compose.onNodeWithText("Nome").performTextReplacement("Escritório")
        compose.onNodeWithContentDescription("Cor 3").performClick()
        compose.onNodeWithContentDescription("shopping bag").performClick()
        compose.onNodeWithText("Gravar").performClick()
        waitFor { r.created.isNotEmpty() }
        val (name, icon, color) = r.created.single()
        assertEquals("Escritório", name)
        assertEquals("shopping_bag", icon)
        assertEquals(WalPalette.CategoryColors[2].toArgb(), color)
    }

    @Test
    fun aNewListNeedsAName() {
        val r = show(SampleWishlist)
        compose.onNodeWithTag(WishlistTags.NEW_LIST).performClick()
        compose.onNodeWithText("Gravar").performClick()
        compose.onNodeWithText("Dá um nome à lista.").assertIsDisplayed()
        assertTrue(r.created.isEmpty())
    }

    @Test
    fun theMenuRenamesAList() {
        val r = show(SampleWishlist)
        compose.onNodeWithContentDescription("Opções de Computador").performClick()
        compose.onNodeWithText("Renomear").performClick()
        compose.onNodeWithText("Nome").performTextReplacement("Portátil")
        compose.onNodeWithText("Gravar").performClick()
        waitFor { r.updated.isNotEmpty() }
        val saved = r.updated.single()
        assertEquals(1L, saved[0])
        assertEquals("Portátil", saved[1])
        // The icon and colour it had stay.
        assertEquals("sports_esports", saved[2])
        assertEquals(WalPalette.CategoryColors[4].toArgb(), saved[3])
    }

    @Test
    fun deletingAListAsksFirstAndSaysHowManyProductsGoWithIt() {
        val r = show(SampleWishlist)
        compose.onNodeWithContentDescription("Opções de Computador").performClick()
        compose.onNodeWithText("Apagar").performClick()
        compose.onNodeWithText("Apagar Computador?").assertIsDisplayed()
        compose.onNodeWithText("A lista tem 2 produtos, que também serão apagados.").assertIsDisplayed()
        assertTrue(r.deleted.isEmpty())
        compose.onNodeWithText("Cancelar").performClick()
        compose.waitForIdle()
        assertTrue(r.deleted.isEmpty())

        compose.onNodeWithContentDescription("Opções de Computador").performClick()
        compose.onNodeWithText("Apagar").performClick()
        waitFor { compose.onAllNodes(hasText("Apagar")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Apagar").performClick()
        assertEquals(listOf(1L), r.deleted)
    }

    @Test
    fun aSharedLinkOpensTheAddSheetOnceTheCopyIsLoaded() {
        val r = show(SampleWishlist, pending = "https://loja-exemplo.pt/p/1")
        waitFor { r.handled.isNotEmpty() }
        assertEquals("https://loja-exemplo.pt/p/1", fieldText(AddSheetTags.LINK))
        compose.onNodeWithText("Adicionar produto").assertIsDisplayed()
    }

    @Test
    fun aSharedLinkOfAnExistingOfferOpensTheUpdateScreenInsteadOfTheSheet() {
        val r = Recorder().apply { known = mapOf("https://loja-exemplo.pt/p/1" to SharedLink.PhoneRead(1L)) }
        show(SampleWishlist, r, pending = "https://loja-exemplo.pt/p/1")
        waitFor { r.handled.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(listOf(listOf(1L)), r.phoneReads)
        assertTrue(r.products.isEmpty())
        compose.onNodeWithText("Adicionar produto").assertDoesNotExist()
    }

    /** An offer the server reads well is not turned into a phone one: the link opens its product. */
    @Test
    fun aSharedLinkOfAHealthyOfferOpensItsProduct() {
        val r = Recorder().apply { known = mapOf("https://loja-exemplo.pt/p/1" to SharedLink.Product(7L)) }
        show(SampleWishlist, r, pending = "https://loja-exemplo.pt/p/1")
        waitFor { r.handled.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(listOf(7L), r.products)
        assertTrue(r.phoneReads.isEmpty())
        compose.onNodeWithText("Adicionar produto").assertDoesNotExist()
    }

    @Test
    fun aSharedLinkOfANewProductStillOpensTheAddSheet() {
        val r = show(SampleWishlist, pending = "https://loja-exemplo.pt/p/novo")
        waitFor { r.handled.isNotEmpty() }
        assertEquals("https://loja-exemplo.pt/p/novo", fieldText(AddSheetTags.LINK))
        assertTrue(r.phoneReads.isEmpty())
    }

    @Test
    fun theNoticeCountsThePricesToConfirmAndOpensTheUpdateScreenWithThem() {
        val r = show(SampleWishlist.copy(phoneDueIds = listOf(3L, 5L)))
        compose.onNodeWithText("2 preços por confirmar").assertIsDisplayed()
        compose.onNodeWithTag(WishlistTags.PHONE_UPDATE).performClick()
        assertEquals(listOf(listOf(3L, 5L)), r.phoneReads)
    }

    @Test
    fun theNoticeSaysOnePriceInTheSingular() {
        show(SampleWishlist.copy(phoneDueIds = listOf(3L)))
        compose.onNodeWithText("1 preço por confirmar").assertIsDisplayed()
    }

    @Test
    fun withNothingToConfirmThereIsNoNotice() {
        show(SampleWishlist)
        compose.onNodeWithTag(WishlistTags.PHONE_DUE).assertDoesNotExist()
    }

    @Test
    fun aSharedLinkWithoutAServerIsDroppedAndTheSetupStateStays() {
        val r = show(NoServer, pending = "https://loja-exemplo.pt/p/1")
        waitFor { r.handled.isNotEmpty() }
        compose.onNodeWithText("Adicionar produto").assertDoesNotExist()
        compose.onNodeWithText("Configura o servidor da wishlist").assertIsDisplayed()
    }

    @Test
    fun theListShowsEachProductWithItsLowestPriceAndStore() {
        showList(SampleWishlist, 1)
        compose.onNodeWithText("Computador").assertIsDisplayed()
        compose.onNodeWithText("Teclado Exemplo K1").assertIsDisplayed()
        compose.onNodeWithText("129,99 €").assertIsDisplayed()
        // The store of each of the two products.
        assertEquals(2, compose.onAllNodes(hasText("Loja Exemplo")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Rato Exemplo M2").assertIsDisplayed()
        compose.onNodeWithText("59,99 €").assertIsDisplayed()
    }

    @Test
    fun theArrowShowsOnlyWhereThePriceFell() {
        showList(SampleWishlist, 1)
        // Only the keyboard fell (139,99 € → 129,99 €).
        assertEquals(1, compose.onAllNodes(hasContentDescription("Baixou de preço")).fetchSemanticsNodes().size)
    }

    @Test
    fun aProductWithoutAPriceSaysSo() {
        showList(SampleWishlist, 2)
        compose.onNodeWithText("Candeeiro Exemplo").assertIsDisplayed()
        compose.onNodeWithText("Sem preço").assertIsDisplayed()
    }

    @Test
    fun tappingAProductOpensIt() {
        val r = showList(SampleWishlist, 1)
        compose.onNodeWithTag(ListTags.PRODUCT + 2).performClick()
        assertEquals(listOf(2L), r.products)
    }

    @Test
    fun aListWithoutProductsInvitesToAddOne() {
        val empty = buildWishlistUi(SampleCopy.copy(products = emptyList(), offers = emptyList()), Now)
        showList(empty, 1)
        compose.onNodeWithText("Ainda não há produtos").assertIsDisplayed()
        compose.onNodeWithTag(ListTags.ADD).assertIsDisplayed()
    }

    @Test
    fun addingFromAListAddsToThatList() {
        var addedTo: Pair<Long?, String>? = null
        compose.setContent {
            WalIntelTheme {
                WishlistListScreen(
                    SampleWishlist, 2, PaddingValues(),
                    WishlistActions(addProduct = { id, url ->
                        addedTo = id to url
                        Result.success(Unit)
                    }),
                    Recorder().navigation(),
                )
            }
        }
        compose.onNodeWithTag(ListTags.ADD).performClick()
        compose.onNodeWithTag(AddSheetTags.LINK).performTextReplacement("https://loja-exemplo.pt/p/9")
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitFor { addedTo != null }
        assertEquals(2L to "https://loja-exemplo.pt/p/9", addedTo)
    }

    @Test
    fun withTheNoticesOffTheTabOffersToTurnThemOn() {
        var enabled = 0
        compose.setContent {
            WalIntelTheme {
                WishlistScreen(
                    SampleWishlist, PaddingValues(), WishlistActions(), Recorder().navigation(),
                    notifications = WishlistNotifications(off = true, enable = { enabled++ }),
                )
            }
        }
        compose.onNodeWithText("Avisos desligados — ativar").assertIsDisplayed().performClick()
        assertEquals(1, enabled)
    }

    @Test
    fun withTheNoticesOnThereIsNoRow() {
        show(SampleWishlist)
        compose.onNodeWithTag(WishlistNotificationTags.OFF).assertDoesNotExist()
    }

    @Test
    fun theFirstProductAddedAsksForTheNotices() {
        var asked = 0
        compose.setContent {
            WalIntelTheme {
                WishlistScreen(
                    SampleWishlist, PaddingValues(), WishlistActions(), Recorder().navigation(),
                    notifications = WishlistNotifications(askOnce = { asked++ }),
                )
            }
        }
        compose.onNodeWithTag(WishlistTags.ADD).performClick()
        compose.onNodeWithTag(AddSheetTags.LINK).performTextReplacement("https://loja-exemplo.pt/p/9")
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitFor { asked == 1 }
    }

    @Test
    fun aSlowSearchSaysTheServerIsSlow() {
        compose.setContent {
            WalIntelTheme {
                WishlistScreen(
                    SampleWishlist, PaddingValues(), WishlistActions(search = { Result.failure(ApiError.Slow()) }), Recorder().navigation(),
                )
            }
        }
        compose.onNodeWithTag(WishlistTags.ADD).performClick()
        compose.onNodeWithText("Pesquisar por nome").performClick()
        compose.onNodeWithTag(AddSheetTags.QUERY).performTextReplacement("teclado")
        waitFor { compose.onAllNodes(hasText("O servidor está a demorar — tenta outra vez")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aListThatIsGoneGoesBack() {
        var backs = 0
        compose.setContent {
            WalIntelTheme {
                WishlistListScreen(SampleWishlist, 99, PaddingValues(), WishlistActions(), WishlistNavigation(onBack = { backs++ }))
            }
        }
        waitFor { backs == 1 }
    }
}
