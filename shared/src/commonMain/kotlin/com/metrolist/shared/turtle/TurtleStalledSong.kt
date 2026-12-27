package com.metrolist.shared.turtle

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * A song that lost its connection halfway and has gone silent (HOOKS.md #107). A short gap is worth waiting for, so
 * the song gets [PATIENCE_MS] to come back. After that the queue goes on, if there is something stored to go on to.
 */
object TurtleStalledSong {
    /** Upstream says "reconnecting" after 1 s without sound, so this makes 10 s of silence. */
    const val PATIENCE_MS = 9_000L

    /** The listener can add a stored song, or turn repeat off, while it waits. */
    const val LOOK_AGAIN_MS = 3_000L

    /**
     * Calls [goOn] when [stalled] has lasted [PATIENCE_MS], and only while there is no connection: with one, the song
     * itself is on its way. [stalled] turns false when the song sounds again, is paused, or makes way for another.
     */
    suspend fun watch(
        stalled: Flow<Boolean>,
        connected: Flow<Boolean>,
        goOn: suspend () -> Unit,
    ) = stalled.distinctUntilChanged().collectLatest { silent ->
        if (!silent) return@collectLatest
        delay(PATIENCE_MS)
        while (true) {
            connected.first { !it }
            goOn()
            delay(LOOK_AGAIN_MS)
        }
    }
}
