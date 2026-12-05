package pt.walintel.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pt.walintel.server.store.Backups
import pt.walintel.server.store.WishlistStore
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.logging.Level
import java.util.logging.Logger

/** O trabalho periódico do serviço da wishlist. */
interface DueWork {
    suspend fun refreshDue()
    suspend fun rediscoverDue()
}

/** Ciclo: refreshDue a cada 10 min, rediscoverDue a cada hora, cópia uma vez por dia. Um só ciclo de cada vez. */
class Scheduler(
    private val work: DueWork,
    private val backups: Backups,
    private val store: WishlistStore,
    private val clock: Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val log = Logger.getLogger(Scheduler::class.java.name)
    private val mutex = Mutex()
    private var lastRefresh: Instant? = null
    private var lastRediscover: Instant? = null
    private var lastBackupDay: LocalDate? = null

    private fun due(last: Instant?, every: Duration, now: Instant) = last == null || now >= last.plus(every)

    private suspend fun step(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.log(Level.WARNING, "Falhou: $what", e)
        }
    }

    /** Executa o que estiver na hora. Se já houver um ciclo a correr, não faz nada. */
    suspend fun tick() {
        if (!mutex.tryLock()) return
        try {
            val now = clock.instant()
            if (due(lastRefresh, REFRESH_EVERY, now)) {
                lastRefresh = now
                step("refreshDue") { work.refreshDue() }
            }
            if (due(lastRediscover, REDISCOVER_EVERY, now)) {
                lastRediscover = now
                step("rediscoverDue") { work.rediscoverDue() }
            }
            val today = LocalDate.now(clock)
            if (lastBackupDay != today) {
                step("backup") {
                    withContext(io) { backups.runDaily(store) }
                    lastBackupDay = today
                }
            }
        } finally {
            mutex.unlock()
        }
    }

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            tick()
            delay(TICK_EVERY.toMillis())
        }
    }

    private companion object {
        val REFRESH_EVERY: Duration = Duration.ofMinutes(10)
        val REDISCOVER_EVERY: Duration = Duration.ofHours(1)
        val TICK_EVERY: Duration = Duration.ofMinutes(1)
    }
}
