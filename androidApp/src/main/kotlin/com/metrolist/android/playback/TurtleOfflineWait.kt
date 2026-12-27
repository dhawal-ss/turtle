package com.metrolist.android.playback

import com.metrolist.shared.turtle.TurtleConnectionWait
import com.metrolist.shared.turtle.TurtleConnectionWait.End
import kotlinx.coroutines.flow.Flow

/**
 * Turtle: a song that needs a connection waits for it, when nothing stored can play instead (behavior patch #103 in
 * `turtle/HOOKS.md`).
 *
 * Upstream paused the player here. That made the app's own stop look like the listener's, so nothing started the
 * song when the connection came back.
 *
 * On Android the song starts again as a new request. This remembers which one, so that a connection that comes and
 * goes, or that is there before it works, doesn't start the time over.
 */
internal class TurtleOfflineWait {
    private var retryId = NO_REQUEST
    private var wait = TurtleConnectionWait()

    /** Whether [requestId] is the song's new try after a wait. */
    fun isRetry(requestId: Long): Boolean = requestId == retryId

    fun retriesAs(requestId: Long) {
        retryId = requestId
    }

    /** As the function below, for the song of [requestId]. After [lookUpFailed] the next try is a little later each time. */
    suspend fun connectionReturned(
        requestId: Long,
        wantsPlayback: Flow<Boolean>,
        connected: Flow<Boolean>,
        lookUpFailed: Boolean = false,
    ): Boolean {
        if (!isRetry(requestId)) wait = TurtleConnectionWait()
        retryId = NO_REQUEST
        return connectionReturned(wantsPlayback, connected, wait, lookUpFailed)
    }

    companion object {
        private const val NO_REQUEST = -1L

        /** As long as `PlaybackNetworkRecovery` waits for a song that loses its connection halfway. */
        const val LIMIT_MS = TurtleConnectionWait.LIMIT_MS

        /** True once there is a connection. False as soon as the listener pauses, or when [LIMIT_MS] has passed. */
        suspend fun connectionReturned(
            wantsPlayback: Flow<Boolean>,
            connected: Flow<Boolean>,
            wait: TurtleConnectionWait = TurtleConnectionWait(),
            lookUpFailed: Boolean = false,
        ): Boolean {
            var failed = lookUpFailed
            return wait.find(wantsPlayback, connected) { if (failed) null.also { failed = false } else End.Found(Unit) } is End.Found
        }
    }
}
