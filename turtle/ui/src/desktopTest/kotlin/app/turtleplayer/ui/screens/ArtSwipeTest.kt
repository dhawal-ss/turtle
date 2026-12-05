package app.turtleplayer.ui.screens

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.RepeatMode
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Swiping the phone player's cover: the covers beside it are the songs the swipe really plays (as Up
 * next and the Previous button would), and only a long enough drag or a flick toward a song skips.
 */
class ArtSwipeTest {
    private fun song(id: String) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    private val queue = listOf(song("a"), song("b"), song("c"))

    private fun at(index: Int, repeat: RepeatMode = RepeatMode.OFF, suggestions: List<SongItem> = emptyList()) =
        PlaybackUiState(currentSong = queue[index], queue = queue, currentQueueIndex = index, repeatMode = repeat, suggestedTracks = suggestions)

    @Test
    fun midQueueTheCoversBesideAreTheEntriesBeforeAndAfter() {
        assertEquals(ArtPeek(previous = queue[0], next = queue[2]), artPeek(at(1), positionMs = 1_000))
    }

    @Test
    fun theFirstSongHasNothingBeforeItUnlessTheQueueRepeats() {
        assertNull(artPeek(at(0), positionMs = 1_000).previous)
        assertEquals(queue[2], artPeek(at(0, RepeatMode.ALL), positionMs = 1_000).previous)
        // The mode the player shows wins over the state's (phones read it from the view model).
        assertEquals(queue[2], artPeek(at(0), positionMs = 1_000, repeat = RepeatMode.ALL).previous)
    }

    @Test
    fun pastThreeSecondsSwipingBackReplaysTheSong() {
        assertEquals(queue[1], artPeek(at(1), positionMs = 4_000).previous)
        assertEquals(queue[0], artPeek(at(0), positionMs = 4_000).previous)
    }

    @Test
    fun theLastSongGoesToTheStartUnderRepeatAllOrToTheFirstSuggestion() {
        assertNull(artPeek(at(2), positionMs = 1_000).next)
        assertEquals(queue[0], artPeek(at(2, RepeatMode.ALL), positionMs = 1_000).next)
        val suggested = song("s")
        assertEquals(suggested, artPeek(at(2, suggestions = listOf(suggested)), positionMs = 1_000).next)
    }

    @Test
    fun noCurrentEntryMeansNothingToSwipeTo() {
        assertEquals(ArtPeek(null, null), artPeek(PlaybackUiState(queue = queue, currentQueueIndex = -1), positionMs = 0))
        assertEquals(ArtPeek(null, null), artPeek(PlaybackUiState(), positionMs = 0))
    }

    @Test
    fun aLongDragOrAFlickTowardASongSkips() {
        val distance = 1_000f
        val minPx = 120f
        val fling = 2_400f
        val both = ArtPeek(previous = queue[0], next = queue[2])
        assertEquals(ArtSwipe.NEXT, artSwipeOutcome(-0.35f * distance, 0f, distance, minPx, fling, both))
        assertEquals(ArtSwipe.NONE, artSwipeOutcome(-0.1f * distance, -100f, distance, minPx, fling, both))
        assertEquals(ArtSwipe.NEXT, artSwipeOutcome(-minPx, -2 * fling, distance, minPx, fling, both))
        // A flick shorter than the minimum is a tap gone sideways, not a skip.
        assertEquals(ArtSwipe.NONE, artSwipeOutcome(-minPx / 2, -2 * fling, distance, minPx, fling, both))
        assertEquals(ArtSwipe.PREVIOUS, artSwipeOutcome(0.35f * distance, 0f, distance, minPx, fling, both))
        assertEquals(ArtSwipe.NONE, artSwipeOutcome(-0.35f * distance, 0f, distance, minPx, fling, both.copy(next = null)))
        assertEquals(ArtSwipe.NONE, artSwipeOutcome(0.5f * distance, 2 * fling, distance, minPx, fling, both.copy(previous = null)))
    }

    @Test
    fun aDragTowardASideWithNothingThereOnlyGives() {
        val onlyNext = ArtPeek(previous = null, next = queue[2])
        assertEquals(-40f, artDrag(0f, -40f, onlyNext))
        assertEquals(10f, artDrag(0f, 40f, onlyNext))
        // Back toward the middle follows the finger.
        assertEquals(5f, artDrag(10f, -5f, onlyNext))
        // Never past the next cover's place.
        assertEquals(-100f, artDrag(-90f, -40f, onlyNext, limit = 100f))
    }
}
