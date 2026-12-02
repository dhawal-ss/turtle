package app.turtleplayer.ui.screens

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QUEUE_SOURCE_ADDED_MANUALLY
import com.metrolist.shared.playback.QUEUE_SOURCE_AUTO_MIX
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Undo of "Added to queue" removes the entry that was added, never the one playing. */
class QueueFeedbackTest {
    private fun song(id: String) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    // a, b (playing), x, c, b
    private val state = PlaybackUiState(
        currentSong = song("b"),
        queue = listOf(song("a"), song("b"), song("x"), song("c"), song("b")),
        currentQueueIndex = 1,
    )

    @Test
    fun playNextFindsOnlyTheEntryRightAfterTheCurrentOne() {
        assertEquals(2, addedQueueIndex(state, "x", next = true))
        assertNull(addedQueueIndex(state, "c", next = true))
    }

    @Test
    fun addToQueueFindsTheLastCopyAfterTheCurrentOne() {
        assertEquals(4, addedQueueIndex(state, "b", next = false))
        assertEquals(3, addedQueueIndex(state, "c", next = false))
    }

    @Test
    fun aSongOnlyBeforeTheCurrentOneIsNotFound() {
        assertNull(addedQueueIndex(state, "a", next = false))
        assertNull(addedQueueIndex(state, "a", next = true))
    }

    @Test
    fun anEmptyQueueFindsNothing() {
        val empty = PlaybackUiState()
        assertNull(addedQueueIndex(empty, "a", next = false))
        assertNull(addedQueueIndex(empty, "a", next = true))
    }

    private fun radio(id: String) = song(id).copy(queueSourceTitle = QUEUE_SOURCE_AUTO_MIX)

    private fun queued(current: Int, vararg songs: SongItem) =
        PlaybackUiState(currentSong = songs[current], queue = songs.toList(), currentQueueIndex = current)

    /** Android puts the copy before autoplay's songs; Undo must not take autoplay's own later copy. */
    @Test
    fun addToQueueFindsTheCopyAndroidPutBeforeAutoplay() {
        val before = listOf(song("a"), song("b"), radio("r1"), radio("a"))
        val after = queued(0, song("a"), song("b"), song("a").copy(queueSourceTitle = QUEUE_SOURCE_ADDED_MANUALLY), radio("r1"), radio("a"))
        assertEquals(2, addedQueueIndex(after, "a", next = false, before))
    }

    /** The copy lands right before autoplay's copy of the same song: told apart by where it came from. */
    @Test
    fun addToQueueTellsTheAddedCopyFromAutoplaysOwnNextToIt() {
        val before = listOf(song("a"), song("b"), radio("a"))
        val after = queued(0, song("a"), song("b"), song("a").copy(queueSourceTitle = QUEUE_SOURCE_ADDED_MANUALLY), radio("a"))
        assertEquals(2, addedQueueIndex(after, "a", next = false, before))
    }

    /** Desktop and iOS append after autoplay's songs, and autoplay may append more behind it before Undo. */
    @Test
    fun addToQueueFindsTheCopyAppendedAfterAutoplay() {
        val before = listOf(song("a"), song("b"), radio("r1"))
        val after = queued(1, song("a"), song("b"), radio("r1"), song("a"), radio("r2"), radio("a"))
        assertEquals(3, addedQueueIndex(after, "a", next = false, before))
    }

    /** A queue that changed in front of the add (a removal) falls back to the last copy. */
    @Test
    fun anEarlierChangeFallsBackToTheLastCopy() {
        val before = listOf(song("a"), song("b"), song("c"))
        val after = queued(0, song("a"), song("c"), song("a"))
        assertEquals(2, addedQueueIndex(after, "a", next = false, before))
    }

    @Test
    fun undoReturnsToTheNearestEarlierCopy() {
        // a, b, a, x (playing): the skip moved past the second a.
        val s = queued(3, song("a"), song("b"), song("a"), song("x"))
        assertEquals(2, returnIndex(s, "a"))
        assertEquals(1, returnIndex(s, "b"))
    }

    @Test
    fun undoStaysWhenTheSongIsStillPlaying() {
        assertNull(returnIndex(queued(1, song("a"), song("b"), song("c")), "b"))
    }

    @Test
    fun undoDoesNotJumpForwardToALaterCopy() {
        assertNull(returnIndex(queued(0, song("x"), song("a")), "a"))
        assertNull(returnIndex(PlaybackUiState(), "a"))
    }
}
