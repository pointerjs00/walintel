package pt.walintel.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.statement.TransactionKind
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.TransactionEntity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.importing.StatementImporter
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A fixed clock for what the tests do not date themselves (e.g. a rule's createdAt). */
val TestClock: Clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)

/** [SeedMarker] in memory: share one between seeders to stand for the same install. */
class MemorySeedMarker : SeedMarker {
    @Volatile var seeded = false

    override suspend fun isSeeded() = seeded

    override suspend fun markSeeded() {
        seeded = true
    }

    val added: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    override suspend fun isAdded(key: String) = key in added

    override suspend fun markAdded(key: String) {
        added += key
    }
}

fun testSeeder(db: WalIntelDatabase, marker: SeedMarker = MemorySeedMarker(), clock: Clock = TestClock) =
    DatabaseSeeder(db, marker, clock)

fun testImporter(db: WalIntelDatabase, clock: Clock = TestClock, seeder: DatabaseSeeder = testSeeder(db, clock = clock)) =
    StatementImporter(db, RuleRepository(db, clock), clock, seeder)

/**
 * Puts [viewModel] in this store, so that clearing the store (in `@After`, before the database
 * closes) stops the view model's queries and jobs.
 */
inline fun <reified T : ViewModel> ViewModelStore.own(viewModel: T): T =
    ViewModelProvider.create(this, viewModelFactory { initializer { viewModel } })[
        "${T::class.qualifiedName}#${System.identityHashCode(viewModel)}",
        T::class,
    ]

/**
 * Clears this store and waits until its view models' coroutines are really over. Tests that call
 * `Dispatchers.setMain` must do it before `resetMain`: a cancelled `withContext(Dispatchers.IO)`
 * still resumes on Main from its own thread, and that races with `resetMain` («Dispatchers.Main
 * is used concurrently with setting it»). [runMain] runs what waits on a Main that does not run by
 * itself (`scheduler::runCurrent` of a `StandardTestDispatcher`).
 */
fun ViewModelStore.clearAndAwait(runMain: () -> Unit = {}) {
    val jobs = keys().mapNotNull { key -> get(key)?.viewModelScope?.coroutineContext?.job }
    clear()
    val deadline = System.nanoTime() + 5_000_000_000
    while (true) {
        runMain()
        if (jobs.all { it.isCompleted }) return
        check(System.nanoTime() < deadline) { "View model coroutines still running after clear()" }
        Thread.sleep(1)
    }
}

/**
 * Tears a database-backed test down in an order where nothing runs on a closed database: clears
 * [store] (the view models' scopes), cancels [appScope] and waits for its jobs, then closes [db].
 */
fun closeAfterViewModels(db: WalIntelDatabase, store: ViewModelStore, appScope: CoroutineScope? = null) {
    store.clear()
    appScope?.let { runBlocking { it.coroutineContext.job.cancelAndJoin() } }
    db.close()
}

object TestDatabase {
    fun create(): WalIntelDatabase =
        Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            WalIntelDatabase::class.java,
        ).allowMainThreadQueries().build()
}

/** A synthetic transaction; [key] defaults to something unique per date/description/amount. */
fun testTransaction(
    description: String = "COMPRA 1234 LOJA FICTICIA",
    amountCents: Long = -1_000,
    bookingDate: LocalDate = LocalDate.of(2026, 11, 10),
    orderInDay: Int = 0,
    merchant: String = "LOJA FICTICIA",
    counterparty: String? = null,
    categoryId: Long? = null,
    categoryManual: Boolean = false,
    note: String? = null,
    key: String = "$bookingDate|$description|$amountCents|$orderInDay",
    importId: Long = 1,
) = TransactionEntity(
    bookingDate = bookingDate,
    valueDate = bookingDate,
    description = description,
    amountCents = amountCents,
    balanceAfterCents = 50_000,
    kind = TransactionKind.PURCHASE,
    merchant = merchant,
    counterparty = counterparty,
    code = null,
    categoryId = categoryId,
    categoryManual = categoryManual,
    note = note,
    ordererName = null,
    ordererAccount = null,
    beneficiaryName = null,
    descriptor1 = null,
    descriptor2 = null,
    reference = null,
    key = key,
    orderInDay = orderInDay,
    importId = importId,
    searchText = searchTextFor(description, counterparty, note),
)

fun testCategory(name: String = "Categoria Teste", sortOrder: Int = 0) = CategoryEntity(
    name = name,
    icon = "category",
    colorIndex = 0,
    type = CategoryType.EXPENSE,
    sortOrder = sortOrder,
    isBetting = false,
    archived = false,
)
