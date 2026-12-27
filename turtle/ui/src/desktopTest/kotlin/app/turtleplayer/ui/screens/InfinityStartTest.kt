package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.HiddenSet
import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QUEUE_SOURCE_AUTO_MIX
import com.metrolist.shared.ui.playback.PlaybackUiState
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a mix counts as started, and when the listener has moved on instead. */
class InfinityStartTest {
    private fun song(id: String, source: String? = null) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180, queueSourceTitle = source)

    private fun state(vararg songs: SongItem, playing: Boolean = true) =
        PlaybackUiState(currentSong = songs.firstOrNull(), queue = songs.toList(), currentQueueIndex = if (songs.isEmpty()) -1 else 0, isPlaying = playing)

    private fun started(queue: List<SongItem>, head: List<SongItem>) =
        runBlocking { ShellQueue.started(FakePlaybackController(queue), head, timeoutMs = 50) }

    @Test
    fun aSongOfTheMixInTheOldQueueIsNotAStart() {
        val head = listOf(song("h0"), song("h1"))
        assertFalse(started(listOf(song("h0"), song("album1"), song("album2")), head))
        assertTrue(started(head, head))
        assertTrue(started(head + song("auto", QUEUE_SOURCE_AUTO_MIX), head), "autoplay behind the head is still the mix")
        assertFalse(started(emptyList(), head))
    }

    @Test
    fun anotherQueueStartedMeanwhileWins() {
        val before = state(song("a"), song("b"))
        assertTrue(startedElsewhere(before, state(song("x"), song("y"))))
        assertFalse(startedElsewhere(before, state(song("a"), song("b"), song("c"))), "songs added behind it are the same queue")
        assertFalse(startedElsewhere(PlaybackUiState(), state(song("x"), playing = false)), "a restored queue is not a choice")
        assertFalse(startedElsewhere(before, PlaybackUiState()))
    }

    @Test
    fun newerCommandWinsEvenBeforePlaybackStateUpdates() {
        val fake = FakePlaybackController(listOf(song("old")), playing = true)
        val player = object : PlaybackController by fake {
            override var playbackCommandGeneration = 10L
        }
        val intent = MixStartIntent(player)
        assertFalse(intent.superseded(player))
        player.playbackCommandGeneration++
        assertTrue(intent.superseded(player))
    }

    @Test
    fun aPausedPlayerWinsButBufferingAloneIsNotAPause() {
        val player = FakePlaybackController(listOf(song("old")), playing = true)
        val intent = MixStartIntent(player)
        player.update { it.copy(isPlaying = false, isReconnecting = true) }
        assertFalse(intent.superseded(player))
        player.update { it.copy(isReconnecting = false) }
        assertTrue(intent.superseded(player))
    }

    @Test
    fun timingSeparatesAcceptanceFromPlayingAndEndsOnlyOnce() = runBlocking {
        val player = FakePlaybackController(listOf(song("private-id")))
        val clock = TestTimeSource()
        val reports = mutableListOf<MixStartReport>()
        val timing = MixStartTiming(clock) { reports += it }
        clock += 20.milliseconds
        timing.lookupFinished()
        clock += 5.milliseconds
        timing.dispatch()
        clock += 30.milliseconds
        timing.accepted()
        player.update { it.copy(isLoading = true) }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { timing.observe(player, setOf("private-id")) }
        timing.finishIfPending()
        assertTrue(reports.isEmpty())
        clock += 80.milliseconds
        player.update { it.copy(isLoading = false, isPlaying = true) }
        job.join()
        timing.finish(MixOutcome.CANCELLED)
        assertEquals(MixStartReport(20, 25, 55, 135, 1, false, MixOutcome.PLAYING), reports.single())
    }

    @Test
    fun timingDoesNotCreditAnotherSongOrAnUnstartedQueue() = runBlocking {
        val player = FakePlaybackController(listOf(song("old")))
        val reports = mutableListOf<MixStartReport>()
        fun timing() = MixStartTiming { reports += it }
        timing().observe(player, setOf("new"))
        timing().observe(player, setOf("old"), timeoutMs = 10)
        timing().finishIfPending()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { timing().observe(player, setOf("old")) }
        job.cancel()
        job.join()
        assertEquals(listOf(MixOutcome.SUPERSEDED, MixOutcome.TIMEOUT, MixOutcome.CANCELLED, MixOutcome.CANCELLED), reports.map { it.outcome })
    }

    @Test
    fun quickPicksComeFirstAndNothingTwice() {
        assertEquals(listOf("q0", "q1"), infinityStarters(emptyList(), listOf(song("q0"), song("q1"), song("q0")), HiddenSet()).map { it.id })
    }
}
