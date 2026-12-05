package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.NotLearnedEntry
import app.turtleplayer.bridge.NotLearnedKind
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Don't learn from this" is offered only in the menu it was armed for, and Settings groups what is left out. */
class NotLearnedTest {
    private var now = 1_000L
    private val latch = LearnMenuLatch({ now })
    private val song = SongItem(id = "s1", title = "Lullaby", thumbnail = null, artists = listOf(ArtistTiny(null, "Sleepy Band")), album = null, duration = 180)

    @Test
    fun theArmedTargetGoesToTheMatchingMenuOnce() {
        latch.arm(LearnTarget.Song(song))
        assertEquals(LearnTarget.Song(song), latch.claim("Lullaby"))
        assertNull(latch.claim("Lullaby"), "a second menu got it too")
    }

    @Test
    fun anotherMenuOrALateOneGetsNothing() {
        latch.arm(LearnTarget.Playlist("PL1", "Kids", null))
        assertNull(latch.claim("Lullaby"))
        assertNull(latch.claim("Kids"), "the first menu to open consumes it")

        latch.arm(LearnTarget.Playlist("PL1", "Kids", null))
        now += 3_001
        assertNull(latch.claim("Kids"))

        latch.arm(LearnTarget.Playlist("PL1", "Kids", null))
        latch.disarm()
        assertNull(latch.claim("Kids"))
    }

    private val entries =
        listOf(
            NotLearnedEntry(NotLearnedKind.SONG, "meta:sleepy band|lullaby", "Lullaby", "Sleepy Band", leftOut = 3),
            NotLearnedEntry(NotLearnedKind.PLAYLIST, "PL1", "Kids", leftOut = 0),
            NotLearnedEntry(NotLearnedKind.SONG, "meta:loud band|anthem", "Anthem", "Loud Band"),
            NotLearnedEntry(NotLearnedKind.PLAYLIST, "PL2", "Party"),
        )

    @Test
    fun groupsKeepTheirOrder() {
        val (playlists, songs) = notLearnedGroups(entries)
        assertEquals(listOf("PL1", "PL2"), playlists.map { it.key })
        assertEquals(listOf("Lullaby", "Anthem"), songs.map { it.title })
    }

    @Test
    fun matchesByKindAndKey() {
        assertTrue(isNotLearned(entries, NotLearnedKind.PLAYLIST, "PL1"))
        assertFalse(isNotLearned(entries, NotLearnedKind.SONG, "PL1"))
        assertFalse(isNotLearned(entries, NotLearnedKind.PLAYLIST, "PL3"))
        assertTrue(isNotLearned(entries, NotLearnedKind.SONG, "meta:loud band|anthem"))
        assertFalse(isNotLearned(emptyList(), NotLearnedKind.SONG, "meta:loud band|anthem"))
    }
}
