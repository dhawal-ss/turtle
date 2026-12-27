package com.metrolist.shared.turtle

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Songs stored on this device whose file turned out not to play (HOOKS.md #105). From then on they count as not
 * stored: with a connection the song is streamed, without one the queue goes on to the next stored song or waits.
 *
 * Nothing is deleted: the file may be the listener's only copy. It is remembered until the app closes, and a file that
 * changed (its [stamp][isBroken] is another one), such as the same song downloaded again, gets a new chance.
 */
object TurtleBrokenFiles {
    private val stamps = MutableStateFlow<Map<String, String>>(emptyMap())

    fun mark(
        path: String,
        stamp: String,
    ) = stamps.update { it + (path to stamp) }

    /** [stamp] says what the file at [path] is now, its size and date say; it is only asked for a file that failed before. */
    fun isBroken(
        path: String,
        stamp: () -> String,
    ): Boolean = stamps.value[path]?.let { it == stamp() } == true
}
