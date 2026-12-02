package app.turtleplayer.bridge

import com.metrolist.shared.db.entities.Playlist
import com.metrolist.shared.model.PlaylistPickerSort
import com.metrolist.shared.model.SortDirection
import com.metrolist.shared.model.sortedForPlaylistPicker
import com.metrolist.shared.settings.LibrarySorting

/**
 * Upstream's add-to-playlist order as playlist ids, which by default follows the Library's playlist
 * sort (newest first). The lambdas copy upstream's PlaylistChooser (its sortedForPlaylistPicker call)
 * so Shell's sheet matches upstream's; mirror any change made there.
 */
internal fun pickerOrder(
    playlists: List<Playlist>,
    playtimes: Map<String, Long?>,
    sort: PlaylistPickerSort,
    direction: SortDirection,
    librarySorting: LibrarySorting,
    manualOrder: String,
): List<String> =
    playlists.sortedForPlaylistPicker(
        sort,
        direction,
        name = { it.title },
        addedAt = { it.playlist.bookmarkedAt ?: it.playlist.createdAt },
        lastUpdated = { it.playlist.lastUpdateTime },
        songCount = { it.songCount },
        id = { it.playlist.browseId ?: it.id },
        librarySorting = librarySorting,
        manualOrder = manualOrder,
        playtime = { playtimes[it.id] },
    ).map { it.id }
