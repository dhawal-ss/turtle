package app.turtleplayer.ui.screens

import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QUEUE_SOURCE_ADDED_MANUALLY
import com.metrolist.shared.playback.QUEUE_SOURCE_AUTO_MIX
import com.metrolist.shared.playback.QUEUE_SOURCE_RECOMMENDED
import com.metrolist.shared.playback.QueueRemoval
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A mix or Smart Shuffle plays its head at once and appends the rest later: upstream's autoplay,
 * queued in between, must not play before the rest. And a
 * relaunch picks the mix back up only from the queue Shell last started.
 */
class ShellQueueHeadTest {
    private fun song(id: String, source: String? = null) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180, queueSourceTitle = source)

    /** A player that removes queue entries itself, as iOS's does. */
    private class RemovingController(val fake: FakePlaybackController) : PlaybackController by fake {
        override fun removeQueueItems(indices: Set<Int>): QueueRemoval {
            fake.update { s -> s.copy(queue = s.queue.filterIndexed { i, _ -> i !in indices }) }
            return QueueRemoval(emptyList(), emptyList(), 0, 0, false)
        }
    }

    private fun ids(controller: PlaybackController) = controller.state.value.queue.map { it.id }

    @Test
    fun theRestLandsRightBehindTheHeadNotBehindAutoplay() {
        val saved = TurtleUiSlots.desktopExtras
        TurtleUiSlots.desktopExtras = null
        try {
            // The head's first song started; autoplay appended its radio, and the listener queued a song.
            val queue = listOf(
                song("h0"),
                song("h1"),
                song("auto0", QUEUE_SOURCE_AUTO_MIX),
                song("mine", QUEUE_SOURCE_ADDED_MANUALLY),
                song("auto1", QUEUE_SOURCE_AUTO_MIX),
                song("rec0", QUEUE_SOURCE_RECOMMENDED),
            )
            val controller = RemovingController(FakePlaybackController(queue))
            ShellQueue.appendBehindHead(controller, setOf("h0", "h1"), listOf(song("r0"), song("r1")))
            assertEquals(listOf("h0", "h1", "mine", "r0", "r1"), ids(controller))
        } finally {
            TurtleUiSlots.desktopExtras = saved
        }
    }

    @Test
    fun autoplayAlreadyPlayingStays() {
        val queue = listOf(song("h0"), song("h1"), song("auto0", QUEUE_SOURCE_AUTO_MIX), song("auto1", QUEUE_SOURCE_AUTO_MIX))
        // The listener is on the first autoplay song: only the one after it goes.
        assertEquals(setOf(3), autoplayAfterHead(PlaybackUiState(queue = queue, currentQueueIndex = 2), setOf("h0", "h1")))
        // A queue without the head is someone else's: nothing goes.
        assertEquals(emptySet(), autoplayAfterHead(PlaybackUiState(queue = queue, currentQueueIndex = 0), setOf("x")))
    }

    @Test
    fun aRestoredMixIsHandedOverWithoutAutoplaySongs() {
        // The player restored the mix with upstream's radio after it, playing the first radio song.
        val queue = listOf(
            song("anchor"),
            song("m1"),
            song("auto0", QUEUE_SOURCE_AUTO_MIX),
            song("m2", QUEUE_SOURCE_ADDED_MANUALLY),
            song("rec0", QUEUE_SOURCE_RECOMMENDED),
        )
        val restored = resumeQueue("anchor", PlaybackUiState(queue = queue, currentQueueIndex = 2), shellQueue = false)
        assertEquals(listOf("anchor", "m1", "m2"), restored?.ids)
        // The last kept song at or before the playing one.
        assertEquals(1, restored?.currentIndex)
    }

    @Test
    fun aRestoredQueueIsNotResumedWhenItIsNotTheMix() {
        val state = PlaybackUiState(queue = listOf(song("anchor"), song("m1")), currentQueueIndex = 0)
        assertNull(resumeQueue("gone", state, shellQueue = false), "resumed a queue without the anchor")
        assertNull(resumeQueue("anchor", state, shellQueue = true), "resumed over a queue Shell started in this run")
    }

    private fun batch(songs: List<SongItem>) = object : InfinityBatch {
        override val songs = songs

        override suspend fun commit() = songs

        override suspend fun retract(ids: Set<String>) = Unit
    }

    /** Runs [block] with the queue removed through the controller, as on iOS, not desktop's player state. */
    private inline fun withoutDesktopRemove(block: () -> Unit) {
        val saved = TurtleUiSlots.desktopExtras
        TurtleUiSlots.desktopExtras = null
        try {
            block()
        } finally {
            TurtleUiSlots.desktopExtras = saved
        }
    }

    @Test
    fun smartShuffleQueuesItsRestAheadOfAutoplayAndMarksItsPage(): Unit =
        runBlocking {
            withoutDesktopRemove {
                val controller = RemovingController(FakePlaybackController(emptyList()))
                val head = listOf(song("s0"), song("s1"))
                ShellQueue.play(controller, head, "Shuffled", sourceId = "pl1")
                ShellQueue.markSource("pl1", head)
                // Autoplay queued its radio while the recommendations were gathered.
                controller.fake.update { it.copy(queue = it.queue + song("auto0", QUEUE_SOURCE_AUTO_MIX)) }
                val more = listOf(song("r0"), song("r1"))
                ShellSmartShuffle.queueRest(controller, head, more, "Shuffled", "pl1")
                assertEquals(listOf("s0", "s1", "r0", "r1"), ids(controller))
                // On a recommendation, the page still shows its queue as playing.
                controller.fake.update { it.copy(currentSong = more[0], currentQueueIndex = 2) }
                assertTrue(ShellQueue.isSourceActive("pl1", head, controller.state.value), "the page lost its queue")
            }
        }

    @Test
    fun theMixsRestLandsBehindItsOpeningNotBehindAutoplay(): Unit =
        runBlocking {
            withoutDesktopRemove {
                val controller = RemovingController(FakePlaybackController(listOf(song("h0"), song("h1"), song("auto0", QUEUE_SOURCE_AUTO_MIX))))
                val fills = InfinityFills(active = { true }, next = { count, _ -> batch(List(count) { song("m$it") }) })
                fills.fill(controller, 2, setOf("h0", "h1"))
                assertEquals(listOf("h0", "h1", "m0", "m1"), ids(controller))
            }
        }

    @Test
    fun aQueueStartedInThisRunIsNotTakenBackByARestore() {
        val controller = FakePlaybackController(emptyList())
        val playlist = listOf(song("p0"), song("p1"))
        ShellQueue.play(controller, playlist, "Playlist")
        assertFalse(ShellQueue.restore("p0", "Infinity Mix"))
        assertEquals("Playlist", ShellQueue.activeTitle(controller.state.value))
    }
}
