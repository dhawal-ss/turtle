package app.turtleplayer.bridge

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import org.koin.core.scope.Scope
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/** turtle.db sits beside upstream's database folder, in the app's Application Support directory. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun Scope.turtleDatabaseSpec(): TurtleDatabaseSpec {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String
    val folder = "${requireNotNull(support) { "No Application Support directory" }}/turtleplayer"
    val files = NSFileManager.defaultManager
    check(files.fileExistsAtPath(folder) || files.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)) {
        "Could not create $folder"
    }
    return TurtleDatabaseSpec(BundledSQLiteDriver(), "$folder/turtle.db")
}

// Upstream's iOS UI warms the stream resolver itself, as on Android.
internal actual val warmStreamResolverOnStart: Boolean = false

internal actual fun loadAudioDecoder() = Unit

@OptIn(ExperimentalForeignApi::class)
internal actual val platformDbFiles: TurtleDbFiles =
    object : TurtleDbFiles {
        override fun exists(path: String): Boolean = NSFileManager.defaultManager.fileExistsAtPath(path)

        override fun delete(path: String): Boolean {
            val files = NSFileManager.defaultManager
            if (files.fileExistsAtPath(path)) files.removeItemAtPath(path, error = null)
            return !files.fileExistsAtPath(path)
        }

        override fun rename(from: String, to: String): Boolean {
            val files = NSFileManager.defaultManager
            if (files.fileExistsAtPath(to) && !files.removeItemAtPath(to, error = null)) return false
            return files.moveItemAtPath(from, toPath = to, error = null)
        }
    }
