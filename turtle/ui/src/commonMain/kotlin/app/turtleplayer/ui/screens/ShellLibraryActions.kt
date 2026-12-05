package app.turtleplayer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.ShellSnackbar
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** What a Your Library row's menu offers. */
internal enum class SidebarAction { PLAY, SHUFFLE, PLAY_NEXT, ADD_TO_QUEUE, OPEN }

/**
 * The menu of a Your Library row: Infinity plays or opens; a playlist (Liked included), album or
 * artist can also shuffle and queue; anything else (podcasts, other built-in playlists) only opens.
 */
internal fun sidebarActions(item: YTItem?, infinity: Boolean): List<SidebarAction> = when {
    infinity -> listOf(SidebarAction.PLAY, SidebarAction.OPEN)
    item is PlaylistItem -> BuiltinPlaylist.fromId(item.id).let { builtin ->
        if (builtin == null || builtin == BuiltinPlaylist.LIKED) SidebarAction.entries.toList() else listOf(SidebarAction.OPEN)
    }
    item is AlbumItem || item is ArtistItem -> SidebarAction.entries.toList()
    else -> listOf(SidebarAction.OPEN)
}

/**
 * Plays or queues a library collection in place, without opening it. It loads the songs through the
 * bridge, so [loadingKey] names the item loading (rows show a spinner) and repeat taps are ignored.
 */
internal object ShellLibraryActions {
    private val scope = MainScope()

    /** The id of the collection being loaded, or null. Compose state. */
    var loadingKey by mutableStateOf<String?>(null)
        private set

    fun run(
        controller: PlaybackController,
        item: YTItem,
        title: String,
        action: SidebarAction,
        failText: String,
        nextText: String,
        queuedText: String,
    ) {
        if (action == SidebarAction.OPEN || loadingKey == item.id) return
        loadingKey = item.id
        scope.launch {
            try {
                val songs = TurtleBridge.collectionSongs(item)
                if (songs == null) {
                    ShellSnackbar.show(failText)
                    return@launch
                }
                when (action) {
                    SidebarAction.PLAY, SidebarAction.SHUFFLE -> {
                        val order = if (action == SidebarAction.SHUFFLE) songs.shuffled() else songs
                        ShellQueue.play(controller, order, title, sourceId = item.id)
                        ShellQueue.markSource(item.id, order)
                    }
                    SidebarAction.PLAY_NEXT -> {
                        controller.playNext(songs)
                        ShellSnackbar.show(nextText)
                    }
                    SidebarAction.ADD_TO_QUEUE -> {
                        controller.addToQueue(songs)
                        ShellSnackbar.show(queuedText)
                    }
                    SidebarAction.OPEN -> Unit
                }
            } finally {
                if (loadingKey == item.id) loadingKey = null
            }
        }
    }
}
