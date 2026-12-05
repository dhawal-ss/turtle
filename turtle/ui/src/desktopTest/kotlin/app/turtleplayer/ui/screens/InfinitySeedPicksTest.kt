package app.turtleplayer.ui.screens

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a playlist or album seeds an Infinity Mix with, and the order the sheet and Settings save picks in. */
class InfinitySeedPicksTest {
    private fun song(id: String) = SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    @Test
    fun aSeedSampleSpreadsThroughTheCollection() {
        val songs = List(40) { song("s$it") }
        val sample = infinitySeedSample(songs)
        assertEquals(8, sample.size)
        assertEquals("s0", sample.first().id, "the first song leads")
        // Evenly spaced: every fifth song of forty.
        assertEquals((0 until 40 step 5).map { "s$it" }, sample.map { it.id })
        assertTrue(sample.last().id != "s7", "the sample stopped at the top of the list")
    }

    @Test
    fun aSeedSampleIsCappedAndDistinct() {
        val short = listOf(song("a"), song("b"), song("a"), song("c"))
        assertEquals(listOf("a", "b", "c"), infinitySeedSample(short).map { it.id })
        val many = List(30) { song("s${it % 12}") }
        val sample = infinitySeedSample(many, max = 5)
        assertEquals(5, sample.size)
        assertEquals(sample.size, sample.distinctBy { it.id }.size)
        assertEquals(emptyList(), infinitySeedSample(emptyList()))
        assertEquals(emptyList(), infinitySeedSample(short, max = 0))
    }

    @Test
    fun picksNotOnShowKeepTheirSavedPlace() {
        // Settings shows Turtle's own chips; the listener's YouTube picks are not among them.
        val shown = listOf("pop", "rock", "jazz")
        val saved = listOf("yt:00000000000000aa", "rock", "yt:00000000000000bb")
        val picks = setOf("jazz", "rock", "yt:00000000000000aa", "yt:00000000000000bb")
        assertEquals(listOf("rock", "jazz", "yt:00000000000000aa", "yt:00000000000000bb"), orderedInfinityPicks(shown, picks, saved))
    }

    @Test
    fun unpickedIdsAreDropped() {
        val shown = listOf("pop", "rock")
        val saved = listOf("pop", "yt:00000000000000aa")
        // The listener unticked pop and the YouTube pick, and ticked a new one not yet saved.
        val picks = setOf("rock", "yt:00000000000000cc")
        assertEquals(listOf("rock", "yt:00000000000000cc"), orderedInfinityPicks(shown, picks, saved))
    }
}
