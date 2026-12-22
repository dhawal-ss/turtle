package app.turtleplayer.bridge

import com.metrolist.shared.playback.ffmpeg.FFmpegFrameGrabber
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import org.bytedeco.javacpp.Loader
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Loads the audio decoder (FFmpeg) before the first play needs it.
 *
 * An antivirus checks each of its files the first time a PC sees them. Windows loads a DLL holding a
 * lock that starting any thread also needs, so the check, made while loading, froze the whole app for
 * seconds. [check] has it made without that lock first; loading then takes half a second.
 */
internal object TurtleAudioDecoder {
    private const val SEC_IMAGE = 0x1000000

    fun load() {
        if (System.getProperty("os.name").startsWith("Windows")) runCatching { checkAll() }
        FFmpegFrameGrabber.tryLoad()
    }

    private fun checkAll() {
        // Unpacks them to where the loader looks for them, as loading would.
        val folder = Loader.cacheResource("/org/bytedeco/ffmpeg/${Loader.getPlatform()}/") ?: return
        val files = folder.listFiles { file -> file.extension == "dll" }.orEmpty().sortedByDescending { it.length() }
        val pool = Executors.newFixedThreadPool(4) { Thread(it, "Turtle decoder check").apply { isDaemon = true } }
        files.forEach { pool.execute { check(it) } }
        pool.shutdown()
        pool.awaitTermination(1, TimeUnit.MINUTES)
    }

    /** Asks Windows to map [file] as a program, which is what an antivirus acts on, without running any of it. */
    fun check(file: File): Boolean {
        val windows = Kernel32.INSTANCE
        val handle = windows.CreateFile(
            file.path, WinNT.GENERIC_READ or WinNT.GENERIC_EXECUTE, WinNT.FILE_SHARE_READ or WinNT.FILE_SHARE_DELETE,
            null, WinNT.OPEN_EXISTING, 0, null,
        )
        if (handle == WinBase.INVALID_HANDLE_VALUE) return false
        try {
            val mapping = windows.CreateFileMapping(handle, null, WinNT.PAGE_EXECUTE_READ or SEC_IMAGE, 0, 0, null) ?: return false
            windows.CloseHandle(mapping)
            return true
        } finally {
            windows.CloseHandle(handle)
        }
    }
}
