package com.metrolist.android.playback

import androidx.media3.common.Player
import com.metrolist.shared.playback.PlaybackProgressWatchdog
import com.metrolist.shared.playback.PlaybackRecoveryPolicy
import com.metrolist.shared.playback.shouldSkipAfterPlaybackFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurtlePlaybackStallTest {
    private fun monitored(
        playbackState: Int,
        bufferedAheadMs: Long,
        playWhenReady: Boolean = true,
        suppressionReason: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        transitionPending: Boolean = false,
    ) = TurtlePlaybackStall.shouldMonitorProgress(
        playWhenReady = playWhenReady,
        suppressionReason = suppressionReason,
        playbackState = playbackState,
        transitionPending = transitionPending,
        offloadRequested = false,
        bufferedAheadMs = bufferedAheadMs,
    )

    @Test
    fun bufferingWithPlentyLoadedIsWatchedLikeAFrozenReadyPlayer() {
        // 6 December, "Guayaba": BUFFERING at 61.6 s with audio loaded to 82.2 s.
        assertTrue(monitored(Player.STATE_BUFFERING, bufferedAheadMs = 82_201L - 61_621L))
        assertTrue(monitored(Player.STATE_READY, bufferedAheadMs = 0L))
    }

    @Test
    fun bufferingThatWaitsForTheNetworkIsLeftToUpstreamRecovery() {
        assertFalse(monitored(Player.STATE_BUFFERING, bufferedAheadMs = 0L))
        assertFalse(monitored(Player.STATE_BUFFERING, bufferedAheadMs = 5_000L))
        assertFalse(monitored(Player.STATE_BUFFERING, bufferedAheadMs = TurtlePlaybackStall.STARVED_BUFFER_AHEAD_MS - 1))
    }

    @Test
    fun aStarvedPlayerIsNotWatchedWhenItShouldNotBePlaying() {
        assertFalse(monitored(Player.STATE_BUFFERING, 20_000L, playWhenReady = false))
        assertFalse(
            monitored(
                Player.STATE_BUFFERING,
                20_000L,
                suppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
            ),
        )
        assertFalse(monitored(Player.STATE_BUFFERING, 20_000L, transitionPending = true))
    }

    @Test
    fun theWatchdogReportsAStarvedPlayerAfterItsTimeout() {
        val watchdog = PlaybackProgressWatchdog()
        val expect = monitored(Player.STATE_BUFFERING, bufferedAheadMs = 20_580L)
        var timedOut = false
        var now = 0L
        while (now <= 12_000L) {
            timedOut = watchdog.observe(7L, 61_621L, 210_000L, expect, now) || timedOut
            now += 500L
        }
        assertTrue(timedOut)
        assertFalse("reported once per stall", watchdog.observe(7L, 61_621L, 210_000L, expect, now))
    }

    private val first = TurtlePlaybackStall.Stall("guayaba", playbackInstanceId = 7L, positionMs = 60_797L, atMs = 100_000L)

    @Test
    fun theReplacementStallingAtTheSameSpotGivesUp() {
        val again = TurtlePlaybackStall.Stall("guayaba", playbackInstanceId = 8L, positionMs = 61_621L, atMs = 115_000L)
        assertTrue(TurtlePlaybackStall.stalledAgain(first, again))
    }

    @Test
    fun aFirstStallIsRecoveredNormally() {
        val stall = first.copy(atMs = 115_000L)
        assertFalse(TurtlePlaybackStall.stalledAgain(null, stall))
        assertFalse("no replacement yet", TurtlePlaybackStall.stalledAgain(first, stall))
        val replacement = stall.copy(playbackInstanceId = 9L)
        assertFalse("another song", TurtlePlaybackStall.stalledAgain(first, replacement.copy(videoId = "hasta-la-raiz")))
        assertFalse("unknown song", TurtlePlaybackStall.stalledAgain(first.copy(videoId = null), replacement.copy(videoId = null)))
    }

    @Test
    fun aReplacementThatPlayedOnOrALaterStallStartsAgain() {
        val replacement = first.copy(playbackInstanceId = 8L)
        assertFalse(
            "played 30 s past the first stall",
            TurtlePlaybackStall.stalledAgain(first, replacement.copy(positionMs = 60_797L + 30_000L, atMs = 145_000L)),
        )
        assertFalse(
            "more than a minute later",
            TurtlePlaybackStall.stalledAgain(first, replacement.copy(positionMs = 62_000L, atMs = 100_000L + 60_001L)),
        )
    }

    @Test
    fun givingUpSkipsTheSongInsteadOfRebuildingThePlayer() {
        val failure =
            TurtlePlaybackStall.giveUpFailure(
                first.copy(playbackInstanceId = 8L),
                IllegalStateException("Playback output stopped advancing"),
                resumePlayback = true,
            )
        assertFalse(PlaybackRecoveryPolicy.canRecover(failure))
        assertEquals(8L, failure.playbackInstanceId)
        assertEquals("guayaba", failure.videoId)
        assertTrue(
            shouldSkipAfterPlaybackFailure(
                autoSkipNextOnError = true,
                wantsPlayback = true,
                networkConnected = true,
                repeatOne = false,
                category = failure.category,
            ),
        )
    }
}
