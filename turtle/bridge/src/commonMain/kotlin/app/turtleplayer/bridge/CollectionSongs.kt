package app.turtleplayer.bridge

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import kotlinx.coroutines.CancellationException

/**
 * The playable songs of a library collection, so Shell's Your Library rows can play or queue one
 * without opening it: an album's tracks, an artist's songs, a playlist's songs, or the liked songs
 * for Liked. Unavailable songs are dropped. Null when the item is not a collection Shell can play
 * (podcasts, other built-in playlists), when it has no playable songs, or when loading fails.
 */
internal class CollectionSongs(
    private val liked: suspend () -> List<SongItem>?,
    private val album: suspend (String) -> List<SongItem>?,
    private val playlist: suspend (String) -> List<SongItem>?,
    private val artist: suspend (String) -> List<SongItem>?,
) {
    suspend fun songs(item: YTItem): List<SongItem>? {
        val loaded =
            try {
                when (item) {
                    is AlbumItem -> album(item.id)
                    is ArtistItem -> artist(item.id)
                    is PlaylistItem ->
                        when (BuiltinPlaylist.fromId(item.id)) {
                            BuiltinPlaylist.LIKED -> liked()
                            null -> playlist(item.id)
                            else -> null
                        }
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("could not load the songs of ${item.id}", e)
                null
            }
        return loaded?.filter { !it.isUnavailable }?.takeIf { it.isNotEmpty() }
    }
}
