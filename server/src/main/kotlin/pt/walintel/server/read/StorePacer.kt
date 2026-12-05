package pt.walintel.server.read

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Nota: o recurso HTTP -> browser da mesma loja também passa por aqui de propósito,
 * por isso espera 2–5 s entre as duas tentativas.
 *
 * Um pedido de cada vez por loja, com 2–5 s entre o fim de um e o início do seguinte. */
class StorePacer(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val minGapMs: Long = 2_000,
    private val maxGapMs: Long = 5_000,
) {
    private class State {
        val mutex = Mutex()
        var lastEnd: Long? = null
    }

    private val states = ConcurrentHashMap<String, State>()

    suspend fun <T> paced(store: String, block: suspend () -> T): T {
        val st = states.getOrPut(store) { State() }
        return st.mutex.withLock {
            st.lastEnd?.let { end ->
                val wait = random.nextLong(minGapMs, maxGapMs + 1) - (clock() - end)
                if (wait > 0) delay(wait)
            }
            try {
                block()
            } finally {
                st.lastEnd = clock()
            }
        }
    }
}
