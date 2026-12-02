package app.turtleplayer.bridge

import com.metrolist.shared.db.entities.Playlist
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.model.PlaylistPickerSort
import com.metrolist.shared.model.SortDirection
import com.metrolist.shared.settings.LibraryContentSort
import com.metrolist.shared.settings.LibrarySorting
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class PickerOrderTest {
    private fun day(d: Int) = LocalDateTime(2026, 11, d, 12, 0)

    private fun playlist(
        id: String,
        name: String = id,
        created: LocalDateTime? = null,
        bookmarked: LocalDateTime? = null,
        browseId: String? = null,
        songs: Int = 0,
    ) = Playlist(
        PlaylistEntity(id = id, name = name, browseId = browseId, createdAt = created, lastUpdateTime = created, bookmarkedAt = bookmarked),
        songs,
    )

    // Upstream's defaults: the picker follows the Library, which is Recently added, newest first.
    private val libraryDefault = LibrarySorting(LibraryContentSort.RECENTLY_ADDED, SortDirection.DESCENDING)

    private fun order(
        playlists: List<Playlist>,
        sort: PlaylistPickerSort = PlaylistPickerSort.LIBRARY,
        direction: SortDirection = SortDirection.ASCENDING,
        library: LibrarySorting = libraryDefault,
        playtimes: Map<String, Long?> = emptyMap(),
        manualOrder: String = "",
    ) = pickerOrder(playlists, playtimes, sort, direction, library, manualOrder)

    @Test
    fun defaultsPutTheNewestFirst() {
        // Oldest first, as hook #33 passes them. "local" was never bookmarked, so its creation date counts.
        val playlists =
            listOf(
                playlist("old", created = day(1), bookmarked = day(2)),
                playlist("local", created = day(5), bookmarked = null),
                playlist("new", created = day(3), bookmarked = day(9)),
            )
        assertEquals(listOf("new", "local", "old"), order(playlists))
    }

    @Test
    fun nameSortIgnoresCase() {
        val playlists = listOf(playlist("1", name = "b"), playlist("2", name = "A"), playlist("3", name = "c"))
        assertEquals(listOf("2", "1", "3"), order(playlists, sort = PlaylistPickerSort.NAME, direction = SortDirection.ASCENDING))
    }

    @Test
    fun playtimeSortPutsUnknownPlaytimesLast() {
        val playlists = listOf(playlist("a"), playlist("b"), playlist("c"))
        val library = LibrarySorting(LibraryContentSort.PLAYTIME, SortDirection.DESCENDING)
        assertEquals(listOf("c", "a", "b"), order(playlists, library = library, playtimes = mapOf("a" to 10L, "c" to 99L)))
    }

    @Test
    fun manualSortFollowsTheLibraryOrderByBrowseId() {
        val playlists =
            listOf(
                playlist("LPlocal"),
                playlist("LPsynced", browseId = "PLyoutube"),
                playlist("LPother"),
            )
        // Upstream's stored form (LibraryManualOrder.kt): one TYPE:id per line, keyed by browseId ?: id.
        val stored = "PLAYLIST:PLyoutube\nPLAYLIST:LPother\nPLAYLIST:LPlocal"
        assertEquals(listOf("LPsynced", "LPother", "LPlocal"), order(playlists, sort = PlaylistPickerSort.MANUAL, manualOrder = stored))
    }
}
