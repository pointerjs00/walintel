package pt.walintel.recap

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.walintel.core.analysis.Recap
import pt.walintel.core.statement.Account
import pt.walintel.data.CategoryRepository
import pt.walintel.data.SettingsRepository
import pt.walintel.data.TestDatabase
import pt.walintel.data.TransactionRepository
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testSeeder
import pt.walintel.data.testTransaction
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The daily check, with the real notifier and database on a fixed day. */
@RunWith(RobolectricTestRunner::class)
class RecapWorkerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: WalIntelDatabase
    private lateinit var store: DataStore<Preferences>
    private lateinit var settings: SettingsRepository
    private var meals = 0L
    private var salary = 0L

    private val november = YearMonth.of(2026, 11)

    @Before
    fun setUp() {
        db = TestDatabase.create()
        store = PreferenceDataStoreFactory.create(scope = settingsScope) { File(tmp.root, "settings.preferences_pb") }
        settings = SettingsRepository(store)
        runBlocking {
            testSeeder(db).seedIfEmpty()
            val byName = CategoryRepository(db).observeAll(includeArchived = true).first().associateBy { it.name }
            meals = byName.getValue("Refeições").id
            salary = byName.getValue("Ordenado").id
        }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        runBlocking { settingsScope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    /** October: 100 € in meals. November: 1.000 € in, 138 € in meals, the last one on [lastDay]. */
    private fun seed(lastDay: Int = 30) = runBlocking {
        db.transactionDao().insertAll(
            listOf(
                // From the 3rd, so October is a whole month to compare with.
                testTransaction("COMPRA TASCA", -10_000, LocalDate.of(2026, 10, 3), categoryId = meals),
                testTransaction("ORDENADO", 100_000, LocalDate.of(2026, 11, 2), categoryId = salary),
                testTransaction("COMPRA TASCA", -13_800, LocalDate.of(2026, 11, lastDay), categoryId = meals),
            ),
        )
    }

    private fun run(
        day: LocalDate,
        settings: SettingsRepository = this.settings,
        notifier: RecapNotifier = AndroidRecapNotifier(app),
    ): ListenableWorker.Result = runBlocking {
        val clock = Clock.fixed(day.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                RecapWorker(
                    appContext, workerParameters, settings, TransactionRepository(db), CategoryRepository(db), notifier, clock,
                )
        }
        TestListenableWorkerBuilder<RecapWorker>(app).setWorkerFactory(factory).build().doWork()
    }

    private fun posted(): List<Notification> = shadowOf(notifications).allNotifications
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun recorded(): YearMonth? = runBlocking { settings.lastRecapMonth.first() }

    @Test
    fun onTheFirstItNotifiesOnceAndNotAgainOnTheSecond() {
        seed()
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 1)))

        val notification = posted().single()
        assertEquals("Resumo de novembro", notification.title())
        assertEquals(
            "Novembro: entrou 1.000,00 €, saiu 138,00 €, sobrou 862,00 €. Maior subida: Refeições (+38%).",
            notification.text(),
        )
        assertEquals(november, recorded())

        notifications.cancelAll()
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 2)))
        assertTrue(posted().isEmpty())
    }

    @Test
    fun withoutARiseTheTextEndsAtWhatWasLeft() {
        runBlocking {
            db.transactionDao().insertAll(listOf(testTransaction("COMPRA", -1_000, LocalDate.of(2026, 11, 30), categoryId = meals)))
        }
        run(LocalDate.of(2026, 12, 3))
        assertEquals("Novembro: entrou 0,00 €, saiu 10,00 €, sobrou -10,00 €.", posted().single().text())
    }

    @Test
    fun theLockScreenVersionHasNoAmounts() {
        seed()
        run(LocalDate.of(2026, 12, 1))

        val notification = posted().single()
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val public = assertNotNull(notification.publicVersion)
        assertEquals("Resumo de novembro", public.title())
        assertNull(public.extras.getCharSequence(Notification.EXTRA_TEXT))
    }

    @Test
    fun goesToTheRecapChannelAndOpensTheMonth() {
        seed()
        run(LocalDate.of(2026, 12, 1))

        val notification = posted().single()
        assertEquals("Resumo do mês", notifications.getNotificationChannel(notification.channelId).name)
        val pending = shadowOf(notification.contentIntent)
        assertTrue(pending.isImmutable)
        assertEquals(november, pending.savedIntent.recapMonth())
    }

    @Test
    fun laterInTheMonthItDoesNothing() {
        seed()
        run(LocalDate.of(2026, 12, 4))
        run(LocalDate.of(2026, 12, 15))
        assertTrue(posted().isEmpty())
        assertNull(recorded())
    }

    @Test
    fun switchedOffItDoesNothing() {
        seed()
        runBlocking { settings.setRecapNotifications(false) }
        run(LocalDate.of(2026, 12, 1))
        assertTrue(posted().isEmpty())
        assertNull(recorded())
    }

    @Test
    fun withoutDataItDoesNothingAndTheMonthStaysOpenForAnImport() {
        run(LocalDate.of(2026, 12, 1))
        assertTrue(posted().isEmpty())
        assertNull(recorded())

        seed()
        run(LocalDate.of(2026, 12, 2))
        assertEquals(1, posted().size)
    }

    @Test
    fun withMovementsOnlyFromThisMonthThereIsNothingToSumUp() {
        runBlocking { db.transactionDao().insertAll(listOf(testTransaction("COMPRA", -1_000, LocalDate.of(2026, 12, 1)))) }
        run(LocalDate.of(2026, 12, 2))
        assertTrue(posted().isEmpty())
        assertNull(recorded())
    }

    @Test
    fun anUnfinishedMonthAsksForTheStatement() {
        seed(lastDay = 20)
        run(LocalDate.of(2026, 12, 1))
        assertEquals("Importa o extrato para fechar novembro.", posted().single().text())
        assertEquals(november, recorded())
    }

    @Test
    fun aCardImportedLaterDoesNotCloseTheCheckingMonth() {
        // Checking stops on 15 November; the meal card was imported up to 2 December.
        seed(lastDay = 15)
        runBlocking {
            db.transactionDao().insertAll(
                listOf(
                    testTransaction("CARTAO A", -800, LocalDate.of(2026, 11, 29), key = "MC|A").copy(account = Account.MEAL_CARD),
                    testTransaction("CARTAO B", -800, LocalDate.of(2026, 12, 2), key = "MC|B").copy(account = Account.MEAL_CARD),
                ),
            )
        }
        run(LocalDate.of(2026, 12, 3))
        assertEquals("Importa o extrato para fechar novembro.", posted().single().text())
    }

    @Test
    fun deniedOnDay1AndGrantedOnDay2NotifiesExactlyOnce() {
        seed()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 1)))
        assertTrue(posted().isEmpty())
        assertNull(recorded())

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        run(LocalDate.of(2026, 12, 2))
        assertEquals(1, posted().size)
        assertEquals(november, recorded())

        notifications.cancelAll()
        run(LocalDate.of(2026, 12, 2))
        run(LocalDate.of(2026, 12, 3))
        assertTrue(posted().isEmpty())
    }

    @Test
    fun twoChecksAtTheSameTimeNotifyOnce() {
        seed()
        val notified = AtomicInteger()
        val counting = object : RecapNotifier {
            override fun canNotify() = true
            override fun notify(recap: Recap, categories: Map<Long, CategoryEntity>) {
                notified.incrementAndGet()
            }
        }
        // Each read waits a while for the other check to read too, before either can record.
        val bothRead = CountDownLatch(2)
        val slow = store.data.onEach {
            bothRead.countDown()
            bothRead.await(500, TimeUnit.MILLISECONDS)
        }.flowOn(Dispatchers.IO)
        val shared = SettingsRepository(FailingStore(slow, store))
        runBlocking {
            List(2) { async(Dispatchers.IO) { run(LocalDate.of(2026, 12, 1), shared, counting) } }.awaitAll()
        }
        assertEquals(1, notified.get())
    }

    @Test
    fun withNotificationsTurnedOffInTheSystemTheMonthStaysOpen() {
        seed()
        shadowOf(notifications).setNotificationsEnabled(false)
        run(LocalDate.of(2026, 12, 1))
        assertTrue(posted().isEmpty())
        assertNull(recorded())
    }

    @Test
    fun aFailureToNotifyLeavesTheMonthForTheNextDay() {
        seed()
        val broken = object : RecapNotifier {
            override fun canNotify() = true
            override fun notify(recap: Recap, categories: Map<Long, CategoryEntity>): Unit = error("no service")
        }
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 1), notifier = broken))
        assertNull(recorded())

        run(LocalDate.of(2026, 12, 2))
        assertEquals(1, posted().size)
    }

    @Test
    fun settingsThatCannotBeReadNeverBringASecondNotification() {
        seed()
        runBlocking { settings.setLastRecapMonth(november) }
        val unreadable = SettingsRepository(FailingStore(flow { throw IOException("disk") }, store))
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 1), unreadable))
        assertTrue(posted().isEmpty())
    }

    @Test
    fun aMonthThatCannotBeRecordedIsNotNotified() {
        seed()
        val readOnly = SettingsRepository(FailingStore(store.data))
        assertEquals(ListenableWorker.Result.success(), run(LocalDate.of(2026, 12, 1), readOnly))
        assertTrue(posted().isEmpty())
        assertNull(recorded())
    }

    /** Settings that read as [data] and write to [target], or fail to write without one. */
    private class FailingStore(
        override val data: Flow<Preferences>,
        private val target: DataStore<Preferences>? = null,
    ) : DataStore<Preferences> {
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            target?.updateData(transform) ?: throw IOException("disk")
    }
}
