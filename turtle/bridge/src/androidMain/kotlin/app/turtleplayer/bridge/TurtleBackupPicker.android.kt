package app.turtleplayer.bridge

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

/** The Storage Access Framework's create and open document pickers. */
@Composable
actual fun rememberTurtleBackupPickers(
    saveTitle: String,
    openTitle: String,
    onCreated: (TurtleBackupFile) -> Unit,
    onOpened: (TurtleBackupFile) -> Unit,
): TurtleBackupPickers {
    val created by rememberUpdatedState(onCreated)
    val opened by rememberUpdatedState(onOpened)
    // The app's context from Koin, as turtleDatabaseSpec gets it, so the bridge needs no compose-ui.
    val context = remember { GlobalContext.get().get<Context>() }
    val createLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            uri?.let { created(UriBackupFile(context, it)) }
        }
    val openLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { opened(UriBackupFile(context, it)) }
        }
    return remember(createLauncher, openLauncher) {
        TurtleBackupPickers(
            create = { name -> createLauncher.launch(name) },
            open = { openLauncher.launch(arrayOf("*/*")) },
        )
    }
}

private class UriBackupFile(
    private val context: Context,
    private val uri: Uri,
) : TurtleBackupFile {
    override val name: String by lazy { displayName() ?: uri.lastPathSegment ?: uri.toString() }

    private fun displayName(): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()

    override suspend fun copyFrom(localPath: String) {
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            // "wt" truncates a file being replaced; some providers support only "w".
            val out = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull() ?: resolver.openOutputStream(uri, "w")
            checkNotNull(out) { "the chosen file cannot be written" }.use { o -> FileInputStream(localPath).use { it.copyTo(o) } }
        }
    }

    override suspend fun copyTo(localPath: String): Boolean =
        withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext false
            input.use {
                val head = readHead(it)
                if (!hasSqliteHeader(head)) return@withContext false
                FileOutputStream(localPath).use { o ->
                    o.write(head)
                    it.copyTo(o)
                }
            }
            true
        }

    /** The first [SQLITE_HEADER] bytes, fewer at the end of a short file (readNBytes needs API 33). */
    private fun readHead(input: InputStream): ByteArray {
        val head = ByteArray(SQLITE_HEADER.size)
        var n = 0
        while (n < head.size) {
            val r = input.read(head, n, head.size - n)
            if (r < 0) break
            n += r
        }
        return head.copyOf(n)
    }
}
