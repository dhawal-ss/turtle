package app.turtleplayer.bridge

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.koin.core.scope.Scope
import java.io.File

// Bundled SQLite, not AndroidSQLiteDriver: that driver opens through openOrCreateDatabase(path, null),
// whose DefaultDatabaseErrorHandler deletes turtle.db on the first SQLITE_CORRUPT, and API 24-29's
// SQLite has no VACUUM INTO for backups. The file format is the same, so existing databases open as they are.
internal actual fun Scope.turtleDatabaseSpec(): TurtleDatabaseSpec {
    val file = get<Context>().getDatabasePath("turtle.db")
    // SQLite creates the file but not its folder, which a fresh install may not have yet.
    file.parentFile?.mkdirs()
    return TurtleDatabaseSpec(BundledSQLiteDriver(), file.absolutePath)
}

internal actual val warmStreamResolverOnStart: Boolean = false

internal actual fun loadAudioDecoder() = Unit

// java.io only: java.nio.file needs API 26 and minSdk is 24.
internal actual val platformDbFiles: TurtleDbFiles =
    object : TurtleDbFiles {
        override fun exists(path: String): Boolean = File(path).exists()

        override fun delete(path: String): Boolean = File(path).let { !it.exists() || it.delete() }

        override fun rename(from: String, to: String): Boolean {
            val target = File(to)
            if (target.exists() && !target.delete()) return false
            return File(from).renameTo(target)
        }
    }
