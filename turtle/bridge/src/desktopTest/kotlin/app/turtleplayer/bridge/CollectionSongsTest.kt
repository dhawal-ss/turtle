package app.turtleplayer.bridge

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CollectionSongsTest {
    private fun song(id: String, unavailable: Boolean = false) =
        SongItem(id = id, title = id, thumbnail = null, artists = emptyList(), album = null, isUnavailable = unavailable)

    /** Records which loader ran with which id; each returns [result] or throws [error]. */
    private class Calls(val result: List<SongItem>? = listOf(SongItem("s1", "s1", null, emptyList(), null)), val error: Throwable? = null) {
        val log = mutableListOf<String>()

        private fun answer(entry: String): List<SongItem>? {
            log += entry
            error?.let { throw it }
            return result
        }

        val loader =
            CollectionSongs(
                liked = { answer("liked") },
                album = { answer("album:$it") },
                playlist = { answer("playlist:$it") },
                artist = { answer("artist:$it") },
            )
    }

    @Test
    fun anAlbumLoadsItsTracks() = runTest {
        val calls = Calls()
        assertEquals(listOf("s1"), calls.loader.songs(AlbumItem("MPREb_1", "Album", null, emptyList()))?.map { it.id })
        assertEquals(listOf("album:MPREb_1"), calls.log)
    }

    @Test
    fun anArtistLoadsTheirSongs() = runTest {
        val calls = Calls()
        assertEquals(listOf("s1"), calls.loader.songs(ArtistItem("UC1", "Artist", null))?.map { it.id })
        assertEquals(listOf("artist:UC1"), calls.log)
    }

    @Test
    fun likedSongsLoadTheLikedSetNotAPlaylist() = runTest {
        val calls = Calls()
        assertEquals(listOf("s1"), calls.loader.songs(PlaylistItem(BuiltinPlaylist.LIKED.id, "Liked Songs", null))?.map { it.id })
        assertEquals(listOf("liked"), calls.log)
    }

    @Test
    fun otherBuiltinPlaylistsLoadNothing() = runTest {
        val calls = Calls()
        assertNull(calls.loader.songs(PlaylistItem(BuiltinPlaylist.DOWNLOADED.id, "Downloaded", null)))
        assertEquals(emptyList<String>(), calls.log)
    }

    @Test
    fun aYouTubePlaylistLoadsItsSongs() = runTest {
        val calls = Calls()
        assertEquals(listOf("s1"), calls.loader.songs(PlaylistItem("PL123", "Road trip", null))?.map { it.id })
        assertEquals(listOf("playlist:PL123"), calls.log)
    }

    @Test
    fun unavailableSongsAreDropped() = runTest {
        val calls = Calls(result = listOf(song("a"), song("gone", unavailable = true), song("b")))
        assertEquals(listOf("a", "b"), calls.loader.songs(PlaylistItem("PL1", "Mix", null))?.map { it.id })
    }

    @Test
    fun nothingPlayableIsNull() = runTest {
        assertNull(Calls(result = listOf(song("gone", unavailable = true))).loader.songs(PlaylistItem("PL1", "Mix", null)))
        assertNull(Calls(result = emptyList()).loader.songs(AlbumItem("MPREb_1", "Album", null, emptyList())))
        assertNull(Calls(result = null).loader.songs(AlbumItem("MPREb_1", "Album", null, emptyList())))
    }

    @Test
    fun aFailingLoaderIsNull() = runTest {
        assertNull(Calls(error = IllegalStateException("offline")).loader.songs(PlaylistItem("PL1", "Mix", null)))
    }

    @Test
    fun cancellationPropagates() = runTest {
        assertFailsWith<CancellationException> {
            Calls(error = CancellationException("left")).loader.songs(PlaylistItem("PL1", "Mix", null))
        }
    }

    @Test
    fun aPodcastIsNotACollection() = runTest {
        val calls = Calls()
        assertNull(calls.loader.songs(PodcastItem("MPSP1", "Show", null)))
        assertEquals(emptyList<String>(), calls.log)
    }
}
