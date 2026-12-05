package app.turtleplayer.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.closeFile
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.readDataOfLength
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode.UIDocumentPickerModeImport
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.darwin.NSObject

/**
 * The Files app's pickers. Saving differs from Android and desktop in its order: iOS wants the file
 * first and asks where to put it second, so [TurtleBackupPickers.create] hands back a file at once
 * and the "save to" sheet opens when the backup has been written into it.
 */
@Composable
actual fun rememberTurtleBackupPickers(
    saveTitle: String,
    openTitle: String,
    onCreated: (TurtleBackupFile) -> Unit,
    onOpened: (TurtleBackupFile) -> Unit,
): TurtleBackupPickers {
    val created by rememberUpdatedState(onCreated)
    val opened by rememberUpdatedState(onOpened)
    return remember {
        TurtleBackupPickers(
            create = { name -> created(ExportedBackupFile(name)) },
            open = { IosBackupPicker.pick { url -> url?.path?.let { opened(PickedBackupFile(url.lastPathComponent ?: "backup.db", it)) } } },
        )
    }
}

/** Written in the app's own temporary folder, then offered to the Files app's "save to" sheet. */
@OptIn(ExperimentalForeignApi::class)
private class ExportedBackupFile(override val name: String) : TurtleBackupFile {
    override suspend fun copyFrom(localPath: String) {
        val folder = NSTemporaryDirectory() + "turtle-backup-${NSUUID().UUIDString}"
        val target = "$folder/$name"
        withContext(Dispatchers.IO) {
            val files = NSFileManager.defaultManager
            check(files.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)) { "No room for the backup" }
            check(files.copyItemAtPath(localPath, toPath = target, error = null)) { "Could not write the backup" }
        }
        withContext(Dispatchers.Main) { IosBackupPicker.export(NSURL.fileURLWithPath(target)) }
    }

    override suspend fun copyTo(localPath: String): Boolean = false
}

/** A file the Files app copied into the app's inbox (import mode), so no security scope is needed to read it. */
@OptIn(ExperimentalForeignApi::class)
private class PickedBackupFile(override val name: String, private val path: String) : TurtleBackupFile {
    override suspend fun copyFrom(localPath: String) = error("A picked backup is read, not written")

    override suspend fun copyTo(localPath: String): Boolean =
        withContext(Dispatchers.IO) {
            val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: return@withContext false
            val head =
                try {
                    val data = handle.readDataOfLength(SQLITE_HEADER.size.toULong())
                    data.bytes?.reinterpret<ByteVar>()?.readBytes(data.length.toInt()) ?: ByteArray(0)
                } finally {
                    handle.closeFile()
                }
            if (!hasSqliteHeader(head)) return@withContext false
            val files = NSFileManager.defaultManager
            if (files.fileExistsAtPath(localPath)) files.removeItemAtPath(localPath, error = null)
            files.copyItemAtPath(path, toPath = localPath, error = null)
        }
}

@OptIn(ExperimentalForeignApi::class)
private object IosBackupPicker {
    // UIKit holds its delegate weakly; these keep the picker's alive until it answers.
    private var delegate: Delegate? = null
    private var picker: UIDocumentPickerViewController? = null

    fun pick(onPicked: (NSURL?) -> Unit) {
        val shown = UIDocumentPickerViewController(documentTypes = listOf("public.data"), inMode = UIDocumentPickerModeImport)
        present(shown, onPicked)
    }

    fun export(file: NSURL) {
        val shown = UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)
        present(shown) { }
    }

    private fun present(shown: UIDocumentPickerViewController, onPicked: (NSURL?) -> Unit) {
        val presenter = topViewController() ?: return onPicked(null)
        picker = shown
        delegate =
            Delegate { url ->
                delegate = null
                picker = null
                onPicked(url)
            }
        shown.delegate = delegate
        presenter.presentViewController(shown, animated = true, completion = null)
    }

    /** The controller on top of whatever the app is showing, sheets included. */
    private fun topViewController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (true) top = top?.presentedViewController ?: return top
    }

    private class Delegate(private val onPicked: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        @ObjCSignatureOverride
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            onPicked(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            onPicked(null)
        }
    }
}
