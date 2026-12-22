package app.turtleplayer.bridge

import java.io.File

/**
 * Keeps the Windows package's ready-made start-up cache (`app/turtle.aot`) usable.
 *
 * `turtle/scripts/name-windows-launcher.ps1` ships the cache, which lets Java open Turtle in about
 * half the time. Java refuses it unless every jar still has the modification time it was made with,
 * and a zip only keeps local time: unpacked in another time zone, or by [TurtleSelfUpdate.unzip], the
 * files get other times. So the script gives them all [FILE_TIME_MS] and this puts it back. A refused
 * cache costs speed and nothing else.
 */
object TurtleStartCache {
    /** 1 February 1980, 00:00 UTC. The script's `$fileTime` must be the same. */
    const val FILE_TIME_MS = 318_211_200_000L

    private const val CACHE = "app/turtle.aot"

    /**
     * Gives the files Java checks their expected time back, in the Turtle folder [root]. Returns how
     * many it had to change: 0 when the folder has no cache or nothing was off.
     */
    fun repair(root: File): Int {
        if (!File(root, CACHE).isFile) return 0
        val checked = File(root, "app").listFiles { f -> f.isFile && f.name.endsWith(".jar") }.orEmpty().toList() +
            File(root, "runtime/lib/modules")
        return checked.count { it.isFile && it.lastModified() != FILE_TIME_MS && it.setLastModified(FILE_TIME_MS) }
    }
}
