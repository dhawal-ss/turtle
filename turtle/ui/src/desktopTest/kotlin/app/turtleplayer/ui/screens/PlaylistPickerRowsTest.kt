package app.turtleplayer.ui.screens

import com.metrolist.shared.turtle.PickerPlaylist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaylistPickerRowsTest {
    private fun p(id: String, name: String = id) = PickerPlaylist(id, name, songCount = 0, thumbnail = null, contains = false)

    private val a = p("a", "Rock mix")
    private val b = p("b", "Jazz")
    private val c = p("c", "Soft rock")
    private val slot = listOf(a, b, c)

    private fun ids(rows: List<PickerPlaylist>) = rows.map { it.id }

    @Test
    fun noOrderKeepsTheSlotOrder() {
        assertEquals(listOf("a", "b", "c"), ids(pickerRows(slot, null, "")))
    }

    @Test
    fun followsUpstreamsOrder() {
        assertEquals(listOf("c", "a", "b"), ids(pickerRows(slot, listOf("c", "a", "b"), "")))
    }

    @Test
    fun aJustCreatedPlaylistComesFirst() {
        val created = p("new")
        assertEquals(listOf("new", "c", "a", "b"), ids(pickerRows(slot + created, listOf("c", "a", "b"), "")))
    }

    @Test
    fun queryMatchesNamesIgnoringCase() {
        assertEquals(listOf("a", "c"), ids(pickerRows(slot, null, "ROCK")))
    }

    @Test
    fun filterFieldShowsFromEightPlaylists() {
        assertFalse(showsPickerFilter(7, ""))
        assertTrue(showsPickerFilter(8, ""))
    }

    /** A sync dropped the count below eight while a query was typed: the field stays, so it can be cleared. */
    @Test
    fun filterFieldStaysWhileItHoldsAQuery() {
        assertTrue(showsPickerFilter(7, "rock"))
        assertTrue(showsPickerFilter(0, " "))
    }

    @Test
    fun blankQueryKeepsEverything() {
        assertEquals(listOf("a", "b", "c"), ids(pickerRows(slot, null, "")))
        assertEquals(listOf("a", "b", "c"), ids(pickerRows(slot, null, "   ")))
    }
}
