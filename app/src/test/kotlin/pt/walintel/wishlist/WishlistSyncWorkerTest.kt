package pt.walintel.wishlist

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.walintel.data.ServerConfig
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestClock
import pt.walintel.data.TestDatabase
import pt.walintel.data.db.WalIntelDatabase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WishlistSyncWorkerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = MockWebServer()
    private lateinit var db: WalIntelDatabase
    private lateinit var settings: SettingsRepository
    private var events = "[]"
    private var eventsCode = 200

    /** When set, /events serves these ids as the real server does: after `since`, oldest first, at most 500. */
    private var served: LongRange? = null
    private var wishlistCode = 200
    private var wishlistBody = WISHLIST
    private val requests = mutableListOf<RecordedRequest>()

    @Before
    fun setUp() {
        db = TestDatabase.create()
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = settingsScope) { File(tmp.root, "settings.preferences_pb") },
        )
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.path.orEmpty()
                return when {
                    path.contains("/events") -> json(eventsCode, served?.let { page(it, path) } ?: events)
                    path.contains("/wishlist") -> json(wishlistCode, wishlistBody)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        runBlocking { settingsScope.coroutineContext.job.cancelAndJoin() }
        db.close()
        server.shutdown()
    }

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun configure() = runBlocking {
        settings.setWishlistServer(ServerConfig(server.url("/").toString().trimEnd('/'), "codigo-exemplo"))
    }

    private fun run(): ListenableWorker.Result = runBlocking {
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        val repository = WishlistRepository(WishlistApi(client), db.wishlistDao(), settings, TestClock)
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                WishlistSyncWorker(appContext, workerParameters, repository, settings, WishlistNotifier(app), TestClock, PurchaseLinker(db, TestClock))
        }
        TestListenableWorkerBuilder<WishlistSyncWorker>(app).setWorkerFactory(factory).build().doWork()
    }

    private fun cursor() = runBlocking { settings.wishlistEventCursor.first() }
    private fun posted(): List<Notification> = shadowOf(notifications).allNotifications
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun event(
        id: Long,
        type: String,
        productId: Long? = 1,
        store: String? = "Loja Exemplo",
        price: Long? = 4990,
        at: Long = 1_764_586_800_000,
    ) = """{"id":$id,"at":$at,"type":"$type","productId":${productId ?: "null"},"offerId":null,
        "store":${store?.let { "\"$it\"" } ?: "null"},"priceCents":${price ?: "null"}}"""

    private fun page(ids: LongRange, path: String): String {
        val since = Regex("since=(\\d+)").find(path)?.groupValues?.get(1)?.toLong() ?: 0L
        return ids.filter { it > since }.take(500).joinToString(",", "[", "]") { event(it, "PRICE_DROP") }
    }

    @Test
    fun firstSyncPagesThroughAllOldEventsAndNotifiesNothing() {
        configure()
        served = 1L..1200L
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(posted().isEmpty())
        assertEquals(1200L, cursor())
    }

    @Test
    fun withACursorEveryPageNotifiesAndTheCursorEndsAtTheLast() {
        configure()
        runBlocking { settings.setWishlistEventCursor(10) }
        served = 1L..1210L
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(1200, posted().size)
        assertEquals(1210L, cursor())
    }

    @Test
    fun firstSyncWithoutEventsStoresZero() {
        configure()
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(0L, cursor())
    }

    @Test
    fun withoutAServerItDoesNothing() {
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(0, server.requestCount)
        assertNull(cursor())
    }

    @Test
    fun firstSyncWithManyOldEventsNotifiesNothingAndJumpsTheCursor() {
        configure()
        events = (1..50).joinToString(",", "[", "]") { event(it.toLong(), "PRICE_DROP") }
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(posted().isEmpty())
        assertEquals(50L, cursor())
    }

    @Test
    fun newEventsNotifyWithTheExactTextsAndAdvanceTheCursor() {
        configure()
        runBlocking { settings.setWishlistEventCursor(10) }
        events = "[" + event(11, "PRICE_DROP") + "," + event(12, "BACK_IN_STOCK", price = null) + "]"
        assertEquals(ListenableWorker.Result.success(), run())

        val texts = posted().map { it.text() }.sorted()
        assertEquals(
            listOf("Teclado Exemplo K1 baixou para 49,90 € na Loja Exemplo", "Teclado Exemplo K1 voltou a ter stock na Loja Exemplo"),
            texts,
        )
        assertEquals(12L, cursor())
        assertTrue(requests.any { it.path.orEmpty().contains("since=10") })
    }

    @Test
    fun belowTargetStoreFailingAndTapExtras() {
        configure()
        runBlocking { settings.setWishlistEventCursor(1) }
        events = "[" + event(2, "BELOW_TARGET", price = 4500) + "," + event(3, "STORE_FAILING", productId = null, price = null) + "]"
        run()
        val all = posted().associateBy { it.text() }
        val target = all.getValue("Teclado Exemplo K1 está abaixo do teu preço-alvo: 45,00 € na Loja Exemplo")
        val failing = all.getValue("A leitura da Loja Exemplo está a falhar desde 1 dez")
        val targetIntent = shadowOf(target.contentIntent).savedIntent
        assertEquals(1L, targetIntent.getLongExtra(WishlistNotifier.EXTRA_PRODUCT_ID, -1))
        val failingIntent = shadowOf(failing.contentIntent).savedIntent
        assertTrue(failingIntent.getBooleanExtra(WishlistNotifier.EXTRA_OPEN_SERVER, false))
    }

    @Test
    fun unreachableServerRetriesWithoutTouchingTheCursor() {
        configure()
        runBlocking { settings.setWishlistEventCursor(10) }
        server.shutdown()
        assertEquals(ListenableWorker.Result.retry(), run())
        assertEquals(10L, cursor())
    }

    @Test
    fun wrongCodeSucceedsWithoutTouchingTheCursor() {
        configure()
        runBlocking { settings.setWishlistEventCursor(10) }
        wishlistCode = 401
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(10L, cursor())
    }

    @Test
    fun aServerErrorOnEventsSucceedsAndKeepsTheCursor() {
        configure()
        runBlocking { settings.setWishlistEventCursor(10) }
        eventsCode = 500
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(10L, cursor())
    }

    @Test
    fun withoutPermissionItStillAdvancesTheCursor() {
        configure()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { settings.setWishlistEventCursor(10) }
        events = "[" + event(11, "PRICE_DROP") + "]"
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(posted().isEmpty())
        assertEquals(11L, cursor())
    }

    private fun twoDue() {
        configure()
        wishlistBody = WISHLIST_DUE
    }

    private fun remindedAt(at: Long) = runBlocking { settings.setWishlistPhoneRemindedAt(at) }
    private fun reminders() = posted().filter { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("por confirmar") }

    @Test
    fun twoDueAndNoEarlierReminderNotifiesAndRecordsTheTime() {
        twoDue()
        assertEquals(ListenableWorker.Result.success(), run())
        val reminder = reminders().single()
        assertEquals("2 preços por confirmar", reminder.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Toca para os atualizar", reminder.text())
        assertTrue(shadowOf(reminder.contentIntent).savedIntent.getBooleanExtra(WishlistNotifier.EXTRA_PHONE_READ, false))
        assertEquals(TestClock.millis(), runBlocking { settings.wishlistPhoneRemindedAt.first() })
    }

    @Test
    fun twentyThreeHoursAfterTheLastReminderItStaysQuiet() {
        twoDue()
        remindedAt(TestClock.millis() - 23 * HOUR)
        run()
        assertTrue(reminders().isEmpty())
        assertEquals(TestClock.millis() - 23 * HOUR, runBlocking { settings.wishlistPhoneRemindedAt.first() })
    }

    @Test
    fun aDayAndAMinuteAfterTheLastReminderItNotifiesAgainWithOneNotification() {
        twoDue()
        remindedAt(TestClock.millis() - 24 * HOUR - 60_000)
        run()
        assertEquals(1, reminders().size)
        remindedAt(TestClock.millis() - 25 * HOUR)
        run()
        assertEquals(1, reminders().size)
    }

    @Test
    fun withTheSwitchOffItNeverNotifies() {
        twoDue()
        runBlocking { settings.setWishlistPhoneReminder(false) }
        run()
        assertTrue(reminders().isEmpty())
        assertNull(runBlocking { settings.wishlistPhoneRemindedAt.first() })
    }

    @Test
    fun withNothingDueItNeverNotifies() {
        configure()
        run()
        assertTrue(reminders().isEmpty())
        assertNull(runBlocking { settings.wishlistPhoneRemindedAt.first() })
    }

    @Test
    fun withoutPermissionItDoesNotRecordAReminder() {
        twoDue()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        run()
        assertNull(runBlocking { settings.wishlistPhoneRemindedAt.first() })
    }

    private companion object {
        const val HOUR = 3_600_000L

        fun due(id: Int) = """{"id":$id,"productId":1,"url":"https://www.loja-exemplo.pt/p/$id","store":"Loja Exemplo","priceCents":null,
            "previousPriceCents":null,"shippingCents":null,"currency":"EUR","available":true,"variant":null,
            "state":"CONFIRMED","source":"ORIGIN","mode":"PHONE","lastReadAt":null,"lastSuccessAt":null,"lastError":null}"""

        val WISHLIST = """{"lists":[{"id":1,"name":"Casa","icon":"home","color":3,"position":0}],
            "products":[{"id":1,"listId":1,"name":"Teclado Exemplo K1","brand":null,"ean":null,"mpn":null,"imageUrl":null,
            "notes":null,"priority":0,"targetPriceCents":null,"status":"WANT","statusChangedAt":1,"createdAt":1,"discovery":"DONE"}],
            "offers":[]}"""

        val WISHLIST_DUE = WISHLIST.replace(""""offers":[]""", """"offers":[${due(1)},${due(2)}]""")
    }
}
