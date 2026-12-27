package app.turtleplayer.bridge

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.toPath

internal actual fun localSongFileReadable(address: String?): Boolean =
    try {
        val path = address?.let { if (it.startsWith("file:")) java.net.URI(it).toPath() else Path.of(it) }
        path != null && Files.isRegularFile(path) && Files.isReadable(path)
    } catch (_: Exception) {
        false
    }
