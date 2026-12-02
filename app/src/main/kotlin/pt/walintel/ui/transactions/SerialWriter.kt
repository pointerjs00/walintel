package pt.walintel.ui.transactions

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Writes the values it is given one at a time, in the order given, with [write] in [scope]. A
 * failed write is reported to [onError] and the writer goes on with the next one, so one bad
 * write never loses the ones after it. [close] lets it finish what is queued, then stop.
 */
class SerialWriter<T>(
    scope: CoroutineScope,
    private val onError: (Throwable) -> Unit = { Log.e("WalIntel", "Write failed", it) },
    private val write: suspend (T) -> Unit,
) {
    private val queue = Channel<T>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (value in queue) {
                try {
                    write(value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e)
                }
            }
        }
    }

    fun offer(value: T) {
        queue.trySend(value)
    }

    fun close() {
        queue.close()
    }
}
