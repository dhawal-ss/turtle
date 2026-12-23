package com.metrolist.shared.turtle

import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/**
 * One more try for a next song that could not be fetched or opened (HOOKS.md #17 and #95). Upstream
 * marks a next song as tried before it knows whether it worked, so a single miss early in a song
 * left the next one unprepared until the song ended.
 */
class TurtleMissedPreload {
    private var claimed: Any? = null

    /** True the first time [attempt] misses; false for the same attempt after that, so it can't loop. */
    fun claim(attempt: Any): Boolean = (claimed != attempt).also { claimed = attempt }

    /** Waits a little, then for the current song to be playing online. */
    suspend fun awaitRetry(isPlaying: Flow<Boolean>) {
        delay(RETRY_DELAY_MS)
        combine(PlaybackNetworkStateStore.state, isPlaying) { network, playing -> network.connected && playing }.first { it }
    }

    private companion object {
        const val RETRY_DELAY_MS = 5_000L
    }
}
