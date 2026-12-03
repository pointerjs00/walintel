package pt.walintel.platform

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import pt.walintel.di.ApplicationScope
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Largest file we are willing to read into memory. */
const val MAX_INCOMING_BYTES: Long = 20L * 1024 * 1024

private const val DEFAULT_NAME = "extrato.xlsx"

/**
 * A file received from outside the app. Equality is content-based, since [bytes] is an array.
 *
 * An empty [bytes] means the file could not be read or exceeded [MAX_INCOMING_BYTES]. It is still
 * offered so that the import flow maps it to NOT_SPREADSHEET and the user sees a clear message instead of
 * silence.
 */
data class IncomingFile(val name: String, val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is IncomingFile && name == other.name && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * name.hashCode() + bytes.contentHashCode()

    override fun toString(): String = "IncomingFile(name=$name, size=${bytes.size})"
}

/**
 * Bus between the platform entry points (Open with, Share, picker) and the import flow.
 *
 * It holds at most one file waiting to be imported: a newer file replaces one not taken yet.
 * [files] lets collectors see that a file is waiting (so a cold start does not lose it), but a
 * file is imported only through [take], which atomically empties the slot: when several
 * collectors see the same file (e.g. two activity instances, or one being recreated), exactly
 * one of them gets it.
 *
 * [receive] reads on the application scope, so a read in progress survives the activity being
 * recreated (e.g. rotation).
 */
@Singleton
class IncomingFiles @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val pending = MutableStateFlow<IncomingFile?>(null)

    /** The file waiting to be taken, or null. Observe only; import what [take] returns. */
    val files: StateFlow<IncomingFile?> = pending.asStateFlow()

    fun offer(file: IncomingFile) {
        pending.value = file
    }

    /** Takes the waiting file, if any, so no one else can take it. */
    fun take(): IncomingFile? = pending.getAndUpdate { null }

    /**
     * Reads [uri] on the application scope (IO) and hands the result to [then] (on that scope's
     * thread, not the main thread); by default the file is offered on the bus.
     */
    fun receive(resolver: ContentResolver, uri: Uri, then: (IncomingFile) -> Unit = ::offer) {
        scope.launch { then(resolver.readIncomingFile(uri)) }
    }
}

/**
 * Reads [uri] (blocking, call off the main thread), stopping as soon as [MAX_INCOMING_BYTES] is
 * passed; declared sizes are not trusted. On failure or when too large, returns an [IncomingFile]
 * with empty bytes (see [IncomingFile]).
 */
fun ContentResolver.readIncomingFile(uri: Uri): IncomingFile {
    val name = displayName(uri) ?: DEFAULT_NAME
    val bytes = try {
        openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            var tooBig = false
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_INCOMING_BYTES) {
                    tooBig = true
                    break
                }
                out.write(buffer, 0, n)
            }
            if (tooBig) ByteArray(0) else out.toByteArray()
        } ?: ByteArray(0)
    } catch (_: Exception) {
        ByteArray(0)
    }
    return IncomingFile(name, bytes)
}

private fun ContentResolver.displayName(uri: Uri): String? = try {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
    }
} catch (_: Exception) {
    null
}
