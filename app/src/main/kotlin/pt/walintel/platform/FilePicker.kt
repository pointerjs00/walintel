package pt.walintel.platform

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

private val XLSX_MIME_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-excel",
    "application/octet-stream",
)

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface PickerEntryPoint {
    fun incomingFiles(): IncomingFiles
}

/**
 * Returns a function that opens the system picker; the chosen file is read off the main thread and
 * survives rotation. By default (null [onPicked]) the file is offered on [IncomingFiles], so it
 * goes through the same import flow as Open with and Share.
 */
@Composable
fun rememberXlsxPicker(onPicked: ((IncomingFile) -> Unit)? = null): () -> Unit {
    val context = LocalContext.current
    val latest = rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            // Read on the application scope so rotation cannot lose the file. onPicked runs off
            // the main thread.
            val files = EntryPointAccessors.fromApplication(context.applicationContext, PickerEntryPoint::class.java)
                .incomingFiles()
            files.receive(context.contentResolver, uri) { file -> (latest.value ?: files::offer)(file) }
        }
    }
    return { launcher.launch(XLSX_MIME_TYPES) }
}
