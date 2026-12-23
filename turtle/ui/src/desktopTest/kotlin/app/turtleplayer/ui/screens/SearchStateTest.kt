package app.turtleplayer.ui.screens

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchStateTest {
    private fun song(id: String, title: String) = SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, "X")), album = null, duration = 1)

    private val artist = ArtistItem("ar", "Beyoncé", null)

    @Test
    fun anExactNameIgnoresCaseAccentsAndSpacingAndPrefersTheArtist() {
        val items = listOf(song("s", "Beyonce"), AlbumItem(id = "al", title = "BEYONCÉ", thumbnail = null, artists = emptyList()), artist)
        assertEquals("ar", exactMatch("  beyonce ", items)?.id)
        assertEquals("al", exactMatch("beyonce", items.take(2))?.id)
        assertNull(exactMatch("beyonc", items), "a prefix is not the name")
        assertNull(exactMatch("  ", items))
    }

    private fun outcome(
        hasResults: Boolean = false, searching: Boolean = false, localPending: Boolean = false, connected: Boolean = true,
        failed: Boolean = false, landedOffline: Boolean = false, hidden: Boolean = false, filtered: Boolean = false,
    ) = searchOutcome(hasResults, searching, localPending, connected, failed, landedOffline, hidden, filtered)

    @Test
    fun everyEmptyPageHasItsOwnReason() {
        assertEquals(SearchOutcome.RESULTS, outcome(hasResults = true, searching = true, connected = false, failed = true))
        assertEquals(SearchOutcome.SEARCHING, outcome(searching = true))
        assertEquals(SearchOutcome.SEARCHING, outcome(localPending = true, connected = false))
        assertEquals(SearchOutcome.OFFLINE, outcome(connected = false, failed = true))
        assertEquals(SearchOutcome.NO_ANSWER, outcome(failed = true, filtered = true))
        assertEquals(SearchOutcome.ASKED_OFFLINE, outcome(landedOffline = true))
        assertEquals(SearchOutcome.HIDDEN, outcome(hidden = true, filtered = true))
        assertEquals(SearchOutcome.NO_MATCH_IN_FILTER, outcome(filtered = true))
        assertEquals(SearchOutcome.NO_MATCH, outcome())
    }

    @Test
    fun aHeldLocalPageKeepsItsRowsAndGainsTheRestOnce() {
        val local = listOf(SearchSummary("", listOf(song("a", "A")), isTopResult = true), SearchSummary("Songs", listOf(song("b", "B"))))
        val online =
            listOf(
                SearchSummary("", listOf(artist), isTopResult = true),
                SearchSummary("Songs", listOf(song("a", "A"), song("b", "B"), song("c", "C"))),
                SearchSummary("Artists", listOf(ArtistItem("ar2", "Other", null))),
            )
        val page = keepLocalAbove(local, online)
        assertEquals(local, page.take(2))
        assertEquals(listOf(listOf("ar", "ar2"), listOf("c")), page.drop(2).map { s -> s.items.map { it.id } })
        assertEquals(1, page.count { it.isTopResult })
    }
}
