package app.turtleplayer.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

/** AWT's native file dialog: no extra dependency, and the system's own picker on Windows and macOS. */
@Composable
actual fun rememberTurtleBackupPickers(
    saveTitle: String,
    openTitle: String,
    onCreated: (TurtleBackupFile) -> Unit,
    onOpened: (TurtleBackupFile) -> Unit,
): TurtleBackupPickers {
    val scope = rememberCoroutineScope()
    val created by rememberUpdatedState(onCreated)
    val opened by rememberUpdatedState(onOpened)
    return remember(saveTitle, openTitle) {
        TurtleBackupPickers(
            create = { name ->
                scope.launch(Dispatchers.Main) { pick(saveTitle, FileDialog.SAVE, name)?.let { created(FileBackupFile(it)) } }
            },
            open = {
                scope.launch(Dispatchers.Main) { pick(openTitle, FileDialog.LOAD, null)?.let { opened(FileBackupFile(it)) } }
            },
        )
    }
}

/** Shows a modal dialog; the chosen file, or null when cancelled. */
private fun pick(title: String, mode: Int, suggestedName: String?): File? {
    val dialog = FileDialog(null as Frame?, title, mode)
    return try {
        if (suggestedName != null) dialog.file = suggestedName
        dialog.isVisible = true
        dialog.files.firstOrNull()
    } finally {
        dialog.dispose()
    }
}

private class FileBackupFile(private val file: File) : TurtleBackupFile {
    override val name: String = file.name

    override suspend fun copyFrom(localPath: String) {
        withContext(Dispatchers.IO) { Files.copy(Paths.get(localPath), file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    override suspend fun copyTo(localPath: String): Boolean =
        withContext(Dispatchers.IO) {
            val head = ByteArray(SQLITE_HEADER.size)
            val read = file.inputStream().use { input -> input.readNBytes(head, 0, head.size) }
            if (read < head.size || !hasSqliteHeader(head)) return@withContext false
            Files.copy(file.toPath(), Paths.get(localPath), StandardCopyOption.REPLACE_EXISTING)
            true
        }
}
