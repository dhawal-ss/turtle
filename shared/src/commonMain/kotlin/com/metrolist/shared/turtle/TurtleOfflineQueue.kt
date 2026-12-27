package com.metrolist.shared.turtle

/**
 * Which song a queue goes on to when the device is offline (HOOKS.md #100). Android's player already
 * passes over songs that aren't stored; desktop stopped at the first one and stayed silent.
 */
object TurtleOfflineQueue {
    /**
     * The nearest entry after [current] (or before it, [backward]) that [isHere] says can play now, going
     * round the end of the queue when it repeats ([wrap]). Null when there is none: [current] itself never
     * counts, so a queue with nothing else to play ends instead of starting its song over.
     */
    fun <T> nearest(
        entries: List<T>,
        current: Int,
        wrap: Boolean,
        backward: Boolean = false,
        isHere: (T) -> Boolean,
    ): Int? {
        if (current !in entries.indices) return null
        val step = if (backward) -1 else 1
        for (distance in 1 until entries.size) {
            val index = current + step * distance
            val at = if (index in entries.indices) index else if (wrap) index.mod(entries.size) else return null
            if (isHere(entries[at])) return at
        }
        return null
    }
}
