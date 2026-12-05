package app.turtleplayer.ui.screens

import app.turtleplayer.ui.screens.SidebarAction.ADD_TO_QUEUE
import app.turtleplayer.ui.screens.SidebarAction.OPEN
import app.turtleplayer.ui.screens.SidebarAction.PLAY
import app.turtleplayer.ui.screens.SidebarAction.PLAY_NEXT
import app.turtleplayer.ui.screens.SidebarAction.SHUFFLE
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PodcastItem
import kotlin.test.Test
import kotlin.test.assertEquals

class SidebarActionsTest {
    private val all = listOf(PLAY, SHUFFLE, PLAY_NEXT, ADD_TO_QUEUE, OPEN)

    @Test
    fun infinityPlaysOrOpens() {
        assertEquals(listOf(PLAY, OPEN), sidebarActions(null, infinity = true))
    }

    @Test
    fun collectionsOfferEverythingInOrder() {
        assertEquals(all, sidebarActions(PlaylistItem(BuiltinPlaylist.LIKED.id, "Liked Songs", null), infinity = false))
        assertEquals(all, sidebarActions(PlaylistItem("PL1", "Road Trip", null), infinity = false))
        assertEquals(all, sidebarActions(AlbumItem("MPREb_1", "Album", null, emptyList()), infinity = false))
        assertEquals(all, sidebarActions(ArtistItem("UC1", "Artist", null), infinity = false))
    }

    @Test
    fun anythingElseOnlyOpens() {
        assertEquals(listOf(OPEN), sidebarActions(PodcastItem("MPSP1", "Show", null), infinity = false))
        assertEquals(listOf(OPEN), sidebarActions(null, infinity = false))
        // Built-in playlists other than Liked aren't loaded in place.
        assertEquals(listOf(OPEN), sidebarActions(PlaylistItem(BuiltinPlaylist.DOWNLOADED.id, "Downloaded", null), infinity = false))
    }
}
