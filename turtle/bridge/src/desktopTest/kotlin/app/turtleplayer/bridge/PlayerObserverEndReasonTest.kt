package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.ListeningSessionTracker
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackError
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How a song ended, for changes to the next one that come without an end-of-track event: a crossfade,
 * the next button and a skip past a broken song all look alike in the player's flows. Only what the
 * listener did may count against a song.
 */
class PlayerObserverEndReasonTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun song(id: String, seconds: Long? = 200) =
        SongItem(id = id, title = "Title $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = seconds)

    /** A player under test control. [replacements] counts queue commands, as desktop's does; 0 means it has no counter. */
    private class Player(queue: List<SongItem>, index: Int = 0) : PlaybackController {
        val shown = MutableStateFlow(PlaybackUiState(currentSong = queue[index], isPlaying = true, queue = queue, currentQueueIndex = index))
        override val state: StateFlow<PlaybackUiState> = shown
        val replacements = AtomicLong(0)
        override val explicitPlaybackGeneration: Long get() = replacements.get()
        val position = AtomicLong(0)
        val reads = AtomicInteger(0)

        override fun currentPositionMs(): Long = position.get().also { reads.incrementAndGet() }

        override fun play(song: SongItem, queue: List<SongItem>, songsOnly: Boolean) = Unit

        override fun shuffleQueue(songs: List<SongItem>, queueTitle: String?, songsOnly: Boolean) = Unit

        override fun togglePlayPause() = Unit

        override fun seekTo(positionMs: Long) = Unit

        override fun skipToNext() = Unit

        override fun skipToPrevious() = Unit

        override fun setPlaybackSpeed(speed: Float) = Unit

        override fun startRadio(song: SongItem) = Unit

        override fun playNext(songs: List<SongItem>) = Unit

        override fun addToQueue(songs: List<SongItem>) = Unit
    }

    private inner class Bench(val player: Player) {
        val store = InMemoryPlayEventStore()
        val now = AtomicLong(1_000_000)
        var shell: PlaybackController? = player
        val current = MutableStateFlow<SongItem?>(null)
        val observer =
            PlayerObserver(
                ListeningSessionTracker(store, clock = Clock { now.get() }),
                controller = { shell },
                isBookChapter = { false },
                spokenReady = {},
            )

        suspend fun start() {
            observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
            change(player.state.value.currentQueueIndex)
        }

        /** Two more reads of the player, so what it shows now has been taken in. */
        suspend fun seen() {
            val from = player.reads.get()
            withTimeout(10_000) { while (player.reads.get() < from + 2) delay(10) }
        }

        /** The song has played to [positionMs], after [heardMs] of listening. */
        suspend fun at(positionMs: Long, heardMs: Long = positionMs) {
            now.addAndGet(heardMs)
            player.position.set(positionMs)
            seen()
        }

        /** The player moves to queue entry [index], with no end-of-track event. */
        suspend fun change(index: Int) {
            val next = player.shown.value.queue[index]
            player.shown.value = player.shown.value.copy(currentSong = next, currentQueueIndex = index, durationMs = 0)
            player.position.set(0)
            current.value = next
            withTimeout(5_000) { while (observer.currentSong()?.id != next.id) delay(5) }
        }

        suspend fun ends(): List<EndReason> = store.since(0).map { it.endReason }
    }

    private fun bench(queue: List<SongItem>, index: Int = 0, commands: Long = 0, block: suspend Bench.() -> Unit) =
        runBlocking {
            val bench = Bench(Player(queue, index).also { it.replacements.set(commands) })
            bench.start()
            bench.block()
        }

    @Test
    fun leavingAShortTrackEarlyIsNotFinishingIt() =
        bench(listOf(song("a", 15), song("b"))) {
            at(3_000)
            change(1)
            assertEquals(listOf(EndReason.UNKNOWN), ends()) // a long crossfade or the next button: can't tell
        }

    @Test
    fun aShortTrackCrossfadedNearItsEndIsFinished() =
        bench(listOf(song("a", 30), song("b"))) {
            at(22_000)
            change(1)
            assertEquals(listOf(EndReason.COMPLETED), ends())
        }

    @Test
    fun aConfirmedNextInTheLastSecondsIsASkip() =
        bench(listOf(song("a", 60), song("b")), commands = 4) {
            at(46_000)
            player.replacements.incrementAndGet()
            change(1)
            assertEquals(listOf(EndReason.SKIPPED), ends())
        }

    @Test
    fun aConfirmedNextMidSongIsASkip() =
        bench(listOf(song("a"), song("b")), commands = 4) {
            at(60_000)
            player.replacements.incrementAndGet()
            change(1)
            assertEquals(listOf(EndReason.SKIPPED), ends())
        }

    @Test
    fun theLastBitCutShortAfterDoubleSpeedIsNotASkip() =
        bench(listOf(song("a"), song("b")), commands = 4) {
            at(190_000, heardMs = 95_000)
            player.replacements.incrementAndGet()
            change(1)
            assertEquals(listOf(EndReason.UNKNOWN), ends())
        }

    @Test
    fun aCrossfadeOfASongWhoseLengthCameFromThePlayerIsFinished() =
        bench(listOf(song("a", null), song("b"))) {
            player.shown.value = player.shown.value.copy(durationMs = 100_000)
            at(88_000)
            change(1)
            assertEquals(listOf(EndReason.COMPLETED), ends())
        }

    @Test
    fun aSongOfUnknownLengthIsLeftUnclassified() =
        bench(listOf(song("a", null), song("b"))) {
            at(60_000)
            change(1)
            assertEquals(listOf(EndReason.UNKNOWN), ends())
        }

    @Test
    fun seekingNearTheEndAndLettingItRunOutIsNotASkip() =
        bench(listOf(song("a"), song("b")), commands = 4) {
            at(20_000)
            at(195_000, heardMs = 2_000)
            change(1)
            assertEquals(listOf(EndReason.COMPLETED), ends())
        }

    /** b plays twice in the queue, and is passed before the observer has read the player again. */
    @Test
    fun aRepeatedSongIsJudgedByTheEntryThatPlayed() =
        bench(listOf(song("b"), song("x"), song("a"), song("b"), song("c")), index = 2) {
            at(60_000)
            change(3)
            now.addAndGet(500)
            change(4)
            assertEquals(listOf(EndReason.SKIPPED, EndReason.SKIPPED), ends())
        }

    /** Sped up with Shell gone, so nothing but the clock says how far the song got. */
    @Test
    fun aCrossfadeAtHighSpeedWithoutShellIsNotASkip() =
        bench(listOf(song("a", 36), song("b"))) {
            player.shown.value = player.shown.value.copy(playbackSpeed = 4f)
            at(12_000)
            shell = null
            delay(2_500)
            now.addAndGet(2_500)
            change(1)
            assertEquals(listOf(EndReason.COMPLETED), ends())
        }

    /** Desktop skips a broken song without a command of the listener's, even one that had been playing. */
    @Test
    fun aBrokenSongThePlayerSkippedIsNotASkip() =
        bench(listOf(song("a"), song("b")), commands = 4) {
            at(60_000)
            change(1)
            assertEquals(listOf(EndReason.UNKNOWN), ends())
        }

    @Test
    fun aSongThatWasReconnectingWhenItWasLeftIsNotASkip() =
        bench(listOf(song("a"), song("b"), song("c"))) {
            at(60_000)
            player.shown.value = player.shown.value.copy(isReconnecting = true)
            seen()
            change(1)
            player.shown.value = player.shown.value.copy(isReconnecting = false)
            at(60_000)
            player.shown.value = player.shown.value.copy(error = PlaybackError.STREAM_UNAVAILABLE)
            seen()
            change(2)
            assertEquals(listOf(EndReason.UNKNOWN, EndReason.UNKNOWN), ends())
        }

    /** Phones have no command counter: a plain Next mid-song still counts there. */
    @Test
    fun aNextWithoutACommandCounterIsStillASkip() =
        bench(listOf(song("a"), song("b"))) {
            at(60_000)
            change(1)
            assertEquals(listOf(EndReason.SKIPPED), ends())
        }
}
