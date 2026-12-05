package pt.walintel.ui.wishlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.wishlist.SearchResultDto
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.wishlist.ApiError
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** «Adicionar»: a pasted link or the clipboard's, a search by name, and the server being away. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h860dp")
class AddSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val added = mutableListOf<Pair<Long?, String>>()
    private val searches = mutableListOf<String>()
    private var dismissed = 0
    private var addedCallbacks = 0

    private fun show(
        lists: List<ListCard> = SampleWishlist.lists,
        initialUrl: String? = null,
        clipboardUrl: String? = null,
        search: suspend (String) -> Result<List<SearchResultDto>> = { Result.success(emptyList()) },
        add: suspend (Long?, String) -> Result<Unit> = { _, _ -> Result.success(Unit) },
        problem: WishlistProblem? = null,
        onRetryConnection: () -> Unit = {},
    ) = compose.setContent {
        WalIntelTheme {
            AddSheet(
                lists = lists,
                initialListId = lists.firstOrNull()?.id,
                initialUrl = initialUrl,
                clipboardUrl = clipboardUrl,
                onSearch = {
                    searches += it
                    search(it)
                },
                onAdd = { id, url ->
                    added += id to url
                    add(id, url)
                },
                onAdded = { addedCallbacks++ },
                onDismiss = { dismissed++ },
                problem = problem,
                onRetryConnection = onRetryConnection,
            )
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(5_000) { condition() }

    private fun waitForText(text: String) =
        waitFor { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun fieldText(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode()
        .config[SemanticsProperties.EditableText].text

    private val keyboards = listOf(
        SearchResultDto("Teclado Exemplo K1", null, 12_999, "https://loja-exemplo.pt/p/1"),
        SearchResultDto("Teclado Exemplo K2", null, null, "https://loja-exemplo.pt/p/2"),
    )

    @Test
    fun aLinkInTheClipboardIsSuggestedAndFillsTheField() {
        show(clipboardUrl = "https://loja-exemplo.pt/p/1")
        compose.onNodeWithText("Usar o link copiado").assertIsDisplayed()
        compose.onNodeWithText("https://loja-exemplo.pt/p/1").assertIsDisplayed()
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsNotEnabled()
        compose.onNodeWithTag(AddSheetTags.SUGGESTION).performClick()
        assertEquals("https://loja-exemplo.pt/p/1", fieldText(AddSheetTags.LINK))
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsEnabled()
        compose.onNodeWithTag(AddSheetTags.SUGGESTION).assertDoesNotExist()
    }

    @Test
    fun withoutALinkInTheClipboardThereIsNoSuggestion() {
        show(clipboardUrl = null)
        compose.onNodeWithTag(AddSheetTags.SUGGESTION).assertDoesNotExist()
    }

    @Test
    fun aSharedLinkStartsInTheField() {
        show(initialUrl = "https://loja-exemplo.pt/p/1")
        assertEquals("https://loja-exemplo.pt/p/1", fieldText(AddSheetTags.LINK))
    }

    @Test
    fun addingALinkAddsItToTheChosenListAndCloses() {
        show()
        compose.onNodeWithTag(AddSheetTags.LINK).performTextReplacement("Vê isto https://loja-exemplo.pt/p/1 !")
        compose.onNodeWithText("Casa").performClick()
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitFor { dismissed == 1 }
        assertEquals(listOf<Pair<Long?, String>>(2L to "https://loja-exemplo.pt/p/1"), added)
        assertEquals(1, addedCallbacks)
    }

    @Test
    fun theButtonNeedsALink() {
        show()
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsNotEnabled()
        compose.onNodeWithTag(AddSheetTags.LINK).performTextReplacement("teclado")
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsNotEnabled()
    }

    @Test
    fun searchingByNameShowsTheResultsAndPickingOneAddsItsLink() {
        show(search = { Result.success(keyboards) })
        compose.onNodeWithText("Pesquisar por nome").performClick()
        compose.onNodeWithTag(AddSheetTags.QUERY).performTextReplacement("teclado")
        waitForText("Teclado Exemplo K1")
        assertEquals(listOf("teclado"), searches)
        compose.onNodeWithText("129,99 €").assertIsDisplayed()
        compose.onNodeWithText("Teclado Exemplo K1").performClick()
        waitFor { dismissed == 1 }
        assertEquals(listOf<Pair<Long?, String>>(1L to "https://loja-exemplo.pt/p/1"), added)
    }

    @Test
    fun aShortQueryDoesNotSearch() {
        show(search = { Result.success(keyboards) })
        compose.onNodeWithText("Pesquisar por nome").performClick()
        compose.onNodeWithTag(AddSheetTags.QUERY).performTextReplacement("te")
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue(searches.isEmpty())
    }

    @Test
    fun noResultsSaysSo() {
        show(search = { Result.success(emptyList()) })
        compose.onNodeWithText("Pesquisar por nome").performClick()
        compose.onNodeWithTag(AddSheetTags.QUERY).performTextReplacement("zzzzz")
        waitForText("Sem resultados")
    }

    @Test
    fun withoutAConnectionTheSearchSaysSoAndTriesAgain() {
        var answer: Result<List<SearchResultDto>> = Result.failure(ApiError.Unreachable())
        show(search = { answer })
        compose.onNodeWithText("Pesquisar por nome").performClick()
        compose.onNodeWithTag(AddSheetTags.QUERY).performTextReplacement("teclado")
        waitForText("Sem ligação ao servidor")
        compose.onNodeWithText("Tentar outra vez").assertIsDisplayed()

        answer = Result.success(keyboards)
        compose.onNodeWithText("Tentar outra vez").performClick()
        waitForText("Teclado Exemplo K1")
        assertEquals(2, searches.size)
        compose.onNodeWithText("Sem ligação ao servidor").assertDoesNotExist()
    }

    @Test
    fun withoutAConnectionAddingSaysSoAndTriesAgain() {
        var answer: Result<Unit> = Result.failure(ApiError.Unreachable())
        show(initialUrl = "https://loja-exemplo.pt/p/1", add = { _, _ -> answer })
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitForText("Sem ligação ao servidor")
        assertEquals(0, dismissed)

        answer = Result.success(Unit)
        compose.onNodeWithText("Tentar outra vez").performClick()
        waitFor { dismissed == 1 }
        assertEquals(2, added.size)
    }

    @Test
    fun aServerAnswerIsShownAsItCame() {
        show(
            initialUrl = "https://loja-exemplo.pt/p/1",
            add = { _, _ -> Result.failure(ApiError.Http(409, "Esse link já está na lista")) },
        )
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitForText("Esse link já está na lista")
        compose.onNodeWithText("Tentar outra vez").assertDoesNotExist()
    }

    @Test
    fun withoutListsTheLinkIsKeptAndAddedWithNoListForTheFirstOneToBeMade() {
        show(lists = emptyList(), initialUrl = "https://loja-exemplo.pt/p/1")
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsEnabled()
        compose.onNodeWithTag(AddSheetTags.ADD).performClick()
        waitFor { dismissed == 1 }
        assertEquals(listOf<Pair<Long?, String>>(null to "https://loja-exemplo.pt/p/1"), added)
    }

    @Test
    fun withoutAConnectionTheSheetSaysSoAtOnceAndAddsNothing() {
        var retried = 0
        show(
            initialUrl = "https://loja-exemplo.pt/p/1",
            problem = WishlistProblem(WishlistProblem.Kind.UNREACHABLE),
            onRetryConnection = { retried++ },
        )
        compose.onNodeWithText("Sem ligação ao servidor").assertIsDisplayed()
        compose.onNodeWithTag(AddSheetTags.ADD).assertIsNotEnabled()
        compose.onNodeWithText("Tentar outra vez").performClick()
        assertEquals(1, retried)
        assertTrue(added.isEmpty())
    }

    @Test
    fun aNewSharedLinkReplacesTheOneInTheField() {
        var url by androidx.compose.runtime.mutableStateOf("https://loja-exemplo.pt/p/1")
        compose.setContent {
            WalIntelTheme {
                AddSheet(
                    lists = SampleWishlist.lists,
                    initialListId = 1,
                    initialUrl = url,
                    clipboardUrl = null,
                    onSearch = { Result.success(emptyList()) },
                    onAdd = { _, _ -> Result.success(Unit) },
                    onAdded = {},
                    onDismiss = {},
                )
            }
        }
        assertEquals("https://loja-exemplo.pt/p/1", fieldText(AddSheetTags.LINK))
        url = "https://loja-exemplo.pt/p/2"
        compose.waitForIdle()
        assertEquals("https://loja-exemplo.pt/p/2", fieldText(AddSheetTags.LINK))
    }
}
