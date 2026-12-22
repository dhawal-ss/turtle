package app.turtleplayer.bridge

import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.utils.XdgUtils
import org.koin.core.scope.Scope
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

internal actual fun Scope.turtleDatabaseSpec(): TurtleDatabaseSpec {
    val file = File(XdgUtils.getXdgDataHome(), "turtleplayer/turtle.db")
    file.parentFile.mkdirs()
    return TurtleDatabaseSpec(JdbcSQLiteDriver(), file.absolutePath)
}

internal actual val warmStreamResolverOnStart: Boolean = true

internal actual fun loadAudioDecoder() = TurtleAudioDecoder.load()

internal actual val platformDbFiles: TurtleDbFiles =
    object : TurtleDbFiles {
        override fun exists(path: String): Boolean = File(path).exists()

        override fun delete(path: String): Boolean = runCatching { Files.deleteIfExists(Paths.get(path)) }.isSuccess

        override fun rename(from: String, to: String): Boolean =
            runCatching { Files.move(Paths.get(from), Paths.get(to), StandardCopyOption.REPLACE_EXISTING) }.isSuccess
    }
