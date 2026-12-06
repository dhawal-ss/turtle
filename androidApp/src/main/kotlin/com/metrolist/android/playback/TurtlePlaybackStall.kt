package com.metrolist.android.playback

import android.content.Context
import androidx.media3.common.Player
import app.turtleplayer.ui.components.ShellSnackbar
import com.metrolist.android.R
import com.metrolist.shared.playback.PlaybackFailure
import com.metrolist.shared.playback.PlaybackFailureCategory
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog

/**
 * Turtle: keeps a stalled Android player from staying silent forever (behavior patch #84 in `turtle/HOOKS.md`).
 *
 * Media3 1.12's audio renderer reports itself not ready once its output has been empty for 100 ms, even with
 * samples queued. A decoder or audio output that stops taking data therefore leaves the player in BUFFERING with
 * seconds of audio loaded. Upstream's progress watchdog only watched READY, and Media3's own stuck check needs
 * less than 0.5 s buffered, so nothing noticed. Now that state counts as a stall too, and a song that stalls again
 * on the player that replaced it is given up on with a message instead of being rebuilt indefinitely.
 */
internal object TurtlePlaybackStall {
    /**
     * Twice the 5 s the load control needs to leave BUFFERING after a rebuffer: with this much loaded, the player
     * is not waiting for the network. A network stall drains the buffer instead, and stays with upstream's recovery.
     */
    const val STARVED_BUFFER_AHEAD_MS = 10_000L

    /** A second stall this soon after the first, on the same song, means its replacement failed too. */
    const val REPEAT_WINDOW_MS = 60_000L

    /** Playing this far past the first stall makes the next one a new problem, as in `PlaybackRecoveryBudget`. */
    const val SETTLED_PROGRESS_MS = 30_000L

    const val STAGE = "replacement_stalled"

    data class Stall(
        val videoId: String?,
        val playbackInstanceId: Long,
        val positionMs: Long,
        val atMs: Long,
    )

    fun starved(
        playbackState: Int,
        bufferedAheadMs: Long,
    ): Boolean = playbackState == Player.STATE_BUFFERING && bufferedAheadMs >= STARVED_BUFFER_AHEAD_MS

    /** Upstream's [shouldMonitorPlaybackProgress], plus a player that buffers with plenty loaded. */
    fun shouldMonitorProgress(
        playWhenReady: Boolean,
        suppressionReason: Int,
        playbackState: Int,
        transitionPending: Boolean,
        offloadRequested: Boolean,
        bufferedAheadMs: Long,
    ): Boolean =
        shouldMonitorPlaybackProgress(playWhenReady, suppressionReason, playbackState, transitionPending, offloadRequested) ||
            (
                playWhenReady && suppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && !transitionPending &&
                    starved(playbackState, bufferedAheadMs)
            )

    /**
     * True when [current] is the same song stalling again on a different player (the recovery's replacement),
     * soon after [previous] and before playing [SETTLED_PROGRESS_MS] past it.
     */
    fun stalledAgain(
        previous: Stall?,
        current: Stall,
    ): Boolean =
        previous != null && current.videoId != null && previous.videoId == current.videoId &&
            previous.playbackInstanceId != current.playbackInstanceId &&
            current.atMs - previous.atMs in 0L..REPEAT_WINDOW_MS &&
            current.positionMs - previous.positionMs < SETTLED_PROGRESS_MS

    /**
     * The failure to report once a replacement stalled too. Not recoverable, so `MusicService` skips the song, or
     * stops with its error when auto-skip is off, rather than rebuilding the player again.
     */
    fun giveUp(
        context: Context,
        stall: Stall,
        cause: Throwable,
        resumePlayback: Boolean,
    ): PlaybackFailure {
        PlaybackEventLog.warn(
            PlaybackEventKind.RECOVERY,
            "Android playback stalled again after its replacement; giving up on the song.",
            videoId = stall.videoId,
            details = mapOf("playbackPositionMs" to stall.positionMs.toString()),
        )
        // Shell's snackbar: upstream's PlaybackSnackbarEvents only reach the app root Shell covers.
        ShellSnackbar.show(
            context.getString(R.string.playback_error_message, context.getString(R.string.playback_unable_to_play_queued_track)),
        )
        return giveUpFailure(stall, cause, resumePlayback)
    }

    fun giveUpFailure(
        stall: Stall,
        cause: Throwable,
        resumePlayback: Boolean,
    ): PlaybackFailure =
        PlaybackFailure(
            stage = STAGE,
            message = "Playback stalled again after recovery",
            cause = cause,
            sourceName = "Media3",
            videoId = stall.videoId,
            playbackInstanceId = stall.playbackInstanceId,
            playbackPositionMs = stall.positionMs,
            resumePlayback = resumePlayback,
            isMediaSourceFailure = false,
            category = PlaybackFailureCategory.PLAYABILITY,
        )
}
