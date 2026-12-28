package com.metrolist.shared.turtle

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.ui.screens.HomeContentText
import com.metrolist.shared.ui.screens.HomeShelfCache
import com.metrolist.shared.viewmodels.HomeViewModel.HomeUiState
import com.metrolist.shared.viewmodels.PlayerViewModel
import com.metrolist.shared.viewmodels.SearchViewModel.SearchUiState

/**
 * Turtle Player's UI override points (turtle/HOOKS.md). This file is ours: a new file in the
 * upstream tree, so it never conflicts with upstream merges. Each upstream screen calls into it with
 * a single line; when a slot is null, upstream's own UI renders unchanged.
 */
object TurtleUiSlots {
    var home: (@Composable (HomeSlot) -> Unit)? = null
    var search: (@Composable (SearchSlot) -> Unit)? = null
    var miniPlayer: (@Composable (MiniPlayerSlot) -> Unit)? = null
    var player: (@Composable (PlayerSlot) -> Unit)? = null
    var navigation: (@Composable (NavigationSlot) -> Unit)? = null
    var desktopPlayerBar: (@Composable (DesktopPlayerBarSlot) -> Unit)? = null

    /**
     * Replaces upstream's generated Material color scheme everywhere (Shell's palette). Called with
     * `darkTheme`; Shell returns its dark palette whatever the flag (Shell is dark only, so upstream's chrome
     * never shows a light frame around Shell). Returning null keeps upstream's scheme.
     */
    var colorScheme: ((Boolean) -> ColorScheme?)? = null

    /** Type scale for the whole app (upstream screens included); null keeps upstream's. */
    var typography: (@Composable () -> androidx.compose.material3.Typography)? = null

    /** Desktop data Shell's sidebar needs; the desktop app registers it at startup. Non-null means desktop. */
    var desktopLibrary: DesktopLibrarySlot? = null

    /** Desktop player services for Shell's panels (lyrics, queue edits, sleep timer); null on phones. */
    var desktopExtras: DesktopPlayerExtras? = null

    /** Closes the desktop app the way its own window does: the window first, then what it plays and saves. Null on phones. */
    var desktopQuit: (() -> Unit)? = null

    /** Shell's add-to-playlist sheet in place of upstream's chooser (phones); null keeps upstream's. */
    var playlistPicker: (@Composable (PlaylistPickerSlot) -> Unit)? = null

    /** Shell pages in place of upstream's shared screens (phone and desktop); null keeps upstream's. */
    var playlistPage: (@Composable (PlaylistPageSlot) -> Unit)? = null
    var albumPage: (@Composable (AlbumPageSlot) -> Unit)? = null
    var artistPage: (@Composable (ArtistPageSlot) -> Unit)? = null
    var libraryPage: (@Composable (LibraryPageSlot) -> Unit)? = null
    var podcastPage: (@Composable (PodcastPageSlot) -> Unit)? = null

    /**
     * Shell's listening page in place of upstream's statistics screen, on every platform and from
     * every way in (the account menu on phones, the sidebar on desktop). Turtle's own event log
     * records more than upstream's history table does, so two pages would show two sets of figures
     * for the same listening; null keeps upstream's.
     */
    var statisticsPage: (@Composable (StatisticsPageSlot) -> Unit)? = null

    /** True hides upstream's "support the Metrolist developers" launch prompt. */
    var hideSupportPrompt: Boolean = false

    /** True drops the "GPL-3.0 MetrolistGroup" line under the account menu; the licence stays on About. */
    var hideAccountMenuLicense: Boolean = false

    /**
     * True scraps upstream's Listen Together (product owner, 20 Nov 2026): `Settings.listenTogetherEnabled`
     * reads false, which stops the manager connecting, auto-joining or notifying and hides upstream's own
     * gated entry points (tabs, menus, deep links); the Integrations page and the large-screen rail drop it
     * too. Snapshot state, so a manager already running sees the change and disconnects.
     */
    var hideListenTogether by mutableStateOf(false)

    /** Shell's dialog card for every upstream `AlertDialog` (title, text, actions are upstream's); null keeps upstream's. */
    var dialog: (@Composable (DialogSlot) -> Unit)? = null

    /** While true, upstream's full player shows instead of ours (Shell hands over for lyrics, queue, more). */
    var showUpstreamPlayer by mutableStateOf(false)

    /** Shell's Settings (and Integrations) drawn from upstream's settings registry; null keeps upstream's. */
    var settingsScreen: (@Composable (SettingsScreenSlot) -> Unit)? = null

    /** Shell's look for upstream's media menus (sheets and context menus); null keeps upstream's. */
    var menuHeader: (@Composable (MenuHeaderSlot) -> Unit)? = null
    var menuPrimaryActions: (@Composable (MenuActionsSlot) -> Unit)? = null
    var menuActionGroup: (@Composable (MenuActionsSlot) -> Unit)? = null

    /** Shell's panel for upstream's desktop dropdown and context menus; null keeps upstream's. */
    var menuSurface: (@Composable (MenuSurfaceSlot) -> Unit)? = null

    /** One more button in Android's Home top bar, before History and the account; drawn with upstream's own top-bar button. */
    var homeTopBarAction: TopBarActionSlot? = null

    /**
     * True where Android's floating buttons (new playlist, identify a song, shuffle) should not show:
     * Shell's TV layout, where a remote cannot reach them. Read as Compose state; null keeps upstream's.
     */
    var floatingActionsHidden: (() -> Boolean)? = null

    /**
     * Shows one of upstream's app-wide messages (Android's playback errors, for one) in Shell's snackbar.
     * Returns false when no Shell snackbar is on screen, and upstream's own snackbar shows it instead.
     */
    var snackbar: ((String) -> Boolean)? = null

    /** Tells the listener that the download of this song is damaged. The second argument downloads it again; null while offline. */
    var damagedDownload: (suspend (String, (() -> Unit)?) -> Unit)? = null

    /** Tells the listener that YouTube refused the part they seeked to, so the song went on from where it was (desktop). */
    var seekRefused: (suspend () -> Unit)? = null

    /**
     * Re-ranks a radio page with Turtle's taste engine, on iOS. Android and desktop call the bridge
     * from their own app modules; the iOS player lives in this module, which cannot see the bridge,
     * so it asks through here. The arguments are the page, the song the station grew from, and
     * whether the queue takes songs only. Null keeps upstream's order.
     */
    var rankRadio: (suspend (com.metrolist.shared.model.RadioQueuePage, String?, Boolean) -> com.metrolist.shared.model.RadioQueuePage)? = null
}

/**
 * A top-bar button: its [icon], its name for screen readers and what a tap does. [modifier] is put
 * on upstream's button, so Shell can give it a focus handle and its own focus mark on a TV.
 */
class TopBarActionSlot(
    val icon: ImageVector,
    val label: @Composable () -> String,
    val modifier: @Composable () -> Modifier = { Modifier },
    val onClick: () -> Unit,
)

/** Everything upstream's HomeContent receives that our Home needs; callbacks keep upstream's wiring. */
class HomeSlot(
    val uiState: HomeUiState,
    val text: HomeContentText,
    val onItemClick: (YTItem) -> Unit,
    val onItemLongClick: ((YTItem) -> Unit)?,
    val onPlaySongs: ((List<SongItem>) -> Unit)?,
    val onShuffleSongs: ((List<SongItem>) -> Unit)?,
    val onArtistClick: ((String) -> Unit)?,
    val onAlbumClick: ((String) -> Unit)?,
    val onPlayAlbum: ((AlbumItem) -> Unit)?,
    val onLoadMore: (() -> Unit)?,
    val currentSongId: State<String?>,
    val isPlaying: State<Boolean>,
    val modifier: Modifier,
    val listState: LazyListState,
    val contentPadding: PaddingValues,
    val shelfCache: HomeShelfCache?,
)

/** Everything upstream's SearchScreen receives that our Search needs. */
class SearchSlot(
    val uiState: SearchUiState,
    val onQueryChange: (String) -> Unit,
    val onSearch: (String) -> Unit,
    val onBack: () -> Unit,
    val onItemClick: (YTItem) -> Unit,
    val onItemLongClick: (YTItem) -> Unit,
    val onHistoryItemClick: (String) -> Unit,
    val onRemoveHistoryItem: (String) -> Unit,
    val onFilterSelected: (SearchFilter?) -> Unit,
    val onLoadMore: () -> Unit,
    val onArtistClick: ((String) -> Unit)?,
    val onAlbumClick: ((String) -> Unit)?,
    val currentSongId: String?,
    val isPlaying: Boolean,
    val showSearchBar: Boolean,
    val focusRequester: FocusRequester,
    val modifier: Modifier,
    val contentPadding: PaddingValues,
)

/** Android's collapsed player. */
class MiniPlayerSlot(
    val modifier: Modifier,
    val onExpand: () -> Unit,
)

/** The full player (Android and iOS). [collapsed] is true while the sheet is collapsed. */
class PlayerSlot(
    val viewModel: PlayerViewModel,
    val onClose: () -> Unit,
    val onNavigateToAlbum: (String) -> Unit,
    val onNavigateToArtist: (String) -> Unit,
    val collapsed: Boolean,
)

class NavigationSlotItem(val key: String, val label: String, val icon: ImageVector)

/**
 * The app's top-level navigation (Android tabs, desktop sidebar). [floating] mirrors upstream's
 * floating bar: content fills the screen and the bar reports the height it occupies, which upstream
 * uses to place the mini player.
 */
class NavigationSlot(
    val items: List<NavigationSlotItem>,
    val selectedIndex: Int,
    val onSelect: (Int) -> Unit,
    val navigationVisible: Boolean,
    val bottomBar: Boolean,
    val floating: Boolean,
    val onOccupiedHeightChanged: (Dp) -> Unit,
    val header: @Composable () -> Unit,
    val footer: (@Composable () -> Unit)?,
    val modifier: Modifier,
    val content: @Composable () -> Unit,
    /** Upstream's per-tab modifier (long-press Search for music recognition, TV focus), by item index. */
    val itemModifier: @Composable (Int) -> Modifier = { Modifier },
)

/** Desktop's bottom player bar, with the actions that live in desktop-only state. */
class DesktopPlayerBarSlot(
    val onExpand: () -> Unit,
    val onToggleQueue: () -> Unit,
    val onToggleLyrics: () -> Unit,
    val onToggleDevices: () -> Unit,
    val onToggleFullscreen: () -> Unit,
    val volume: Float,
    val onVolumeChange: (Float) -> Unit,
    /** The restored track before playback starts (desktop loads it into the player only on play). */
    val restoredSong: SongItem?,
    val isShuffled: () -> Boolean = { false },
    val onToggleShuffle: (() -> Unit)? = null,
    val repeatMode: () -> com.metrolist.shared.model.RepeatMode = { com.metrolist.shared.model.RepeatMode.OFF },
    val onCycleRepeat: (() -> Unit)? = null,
    val isQueueOpen: () -> Boolean = { false },
    val isLyricsOpen: () -> Boolean = { false },
)

/**
 * Desktop's library for Shell's "Your Library" sidebar: the items upstream's Library screen shows
 * and upstream's own opener (which loads playlists, albums and artists before navigating).
 */
class DesktopLibrarySlot(
    val items: () -> List<YTItem>,
    val open: (YTItem) -> Unit,
)

/**
 * Desktop player services Shell's own panels use instead of upstream's drawers and dialogs: lyrics,
 * queue edits, sleep timer and add-to-playlist. Set once at startup from desktop `Main.kt`.
 */
class DesktopPlayerExtras(
    val lyrics: () -> List<com.metrolist.shared.model.LyricsEntry>,
    val lyricsLoading: () -> Boolean,
    val lyricsOffsetMs: () -> Int,
    val lyricsSongId: () -> String?,
    val loadLyrics: (SongItem) -> Unit,
    val removeQueueIndex: (Int) -> Unit,
    val startSleepTimer: (durationMs: Long, stopAfterCurrentSong: Boolean) -> Unit,
    val cancelSleepTimer: () -> Unit,
    val sleepTimerActive: () -> Boolean,
    val addToPlaylist: (SongItem) -> Unit,
    /** Upstream's add-to-playlist dialog for several songs (a Turtle mix's Save); null hides Save on desktop. */
    val addSongsToPlaylist: ((List<SongItem>) -> Unit)? = null,
    val queueEdits: DesktopQueueEdits? = null,
)

/**
 * Shell's queue edits on desktop: one removal for the whole set, undone with the player's own
 * token. [apply] refuses (null) what was chosen from a queue that has changed since, and whatever
 * the player refuses (a locked queue, a Listen Together guest).
 *
 * The undo leaves "can this still be restored" to the player: its token knows a replaced queue from
 * one autoplay has only added to, and a connected device applies the removal after [remove] returned,
 * so the queue as it stands here says nothing yet.
 */
class DesktopQueueEdits(
    private val queue: com.metrolist.shared.playback.MusicQueue,
    private val locked: () -> Boolean,
    private val remove: (Set<Int>, com.metrolist.shared.playback.MusicQueueSnapshot) -> com.metrolist.shared.playback.QueueRemoval?,
    private val restore: (com.metrolist.shared.playback.QueueRemoval) -> Unit,
) {
    fun apply(expected: List<SongItem>, indices: Set<Int>): (() -> Unit)? {
        val snapshot = queue.snapshots.value
        if (locked() || snapshot.displayedItems != expected || indices.isEmpty() || indices.any { it !in expected.indices }) return null
        val removal = remove(indices, snapshot) ?: return null
        var consumed = false
        return {
            if (!consumed && !locked()) {
                consumed = true
                restore(removal)
            }
        }
    }
}

/** A playlist the user can add to, for Shell's picker. [contains] is true when the songs are already in it. */
class PickerPlaylist(val id: String, val name: String, val songCount: Int, val thumbnail: String?, val contains: Boolean)

/** Upstream's add-to-playlist workflow (selection, progress, create), drawn by Shell. */
class PlaylistPickerSlot(
    val songs: List<SongItem>,
    val playlists: List<PickerPlaylist>,
    val selectedIds: Set<String>,
    val completedIds: Set<String>,
    val failedIds: Set<String>,
    val busy: Boolean,
    val failed: Boolean,
    val onToggle: (String) -> Unit,
    val onAdd: () -> Unit,
    val onCreate: () -> Unit,
    val onDismiss: () -> Unit,
)

/** Upstream's `AlertDialog` arguments, for Shell's dialog card. */
class DialogSlot(
    val onDismissRequest: () -> Unit,
    val confirmButton: @Composable () -> Unit,
    val dismissButton: (@Composable () -> Unit)?,
    val icon: (@Composable () -> Unit)?,
    val title: (@Composable () -> Unit)?,
    val text: (@Composable () -> Unit)?,
    val properties: androidx.compose.ui.window.DialogProperties,
)

/**
 * What Shell's listening page needs from upstream's statistics screen: how to go back, where the
 * page sits, and how much room the mini player takes at the bottom. Upstream's own figures are not
 * passed on — Shell reads Turtle's event log instead.
 */
class StatisticsPageSlot(
    val onNavigateBack: (() -> Unit)?,
    val modifier: Modifier,
    val bottomContentPadding: Dp,
)
