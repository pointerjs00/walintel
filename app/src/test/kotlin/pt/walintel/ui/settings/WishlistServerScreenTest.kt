package pt.walintel.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.core.wishlist.StoreHealthDto
import pt.walintel.data.ServerConfig
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.closeAfterViewModels
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.own
import pt.walintel.ui.theme.WalIntelTheme
import pt.walintel.ui.wishlist.WishlistNotificationTags
import pt.walintel.ui.wishlist.WishlistNotifications
import pt.walintel.update.memorySettings
import pt.walintel.wishlist.WishlistApi
import pt.walintel.wishlist.WishlistJson
import pt.walintel.wishlist.WishlistRepository
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** «Servidor da wishlist»: pairing prefill, the connection test, the stores' health and «Desligar». */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h860dp")
class WishlistServerScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = MockWebServer()
    private lateinit var db: WalIntelDatabase
    private val settings = memorySettings()
    private val store = ViewModelStore()
    private val token = "codigo-de-teste"

    @Volatile private var info = """{"version":"0.6.0","apiVersion":3}"""
    @Volatile private var wishlistAnswer: MockResponse? = null
    private lateinit var viewModel: WishlistServerViewModel

    /** The test server: `/info` is open, everything else wants [token]. */
    private val dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            if (path.endsWith("/info")) return json(200, info)
            if (request.getHeader("Authorization") != "Bearer $token") return json(401, """{"error":"não autorizado"}""")
            return when {
                path.endsWith("/health/stores") -> json(200, HEALTH)
                path.endsWith("/wishlist") -> wishlistAnswer ?: json(200, WISHLIST)
                else -> json(404, """{"error":"não existe"}""")
            }
        }
    }

    @Before
    fun setUp() {
        server.dispatcher = dispatcher
        server.start()
        db = TestDatabase.create()
    }

    @After
    fun tearDown() {
        closeAfterViewModels(db, store)
        server.shutdown()
    }

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun address() = server.url("/").toString().trimEnd('/')

    private var asked = 0
    private var enabled = 0

    private fun open(url: String? = null, token: String? = null, cleartext: Boolean = true, notificationsOff: Boolean = false) {
        val repository = WishlistRepository(WishlistApi(OkHttpClient()), db.wishlistDao(), settings, TestClock)
        viewModel = store.own(WishlistServerViewModel(repository, settings, TestClock))
        viewModel.allowCleartext = cleartext
        val notifications = WishlistNotifications(off = notificationsOff, enable = { enabled++ }, askOnce = { asked++ })
        compose.setContent {
            WalIntelTheme {
                WishlistServerDestination(
                    PaddingValues(), onBack = {}, url = url, token = token, viewModel = viewModel, notifications = notifications,
                )
            }
        }
    }

    @Test
    fun aGoodConnectionAsksForTheNoticesAndTheRowTurnsThemOn() {
        open(url = address(), token = token, notificationsOff = true)
        compose.onNodeWithTag(WishlistNotificationTags.OFF).assertDoesNotExist()
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Ligado · servidor 0.6.0")
        compose.waitUntil(5_000) { asked == 1 }
        compose.onNodeWithText("Avisos desligados — ativar").performScrollTo().performClick()
        assertEquals(1, enabled)
    }

    @Test
    fun withTheNoticesOnThereIsNoRow() {
        open(url = address(), token = token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Ligado · servidor 0.6.0")
        compose.onNodeWithTag(WishlistNotificationTags.OFF).assertDoesNotExist()
    }

    private fun waitForText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun fieldText(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode()
        .config[SemanticsProperties.EditableText].text

    private fun requestedPaths() = generateSequence { server.takeRequest(10, java.util.concurrent.TimeUnit.MILLISECONDS) }
        .map { it.path.orEmpty() }.toList()

    @Test
    fun aPairingLinkFillsTheFieldsAndSavesNothing() {
        open(address(), token)
        compose.waitForIdle()
        assertEquals(address(), fieldText(WishlistServerTags.URL))
        compose.onNodeWithTag(WishlistServerTags.TEST).assertIsEnabled()
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).assertDoesNotExist()
        assertNull(runBlocking { settings.wishlistServer.first() })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun theCodeIsMaskedUntilYouShowIt() {
        open(address(), token)
        compose.waitForIdle()
        assertEquals("•".repeat(token.length), fieldText(WishlistServerTags.TOKEN))
        compose.onNodeWithContentDescription("Mostrar código").performClick()
        compose.waitForIdle()
        assertEquals(token, fieldText(WishlistServerTags.TOKEN))
        compose.onNodeWithContentDescription("Esconder código").assertIsDisplayed()
    }

    @Test
    fun theButtonWaitsForBothFields() {
        open()
        compose.onNodeWithTag(WishlistServerTags.TEST).assertIsNotEnabled()
        compose.onNodeWithTag(WishlistServerTags.URL).performTextReplacement(address())
        compose.onNodeWithTag(WishlistServerTags.TEST).assertIsNotEnabled()
        compose.onNodeWithTag(WishlistServerTags.TOKEN).performTextReplacement(token)
        compose.onNodeWithTag(WishlistServerTags.TEST).assertIsEnabled()
    }

    @Test
    fun aWrongCodeSaysSoAndSavesNothing() {
        open(address(), "codigo-errado")
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Código errado")
        assertNull(runBlocking { settings.wishlistServer.first() })
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).assertDoesNotExist()
    }

    @Test
    fun anUnreachableServerSaysSo() {
        val dead = address()
        server.shutdown()
        open(dead, token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Sem ligação ao servidor")
        assertNull(runBlocking { settings.wishlistServer.first() })
    }

    @Test
    fun aPassingTestSavesSyncsAndShowsTheStoresHealth() {
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Ligado · servidor 0.6.0")
        waitForText("PCDiga · 41 de 42 leituras")
        compose.onNodeWithText("Loja Exemplo · 10 de 10 leituras").assertIsDisplayed()
        compose.onNodeWithText("A falhar desde 3 dez").assertIsDisplayed()
        assertEquals(ServerConfig(address(), token), runBlocking { settings.wishlistServer.first() })
        // The test (/info, /wishlist), the sync (/wishlist) and the health.
        val paths = requestedPaths()
        assertEquals(2, paths.count { it.endsWith("/api/v1/wishlist") })
        assertTrue(paths.any { it.endsWith("/api/v1/health/stores") })
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).assertIsDisplayed()
    }

    @Test
    fun onlyHttpsAddressesAreValid() {
        assertEquals("https://walintel.exemplo.ts.net", normalizeAddress(" walintel.exemplo.ts.net/ "))
        assertEquals("https://walintel.exemplo.ts.net:8443", normalizeAddress("https://walintel.exemplo.ts.net:8443/"))
        assertNull(normalizeAddress("http://192.168.1.5:8787"))
        assertNull(normalizeAddress("ftp://walintel.exemplo.ts.net"))
        assertNull(normalizeAddress("https://"))
        assertNull(normalizeAddress("   "))
        assertNull(normalizeAddress("walintel exemplo.ts.net"))
        assertNull(normalizeAddress("https://walintel .exemplo.ts.net"))
        assertEquals("http://localhost:8787", normalizeAddress("http://localhost:8787", allowCleartext = true))
    }

    @Test
    fun anHttpAddressIsRefusedAndNothingIsSentOrSaved() {
        open("http://walintel.exemplo.ts.net", token, cleartext = false)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("O endereço tem de começar por https://")
        assertNull(runBlocking { settings.wishlistServer.first() })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aBareHttpsIsRefused() {
        open("https://", token, cleartext = false)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("O endereço tem de começar por https://")
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aServerWithANewerApiAsksToUpdateTheApp() {
        info = """{"version":"1.0.0","apiVersion":4}"""
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Versão do servidor incompatível — atualiza a app")
        assertNull(runBlocking { settings.wishlistServer.first() })
    }

    @Test
    fun aServerWithAnOlderApiAsksToUpdateTheServer() {
        info = """{"version":"0.1.0","apiVersion":0}"""
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Versão do servidor incompatível — atualiza o servidor")
        assertNull(runBlocking { settings.wishlistServer.first() })
    }

    @Test
    fun theServersOwnErrorTextIsShown() {
        wishlistAnswer = json(500, """{"error":"O servidor está ocupado"}""")
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("O servidor está ocupado")
        assertNull(runBlocking { settings.wishlistServer.first() })
    }

    @Test
    fun aRestartedCompositionDoesNotUndoTheEdits() {
        open(address(), token)
        compose.waitForIdle()
        compose.onNodeWithTag(WishlistServerTags.URL).performTextReplacement("https://outro.exemplo.ts.net")
        viewModel.prefill(address(), token)
        compose.waitForIdle()
        assertEquals("https://outro.exemplo.ts.net", fieldText(WishlistServerTags.URL))
    }

    @Test
    fun aRestartedCompositionKeepsTheConnectedState() {
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Ligado · servidor 0.6.0")
        viewModel.prefill(address(), token)
        compose.waitForIdle()
        compose.onNodeWithText("Ligado · servidor 0.6.0").assertIsDisplayed()
    }

    @Test
    fun theLinkDoesNotComeBackAfterDisconnecting() {
        open(address(), token)
        compose.onNodeWithTag(WishlistServerTags.TEST).performClick()
        waitForText("Ligado · servidor 0.6.0")
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).performClick()
        compose.waitUntil(5_000) { fieldText(WishlistServerTags.URL).isEmpty() }
        viewModel.prefill(address(), token)
        compose.waitForIdle()
        assertEquals("", fieldText(WishlistServerTags.URL))
        assertNull(runBlocking { settings.wishlistServer.first() })
    }

    @Test
    fun aLinkWithTheSavedValuesChangesNothing() {
        runBlocking { settings.setWishlistServer(ServerConfig(address(), token)) }
        open(address(), token)
        waitForText("PCDiga · 41 de 42 leituras")
        assertEquals(address(), fieldText(WishlistServerTags.URL))
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).assertIsDisplayed()
    }

    @Test
    fun theReminderSwitchSavesTheSetting() {
        runBlocking { settings.setWishlistServer(ServerConfig(address(), token)) }
        open()
        waitForText("PCDiga · 41 de 42 leituras")
        compose.onNodeWithText("Lembrar preços por confirmar").performScrollTo().assertIsDisplayed()
        assertTrue(runBlocking { settings.wishlistPhoneReminder.first() })
        compose.onNodeWithTag(WishlistServerTags.REMINDER).performScrollTo().performClick()
        compose.waitUntil(5_000) { !runBlocking { settings.wishlistPhoneReminder.first() } }
        compose.onNodeWithTag(WishlistServerTags.REMINDER).performClick()
        compose.waitUntil(5_000) { runBlocking { settings.wishlistPhoneReminder.first() } }
    }

    @Test
    fun whileTestingTheFieldsAreReadOnlyAndAProgressShows() {
        compose.setContent {
            WalIntelTheme {
                WishlistServerScreen(
                    state = connectedServerState().copy(testing = true),
                    contentPadding = PaddingValues(),
                    onBack = {}, onUrl = {}, onToken = {}, onTest = {}, onDisconnect = {},
                )
            }
        }
        compose.onNodeWithTag(WishlistServerTags.PROGRESS).assertIsDisplayed()
        compose.onNodeWithTag(WishlistServerTags.TEST).assertIsNotEnabled()
        compose.onNodeWithTag(WishlistServerTags.URL).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
    }

    @Test
    fun disconnectingForgetsTheServerAndTheCopy() {
        runBlocking {
            settings.setWishlistServer(ServerConfig(address(), token))
            settings.setWishlistEventCursor(9)
        }
        open()
        waitForText("PCDiga · 41 de 42 leituras")
        assertEquals(address(), fieldText(WishlistServerTags.URL))
        runBlocking {
            WishlistRepository(WishlistApi(OkHttpClient()), db.wishlistDao(), settings, TestClock).sync()
            assertEquals(1, db.wishlistDao().observeProducts().first().size)
        }

        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).performClick()
        compose.waitUntil(5_000) { runBlocking { settings.wishlistServer.first() } == null }
        compose.waitUntil(5_000) { fieldText(WishlistServerTags.URL).isEmpty() }
        assertTrue(runBlocking { db.wishlistDao().observeProducts().first() }.isEmpty())
        assertNull(runBlocking { settings.wishlistEventCursor.first() })
        assertNull(runBlocking { settings.wishlistSyncedAt.first() })
        assertFalse(compose.onAllNodes(hasText("PCDiga · 41 de 42 leituras")).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag(WishlistServerTags.DISCONNECT).assertDoesNotExist()
    }

    @Test
    fun theStoreRowsFollowTheBriefsTexts() {
        compose.setContent {
            WalIntelTheme {
                WishlistServerScreen(
                    state = connectedServerState(),
                    contentPadding = PaddingValues(),
                    onBack = {}, onUrl = {}, onToken = {}, onTest = {}, onDisconnect = {},
                )
            }
        }
        compose.onNodeWithText("PCDiga · 41 de 42 leituras").assertIsDisplayed()
        compose.onNodeWithText("A falhar desde 3 dez").assertIsDisplayed()
        compose.onNodeWithText("Ligado · servidor 0.6.0").assertIsDisplayed()
    }

    private companion object {
        val HEALTH = WishlistJson.encodeToString(
            listOf(
                StoreHealthDto("PCDiga", 42, 41, Instant.parse("2026-12-03T10:00:00Z").toEpochMilli()),
                StoreHealthDto("Loja Exemplo", 10, 10, null),
            ),
        )
        const val WISHLIST = """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0}],
            "products":[{"id":1,"listId":1,"name":"Teclado Exemplo K1","brand":null,"ean":null,"mpn":null,"imageUrl":null,
            "notes":null,"priority":0,"targetPriceCents":null,"status":"WANT","statusChangedAt":1,"createdAt":1,"discovery":"DONE"}],
            "offers":[]}"""
    }
}
