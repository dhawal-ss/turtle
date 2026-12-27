package com.metrolist.desktop.storage

import com.metrolist.shared.playback.ffmpeg.FFmpegFrameGrabber
import com.metrolist.shared.turtle.TurtleBrokenFiles
import java.io.File
import java.io.IOException

/** What the file is now. One that can't be opened, because its drive is away or it is locked, says so, and changes back later. */
internal fun File.stamp(): String = if (opens()) "${length()}:${lastModified()}" else "out of reach"

private fun File.opens(): Boolean =
    try {
        inputStream().use { it.read() >= 0 }
    } catch (_: IOException) {
        false
    }

/** Turtle: this file didn't play and hasn't changed since (TurtleBrokenFiles, turtle/HOOKS.md #105). */
internal fun isKnownBroken(file: File): Boolean = TurtleBrokenFiles.isBroken(file.absolutePath) { file.stamp() }

internal fun markBroken(file: File) = TurtleBrokenFiles.mark(file.absolutePath, file.stamp())

/**
 * Turtle: plays [file] from start to end without a sound, as fast as it goes. True only for a file that can be read
 * and still doesn't play: a drive that dropped out for a moment damages nothing.
 */
internal fun isDamaged(file: File): Boolean {
    try {
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (input.read(buffer) >= 0) Unit
        }
    } catch (_: IOException) {
        return false
    }
    val grabber = FFmpegFrameGrabber(file)
    return try {
        FFmpegFrameGrabber.tryLoad()
        grabber.start()
        var sounds = false
        while (grabber.grabSamples() != null) sounds = true
        !sounds
    } catch (_: Exception) {
        true
    } finally {
        runCatching { grabber.release() }
    }
}
