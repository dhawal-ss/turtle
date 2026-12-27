package app.turtleplayer.bridge

import android.content.Context
import android.net.Uri
import org.koin.core.context.GlobalContext
import java.io.File

internal actual fun localSongFileReadable(address: String?): Boolean =
    try {
        val uri = address?.let(Uri::parse)
        when (uri?.scheme) {
            null -> address != null && File(address).canRead()
            "file" -> uri.path?.let { File(it).canRead() } == true
            else -> GlobalContext.getOrNull()?.getOrNull<Context>()?.contentResolver?.openFileDescriptor(uri, "r")?.use { true } == true
        }
    } catch (_: Exception) {
        // Deleted, or the permission to read it is gone: either way it will not play.
        false
    }
