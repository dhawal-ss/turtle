package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.shell_col_move_down
import app.turtleplayer.ui.generated.resources.shell_col_move_up
import app.turtleplayer.ui.generated.resources.shell_np_offline_prepare
import app.turtleplayer.ui.generated.resources.shell_np_queue_clear
import app.turtleplayer.ui.generated.resources.shell_np_queue_cleared
import app.turtleplayer.ui.generated.resources.shell_np_queue_removed
import app.turtleplayer.ui.generated.resources.shell_session_pause
import app.turtleplayer.ui.generated.resources.shell_session_pause_done
import app.turtleplayer.ui.generated.resources.shell_session_pause_on
import app.turtleplayer.ui.generated.resources.shell_session_resume_done
import app.turtleplayer.ui.generated.resources.shell_undo
import app.turtleplayer.ui.theme.ShellPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.tvLayer
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_learn_off_song
import app.turtleplayer.ui.generated.resources.shell_learn_on_song
import app.turtleplayer.ui.generated.resources.shell_inf_from_here
import app.turtleplayer.ui.generated.resources.shell_infinity_title
import androidx.compose.ui.focus.onFocusChanged
import app.turtleplayer.ui.generated.resources.shell_artist_item_more
import app.turtleplayer.ui.generated.resources.shell_inf_artist_skipped
import app.turtleplayer.ui.generated.resources.shell_inf_skip_artist
import app.turtleplayer.ui.generated.resources.shell_queue_position
import app.turtleplayer.ui.generated.resources.shell_inf_new_here
import app.turtleplayer.ui.generated.resources.shell_inf_sooner
import app.turtleplayer.ui.generated.resources.shell_inf_moved
import app.turtleplayer.ui.generated.resources.shell_inf_starts
import app.turtleplayer.ui.generated.resources.shell_np_add_to_playlist
import app.turtleplayer.ui.generated.resources.shell_np_close
import app.turtleplayer.ui.generated.resources.shell_np_connected
import app.turtleplayer.ui.generated.resources.shell_np_devices_none
import app.turtleplayer.ui.generated.resources.shell_np_devices_searching
import app.turtleplayer.ui.generated.resources.shell_np_devices_empty
import app.turtleplayer.ui.generated.resources.shell_np_devices_failed
import app.turtleplayer.ui.generated.resources.shell_np_devices_retry
import app.turtleplayer.ui.generated.resources.shell_np_disconnect
import app.turtleplayer.ui.generated.resources.shell_np_download
import app.turtleplayer.ui.generated.resources.shell_np_downloaded
import app.turtleplayer.ui.generated.resources.shell_np_go_to_album
import app.turtleplayer.ui.generated.resources.shell_np_go_to_artist
import app.turtleplayer.ui.generated.resources.shell_np_minutes
import app.turtleplayer.ui.generated.resources.shell_np_now_playing
import app.turtleplayer.ui.generated.resources.shell_np_queue_empty
import app.turtleplayer.ui.generated.resources.shell_np_your_devices
import app.turtleplayer.ui.generated.resources.shell_np_your_devices_off_hint
import app.turtleplayer.ui.generated.resources.shell_np_your_devices_on
import app.turtleplayer.ui.generated.resources.shell_np_remove_from_queue
import app.turtleplayer.ui.generated.resources.shell_np_share
import app.turtleplayer.ui.generated.resources.shell_pause
import app.turtleplayer.ui.generated.resources.shell_play
import app.turtleplayer.ui.generated.resources.shell_np_sleep_cancel
import app.turtleplayer.ui.generated.resources.shell_np_sleep_end_of_song
import app.turtleplayer.ui.generated.resources.shell_np_sleep_on
import app.turtleplayer.ui.generated.resources.shell_np_sleep_timer
import app.turtleplayer.ui.generated.resources.shell_np_never_song
import app.turtleplayer.ui.generated.resources.shell_np_never_song_done
import app.turtleplayer.ui.generated.resources.shell_np_never_artist_done
import app.turtleplayer.ui.generated.resources.shell_np_never_failed
import app.turtleplayer.ui.generated.resources.shell_np_play_again_next
import app.turtleplayer.ui.generated.resources.shell_np_queue_plays_next
import app.turtleplayer.ui.generated.resources.shell_np_queue_edit_failed
import app.turtleplayer.ui.generated.resources.shell_np_queue_move_failed
import app.turtleplayer.ui.generated.resources.shell_np_queued
import app.turtleplayer.ui.generated.resources.shell_np_queued_next
import app.turtleplayer.ui.generated.resources.shell_np_queue_left
import app.turtleplayer.ui.generated.resources.shell_np_never_artist
import app.turtleplayer.ui.generated.resources.shell_np_add_to_queue
import app.turtleplayer.ui.generated.resources.shell_np_play_next
import app.turtleplayer.ui.generated.resources.shell_np_start_radio
import app.turtleplayer.ui.generated.resources.shell_np_this_device
import app.turtleplayer.ui.generated.resources.shell_next_in_queue
import app.turtleplayer.ui.generated.resources.shell_sp_hours_minutes
import app.turtleplayer.ui.generated.resources.shell_read_source
import app.turtleplayer.ui.generated.resources.shell_read_source_still
import app.turtleplayer.ui.generated.resources.shell_sp_minutes
import app.turtleplayer.ui.generated.resources.shell_why_not_for_reason
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.cast.CastConnectionStatus
import com.metrolist.shared.cast.CastError
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.menu.onSecondaryClick
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.metrolist.shared.generated.resources.Res as SharedRes
import com.metrolist.shared.generated.resources.close

/**
 * What Shell's own player surfaces (lyrics, queue, more, sleep timer) need from the platform, so the
 * same Shell UI runs on phones (upstream's PlayerViewModel) and desktop (TurtleUiSlots.desktopExtras)
 * without ever handing over to upstream's player.
 */
internal class ShellPlayerServices(
    val lyrics: () -> List<LyricsEntry>,
    val lyricsLoading: () -> Boolean,
    val lyricsOffsetMs: () -> Int,
    /** Loads lyrics for the current song if they are not loaded yet. */
    val ensureLyrics: (SongItem) -> Unit,
    /** Removes the queue entry at this index, or null when the platform can't. */
    val removeQueueIndex: ((Int) -> Unit)?,
    val addToPlaylist: (SongItem) -> Unit,
    val share: ((SongItem) -> Unit)?,
    val download: ((SongItem) -> Unit)?,
    val isDownloaded: (String) -> Boolean,
    val openArtist: (String) -> Unit,
    val openAlbum: ((String) -> Unit)?,
    val startSleepTimer: (durationMs: Long, endOfSong: Boolean) -> Unit,
    val cancelSleepTimer: () -> Unit,
    val sleepTimerActive: () -> Boolean,
    /** Queue edits (remove with undo, reorder) this platform supports; null hides them. */
    val queueEditor: ShellQueueEditor? = null,
)

/** The player surface showing over (phone) or beside (desktop) Now Playing. */
internal enum class PlayerSurface { LYRICS, QUEUE, MORE, SLEEP, DEVICES }

// ---------------------------------------------------------------------------------------------
// Queue
// ---------------------------------------------------------------------------------------------

/** Now playing on top, then what plays next: tap to jump, drag the handle to reorder, swipe or ✕ to remove. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ShellQueueList(
    state: PlaybackUiState,
    controller: PlaybackController,
    services: ShellPlayerServices,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    // Desktop passes one it keeps, so the scroll survives the panel moving between docked and overlay
    // (a drag in progress does not: its order lives in this composition).
    listState: LazyListState = rememberLazyListState(),
) {
    val c = Shell.colors
    val queue = state.queue
    val current = state.currentQueueIndex
    // A TV's queue is for seeing what is next and jumping to it: no Clear, no remove, no reordering.
    val editor = services.queueEditor.takeUnless { isTv() }
    val whys by app.turtleplayer.bridge.TurtleBridge.songWhys.collectAsState()
    val upcoming = remember(queue, current) { if (current >= 0) (current + 1 until queue.size).toList() else queue.indices.toList() }
    val played = remember(queue, current) { if (current >= 0) (0..current.coerceAtMost(queue.lastIndex)).toList() else emptyList() }

    // While a drag runs, and until the platform applies it, rows show in the order being built.
    var localOrder by remember { mutableStateOf<List<Int>?>(null) }
    var localFor by remember { mutableStateOf<List<SongItem>?>(null) }
    val shown = localOrder?.takeIf { localFor == queue && it.size == upcoming.size && it.toSet() == upcoming.toSet() } ?: upcoming
    val latest = ShellInfinity.change
    val change = remember(latest, queue, current, shown) {
        latest?.takeIf { shown == upcoming && it.matches(queue, current) }
    }?.takeIf { ShellInfinity.isActive(controller) }
    // Keyed by song id and its occurrence, not position, so rows below a removal or move keep their keys.
    val rowKeys = remember(shown, queue) {
        val seen = HashMap<String, Int>()
        shown.map { index ->
            val id = queue[index].id
            val n = seen[id] ?: 0
            seen[id] = n + 1
            "q-$id-$n"
        }
    }

    val removedText = stringResource(Res.string.shell_np_queue_removed)
    val clearedText = stringResource(Res.string.shell_np_queue_cleared)
    val undoText = stringResource(Res.string.shell_undo)
    val playsNextText = stringResource(Res.string.shell_np_queue_plays_next)
    val moveFailedText = stringResource(Res.string.shell_np_queue_move_failed)
    val editFailedText = stringResource(Res.string.shell_np_queue_edit_failed)
    fun remove(indices: Set<Int>, message: String): Boolean {
        val edit = editor ?: return false
        // Settle the last undo first: the platforms keep one pending undo at a time.
        ShellSnackbar.dismiss()
        val live = controller.state.value
        val undo = if (live.queue == queue && live.currentQueueIndex == current) edit.remove(indices) else null
        if (undo == null) {
            // Refused (a Listen Together guest), or the queue moved on under the tap: say so, never "cleared".
            ShellSnackbar.show(editFailedText)
            return false
        }
        ShellSnackbar.show(message, undoText, onAction = undo.restore, onDismiss = undo.discard)
        return true
    }
    // False when nothing moved: no reorder here, the same order, or the platform refused it. [placed] is the
    // queue index of the song the listener moved, which tuning the mix then leaves where they put it.
    fun commit(order: List<Int>, placed: Int?): Boolean {
        val apply = editor?.reorder
        val live = controller.state.value
        if (apply == null || order == upcoming || live.queue != queue || live.currentQueueIndex != current || !apply(played + order)) {
            localOrder = null
            return false
        }
        localOrder = order
        localFor = queue
        placed?.let(queue::getOrNull)?.let { ShellInfinity.placed(it.id) }
        return true
    }

    val nextSongs = remember(queue, upcoming) { upcoming.map(queue::get) }
    val (stages, download) = rememberQueueDownloader()
    // On a speaker, a TV or another device that plays it, what is stored here says nothing about what will play there.
    val offline = rememberQueueOffline(nextSongs, stages, elsewhere = state.castState.isConnected || rememberPlaysThroughOwnDevices(), canDownload = download != null)
    var reviewing by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val edgePx = with(LocalDensity.current) { 64.dp.toPx() }
    val reorder = remember(listState) { CollectionReorder(listState, scope) }
    // The queue index of the row being dragged, which stays the same while the rows around it move.
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    SideEffect {
        reorder.update(
            rowKeys,
            { from, to ->
                localOrder = shown.moved(from, to)
                localFor = queue
            },
            {
                draggedIndex = shown.getOrNull(rowKeys.indexOf(reorder.draggingKey))
                localOrder = shown
                localFor = queue
            },
            { localOrder?.let { commit(it, draggedIndex) } },
            edgePx,
        )
    }

    LazyColumn(modifier, state = listState, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val now = queue.getOrNull(current)
        if (now != null) {
            item(key = "now-label") {
                // In this item and not one of its own: the list holds on to its first item, so a new one above it would open out of view.
                Column {
                    LearnPausedNote()
                    IndexLabel(stringResource(Res.string.shell_np_now_playing), Modifier.padding(vertical = 8.dp))
                }
            }
            item(key = "now-$current") { QueueRow(now, playing = true, isPlaying = state.isPlaying, onClick = controller::togglePlayPause, onRemove = null) }
        }
        item(key = "next-label") {
            // Spicetify's "queue time": how long what is queued will play.
            val totalSec = upcoming.sumOf { queue[it].duration ?: 0L }
            // The title owns its line with Clear beside it (wrapping below it when text is large), and the
            // summary gets its own line, so "Next in queue" never breaks inside a word in a narrow panel.
            Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    // FlowRow breaks lines on a weighted item's minimum width (its longest word), which kept
                    // Clear beside the title and squeezed the title onto two lines; its one-line width counts instead.
                    IndexLabel(stringResource(Res.string.shell_next_in_queue), Modifier.weight(1f).width(androidx.compose.foundation.layout.IntrinsicSize.Max))
                    if (offline?.canStart == true && !reviewing && !isTv()) {
                        GlyphButton(Glyphs.Download, stringResource(Res.string.shell_np_offline_prepare), { reviewing = true }, c.ink2, iconSize = 18.dp)
                    }
                    if (editor != null && upcoming.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.shell_np_queue_clear), style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink,
                            maxLines = 1,
                            modifier = Modifier.clip(CircleShape).background(c.ink.copy(alpha = 0.1f))
                                .shellPressable({ remove(upcoming.toSet(), clearedText) }, focusShape = CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                if (change != null) {
                    Text(stringResource(Res.string.shell_inf_starts, queue[change.first].title), style = Shell.type.bodySmall, color = c.accent)
                    val order = change.sooner(current)
                    val apply = editor?.reorder
                    if (order != null && apply != null) {
                        val moved = stringResource(Res.string.shell_inf_moved)
                        Text(
                            stringResource(Res.string.shell_inf_sooner), style = Shell.type.label, color = c.accent,
                            modifier = Modifier.shellPressable({
                                fun unchanged(expected: List<SongItem>): Boolean {
                                    val live = controller.state.value
                                    return live.currentQueueIndex == current && live.queue == expected && ShellInfinity.isActive(controller)
                                }
                                if (ShellInfinity.change !== change || !unchanged(queue) || !apply(order)) {
                                    ShellSnackbar.show(moveFailedText)
                                } else {
                                    val expected = order.map(queue::get)
                                    ShellSnackbar.show(moved, undoText, onAction = {
                                        // A swap is its own inverse. Never undo over a newer edit or a skip.
                                        if (!unchanged(expected) || !apply(order)) ShellSnackbar.show(moveFailedText)
                                    })
                                }
                            }).padding(vertical = 12.dp, horizontal = 8.dp),
                        )
                    }
                }
                if (upcoming.isNotEmpty() && totalSec > 0) IndexLabel(pluralStringResource(Res.plurals.shell_np_queue_left, upcoming.size, upcoming.size, queueLength(totalSec)))
                if (offline != null && (reviewing || !offline.canStart)) QueueOfflineLine(offline, reviewing, { reviewing = !reviewing }, stages, download)
            }
        }
        if (upcoming.isEmpty()) {
            item(key = "empty") { Text(stringResource(Res.string.shell_np_queue_empty), style = Shell.type.bodySmall, color = c.ink2) }
        }
        itemsIndexed(shown, key = { i, _ -> rowKeys[i] }) { position, index ->
            val key = rowKeys[position]
            val dragging = reorder.draggingKey == key
            val canReorder = editor?.reorder != null
            val song = queue[index]
            // Songs Turtle added for a reason the listener can turn down, as the label under them says.
            val why = whys[song.id]?.takeIf { it.canDismiss }
            val whyTitle = why?.let { whyText(it) }
            val artist = song.artists.firstOrNull()
            val artistId = artist?.id?.takeIf { it.isNotBlank() && artist.name.isNotBlank() && ShellInfinity.isActive(controller) && !ShellInfinity.skipping(it) }
            val skipped = stringResource(Res.string.shell_inf_artist_skipped, artist?.name.orEmpty())
            val up = stringResource(Res.string.shell_queue_position, position, shown.size)
            val down = stringResource(Res.string.shell_queue_position, position + 2, shown.size)
            QueueRow(
                song, playing = false, isPlaying = false, startsMix = change?.first == index,
                // With nothing stored at all the line above says it for every song, so only a download shows on its row.
                offlineNote = if (offline != null && (reviewing || !offline.connected) && offline.isMissing(song) && (!offline.canStart || song.id in stages)) offlineRowText(stages[song.id]) else null,
                onClick = { controller.playQueueIndex(index) },
                onRemove = if (editor != null) ({ remove(setOf(index), removedText) }) else null,
                onMove = if (canReorder) ({ to: Int ->
                    val moved = commit(shown.moved(position, to), index)
                    ShellSnackbar.show(if (!moved) moveFailedText else if (to < position) up else down)
                    moved
                }) else null,
                onSkipArtist = artistId?.let { id ->
                    {
                        if (ShellInfinity.isActive(controller) && controller.state.value.queue == queue && !ShellInfinity.skipping(id)) {
                            ShellSnackbar.show(skipped, undoText, onAction = ShellInfinity.skipArtist(id))
                        }
                    }
                },
                // The snackbar is a polite live region, so screen readers hear the move too, or that it failed.
                onPlayNext = if (canReorder && position > 0) ({
                    val moved = commit(shown.moved(position, 0), index)
                    ShellSnackbar.show(if (moved) playsNextText else moveFailedText)
                    moved
                }) else null,
                onArtist = song.artists.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { id -> { services.openArtist(id) } },
                onAddToPlaylist = { services.addToPlaylist(song) },
                onNotForReason = if (why != null && whyTitle != null) ({ ShellWhy.notForReason(controller, editor, why, whyTitle) }) else null,
                position = position,
                count = shown.size,
                handle = if (canReorder) ({ ReorderHandle(key, reorder, position, shown.size) { from, to -> commit(shown.moved(from, to), shown.getOrNull(from)) } }) else null,
                modifier = if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offsetOf(key) } else Modifier.animateItem(fadeInSpec = null),
            )
        }
    }
}

private fun List<Int>.moved(from: Int, to: Int): List<Int> =
    if (from !in indices || to !in indices) this else toMutableList().apply { add(to, removeAt(from)) }

@Composable
private fun QueueRow(
    song: SongItem,
    playing: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Boolean)?,
    modifier: Modifier = Modifier,
    onMove: ((Int) -> Boolean)? = null,
    position: Int = 0,
    count: Int = 0,
    handle: (@Composable () -> Unit)? = null,
    onPlayNext: (() -> Boolean)? = null,
    onArtist: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onSkipArtist: (() -> Unit)? = null,
    onNotForReason: (() -> Unit)? = null,
    startsMix: Boolean = false,
    /** Set on a song that won't play without a connection, when the queue is showing which. */
    offlineNote: String? = null,
) {
    val c = Shell.colors
    val (source, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.ink.copy(alpha = 0.08f) else Color.Transparent, ShellMotion.emphasized())
    val removeLabel = stringResource(Res.string.shell_np_remove_from_queue)
    val upLabel = stringResource(Res.string.shell_col_move_up)
    val downLabel = stringResource(Res.string.shell_col_move_down)
    val playNextLabel = stringResource(Res.string.shell_np_play_next)
    val notForReasonLabel = stringResource(Res.string.shell_why_not_for_reason)
    // Long-press or right-click: the row's own menu, as song rows elsewhere have.
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val skipLabel = stringResource(Res.string.shell_inf_skip_artist, song.artists.firstOrNull()?.name.orEmpty())
    val hasMenu = onSkipArtist != null || onPlayNext != null || onArtist != null || onAddToPlaylist != null || onNotForReason != null
    val openMenu: (() -> Unit)? = if (hasMenu) ({ menu = true }) else null
    // Screen readers can't drag or swipe: the same edits as custom actions.
    val actions = buildList {
        if (onPlayNext != null) add(CustomAccessibilityAction(playNextLabel) { onPlayNext() })
        if (onSkipArtist != null) add(CustomAccessibilityAction(skipLabel) { onSkipArtist(); true })
        if (onNotForReason != null) add(CustomAccessibilityAction(notForReasonLabel) { onNotForReason(); true })
        if (onRemove != null) add(CustomAccessibilityAction(removeLabel) { onRemove() })
        if (onMove != null && position > 0) add(CustomAccessibilityAction(upLabel) { onMove(position - 1) })
        if (onMove != null && position < count - 1) add(CustomAccessibilityAction(downLabel) { onMove(position + 1) })
    }
    SwipeToRemove(enabled = onRemove != null && !ShellPlatform.desktop, onRemove = { onRemove?.invoke() == true }, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(6.dp)).background(bg).hoverable(source)
                .onFocusChanged { focused = it.hasFocus }
                // The playing row pauses and resumes, so it says so rather than "activate".
                .shellPressable(
                    onClick, label = song.title,
                    onLongClick = openMenu,
                    onClickLabel = if (playing) stringResource(if (isPlaying) Res.string.shell_pause else Res.string.shell_play) else null,
                )
                .onSecondaryClick(openMenu)
                .semantics { if (actions.isNotEmpty()) customActions = actions }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShellArt(song.displayThumbnailUrl, Modifier.size(44.dp), shape = RoundedCornerShape(4.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = if (playing) c.accent else c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artists.joinToString(", ") { it.name }, style = Shell.type.bodySmall, color = c.ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Songs Turtle added say why (Infinity Mix, Smart Shuffle, radio, Turtle mixes), so steering is visible in Up next.
                if (startsMix) IndexLabel(stringResource(Res.string.shell_inf_new_here), color = c.accent)
                TurtleWhyLabel(song.id, Modifier.padding(top = 2.dp))
                if (offlineNote != null) Text(offlineNote, style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
            }
            if (openMenu != null && ShellPlatform.desktop && (hovered || focused || menu)) {
                GlyphButton(Glyphs.More, stringResource(Res.string.shell_artist_item_more, song.title), openMenu, c.ink2, iconSize = 18.dp)
            }
            if (playing && isPlaying) Equalizer(height = 12.dp, modifier = Modifier.padding(horizontal = 12.dp))
            if (onRemove != null) {
                Box(Modifier.size(48.dp).shellPressable({ onRemove() }, label = removeLabel, focusShape = CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(Glyphs.Close, c.ink2, 14.dp)
                }
            }
            handle?.invoke()
        }
        if (hasMenu) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                onPlayNext?.let { QueueMenuItem(Glyphs.Next, playNextLabel) { menu = false; it() } }
                if (onMove != null && position > 0) QueueMenuItem(Glyphs.ChevronUpDown, upLabel) { menu = false; onMove(position - 1) }
                if (onMove != null && position < count - 1) QueueMenuItem(Glyphs.ChevronUpDown, downLabel) { menu = false; onMove(position + 1) }
                onSkipArtist?.let { QueueMenuItem(Glyphs.Less, skipLabel) { menu = false; it() } }
                onAddToPlaylist?.let { QueueMenuItem(Glyphs.Add, stringResource(Res.string.shell_np_add_to_playlist)) { menu = false; it() } }
                onArtist?.let { QueueMenuItem(Glyphs.Artist, stringResource(Res.string.shell_np_go_to_artist)) { menu = false; it() } }
                onNotForReason?.let { QueueMenuItem(Glyphs.Less, notForReasonLabel) { menu = false; it() } }
            }
        }
    }
}

@Composable
internal fun QueueMenuItem(glyph: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Glyph(glyph, Shell.colors.ink2, 20.dp) },
        onClick = onClick,
    )
}

/**
 * Swipe sideways to remove (phones), as in Spotify's queue: a danger strip opens behind the row and,
 * past a third of its width, the row slides away. Short of that it springs back.
 */
@Composable
internal fun SwipeToRemove(enabled: Boolean, onRemove: () -> Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val c = Shell.colors
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    val danger = c.danger
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width.coerceAtLeast(1) }
            .drawBehind {
                val dx = offset.value
                if (dx != 0f) {
                    val strip = abs(dx)
                    val alpha = 0.35f + 0.5f * (strip / (size.width * SWIPE_THRESHOLD)).coerceIn(0f, 1f)
                    drawRect(danger.copy(alpha = alpha), topLeft = Offset(if (dx > 0) 0f else size.width - strip, 0f), size = Size(strip, size.height))
                }
            },
    ) {
        if (offset.value != 0f) {
            Glyph(Glyphs.Close, c.ink, 16.dp, Modifier.align(if (offset.value > 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight).padding(horizontal = 20.dp))
        }
        Box(
            Modifier.absoluteOffset { IntOffset(offset.value.roundToInt(), 0) }.pointerInput(Unit) {
                // A tick when the row first passes the point where letting go removes it.
                var armed = false
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            val dx = offset.value
                            if (abs(dx) > width * SWIPE_THRESHOLD) {
                                offset.animateTo(if (dx > 0) width.toFloat() else -width.toFloat(), ShellMotion.exit())
                                if (!onRemove()) offset.animateTo(0f, ShellMotion.spring())
                            } else {
                                offset.animateTo(0f, ShellMotion.spring())
                            }
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f, ShellMotion.spring()) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch {
                        offset.snapTo(offset.value + amount)
                        val over = abs(offset.value) > width * SWIPE_THRESHOLD
                        if (over && !armed) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                        armed = over
                    }
                }
            },
        ) { content() }
    }
}

private const val SWIPE_THRESHOLD = 0.35f

// ---------------------------------------------------------------------------------------------
// More, sleep timer, devices
// ---------------------------------------------------------------------------------------------

@Composable
internal fun ShellMoreActions(
    song: SongItem,
    controller: PlaybackController,
    services: ShellPlayerServices,
    onShow: (PlayerSurface) -> Unit,
    onDone: () -> Unit,
    onToast: (String) -> Unit,
) {
    val sleepOn = services.sleepTimerActive()
    // Queueing and blocking take effect at once, so say so, with Undo, rather than closing silently.
    val undoText = stringResource(Res.string.shell_undo)
    val queuedText = stringResource(Res.string.shell_np_queued)
    val queuedNextText = stringResource(Res.string.shell_np_queued_next)
    val neverSongText = stringResource(Res.string.shell_np_never_song_done)
    val neverFailedText = stringResource(Res.string.shell_np_never_failed)
    fun confirmQueued(message: String, next: Boolean, before: List<SongItem>) {
        val editor = services.queueEditor
        if (editor == null) {
            onToast(message)
            return
        }
        ShellSnackbar.show(message, undoText, onAction = {
            addedQueueIndex(controller.state.value, song.id, next, before)?.let { i -> editor.remove(setOf(i))?.discard?.invoke() }
        })
    }
    SheetHeader(song)
    ActionRow(Glyphs.Add, stringResource(Res.string.shell_np_add_to_playlist)) { onDone(); services.addToPlaylist(song) }
    song.artists.firstOrNull()?.id?.let { artistId ->
        ActionRow(Glyphs.Artist, stringResource(Res.string.shell_np_go_to_artist)) { onDone(); services.openArtist(artistId) }
    }
    val albumId = song.album?.id
    val openAlbum = services.openAlbum
    if (albumId != null && openAlbum != null) {
        ActionRow(Glyphs.Album, stringResource(Res.string.shell_np_go_to_album)) { onDone(); openAlbum(albumId) }
    }
    // Controlling what plays next is a Premium benefit on Spotify's mobile app and upstream has had it
    // all along; Shell's menu was the only thing in the way. This is the song playing, so "Play next"
    // plays it again; with Prevent duplicates on, the queue drops it and both rows would do nothing.
    if (!com.metrolist.shared.settings.Settings.shared.preventDuplicateTracksInQueue) {
        ActionRow(Glyphs.Next, stringResource(Res.string.shell_np_play_again_next)) {
            onDone()
            val before = controller.state.value.queue
            controller.playNext(listOf(song))
            confirmQueued(queuedNextText, next = true, before)
        }
        ActionRow(Glyphs.Queue, stringResource(Res.string.shell_np_add_to_queue)) {
            onDone()
            val before = controller.state.value.queue
            controller.addToQueue(listOf(song))
            confirmQueued(queuedText, next = false, before)
        }
    }
    ActionRow(Glyphs.Radio, stringResource(Res.string.shell_np_start_radio)) { onDone(); ShellActions.startRadio(controller, song) }
    val mixTitle = stringResource(Res.string.shell_infinity_title)
    val seedFailed = rememberSeedFailed()
    ActionRow(Glyphs.Infinity, stringResource(Res.string.shell_inf_from_here)) {
        onDone()
        val seed = app.turtleplayer.bridge.InfinitySeed.song(song)
        ShellInfinity.playFrom(controller, seed, mixTitle, onNothing = { seedFailed(seed) })
    }
    services.download?.let { download ->
        val done = services.isDownloaded(song.id)
        ActionRow(Glyphs.Download, stringResource(if (done) Res.string.shell_np_downloaded else Res.string.shell_np_download), enabled = !done) { onDone(); download(song) }
    }
    services.share?.let { share -> ActionRow(Glyphs.Share, stringResource(Res.string.shell_np_share)) { onDone(); share(song) } }
    ActionRow(Glyphs.Sleep, stringResource(if (sleepOn) Res.string.shell_np_sleep_on else Res.string.shell_np_sleep_timer), accent = sleepOn) { onShow(PlayerSurface.SLEEP) }
    // A song Turtle added (Smart Shuffle, a Turtle mix): turn down the reason it gives, not just the song.
    val whys by app.turtleplayer.bridge.TurtleBridge.songWhys.collectAsState()
    val why = whys[song.id]?.takeIf { it.canDismiss }
    val whyTitle = why?.let { whyText(it) }
    if (why != null && whyTitle != null) {
        ActionRow(Glyphs.Less, stringResource(Res.string.shell_why_not_for_reason)) {
            onDone()
            ShellWhy.notForReason(controller, services.queueEditor, why, whyTitle)
        }
    }
    // Leaves the song out of taste (its plays stay in history), or takes that back; the snackbar gives the plays left out.
    val learnKey = remember(song.id) { app.turtleplayer.bridge.TurtleBridge.learnSongKey(song) }
    val notLearned by app.turtleplayer.bridge.TurtleBridge.notLearned.collectAsState()
    val songNotLearned = isNotLearned(notLearned, app.turtleplayer.bridge.NotLearnedKind.SONG, learnKey)
    val learnTexts = rememberLearnTexts()
    ActionRow(Glyphs.History, stringResource(if (songNotLearned) Res.string.shell_learn_on_song else Res.string.shell_learn_off_song)) {
        onDone()
        if (songNotLearned) {
            ShellLearn.again(app.turtleplayer.bridge.NotLearnedEntry(app.turtleplayer.bridge.NotLearnedKind.SONG, learnKey, song.title), learnTexts)
        } else {
            ShellLearn.stop(LearnTarget.Song(song), learnTexts)
        }
    }
    // The same, for whatever plays next: "Pause listening history" from Settings, one tap away. The queue says while it is on.
    val savingPaused = ShellLearnPause.on
    val pauseDone = stringResource(if (savingPaused) Res.string.shell_session_resume_done else Res.string.shell_session_pause_done)
    ActionRow(Glyphs.History, stringResource(if (savingPaused) Res.string.shell_session_pause_on else Res.string.shell_session_pause), accent = savingPaused) {
        onDone()
        ShellLearnPause.set(!savingPaused, pauseDone, undoText)
    }
    // Spicetify's Trash Bin, built in: a hard block that holds everywhere (radio, mixes, search), unlike "less like this".
    // Undo puts back only what this tap changed (a like it removed, a block it added, a Turtle mark it
    // made), then the song.
    ActionRow(Glyphs.Less, stringResource(Res.string.shell_np_never_song)) {
        onDone()
        val likes = com.metrolist.shared.state.SongLikeState
        val wasLiked = likes.isLiked(song.id)
        val disliked = likes.dislike(song)
        val blocked = likes.isDisliked(song.id)
        val action = ShellActions.lessLikeThis(controller, song, blocked)
        // The block is what keeps the song away for good. If upstream refused it, don't say it did.
        if (!blocked) return@ActionRow ShellSnackbar.show(neverFailedText)
        ShellSnackbar.show(neverSongText, undoText, onAction = {
            // Unblocked before the replay: the platforms filter blocked songs out of play(). The like only
            // comes back with the dislike that took it, not when the listener has changed either since.
            if (disliked && likes.removeDislike(song.id) && wasLiked) likes.addLike(song)
            ShellActions.undoLessLikeThis(action)
        })
    }
    song.artists.firstOrNull()?.takeIf { !it.id.isNullOrBlank() }?.let { artist ->
        val neverArtistText = stringResource(Res.string.shell_np_never_artist_done, artist.name)
        ActionRow(Glyphs.Close, stringResource(Res.string.shell_np_never_artist, artist.name)) {
            onDone()
            val blocked = com.metrolist.shared.settings.BlockedContent
            val artistId = artist.id.orEmpty()
            val wasBlocked = blocked.isArtistBlocked(artistId)
            blocked.blockArtist(artist)
            val nowBlocked = blocked.isArtistBlocked(artistId)
            val action = ShellActions.lessLikeThis(controller, song, nowBlocked)
            if (!nowBlocked) return@ActionRow ShellSnackbar.show(neverFailedText)
            ShellSnackbar.show(neverArtistText, undoText, onAction = {
                if (!wasBlocked) blocked.unblockArtist(artistId)
                ShellActions.undoLessLikeThis(action)
            })
        }
    }
}

@Composable
internal fun ShellSleepTimer(services: ShellPlayerServices, onDone: () -> Unit) {
    val c = Shell.colors
    Text(stringResource(Res.string.shell_np_sleep_timer), style = Shell.type.title.copy(fontSize = Shell.type.body.fontSize), color = c.ink, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
    listOf(15, 30, 45, 60, 90).forEach { minutes ->
        ActionRow(null, pluralStringResource(Res.plurals.shell_np_minutes, minutes, minutes)) { services.startSleepTimer(minutes * 60_000L, false); onDone() }
    }
    ActionRow(null, stringResource(Res.string.shell_np_sleep_end_of_song)) { services.startSleepTimer(0L, true); onDone() }
    if (services.sleepTimerActive()) {
        ActionRow(Glyphs.Close, stringResource(Res.string.shell_np_sleep_cancel), accent = true) { services.cancelSleepTimer(); onDone() }
    }
}

/**
 * Speakers and TVs on the network; this device first, then your own phones and computers through
 * Device Connect when [onOwnDevices] is set. Discovery runs while the list is showing.
 */
@Composable
internal fun ShellDevices(state: PlaybackUiState, controller: PlaybackController, onOwnDevices: (() -> Unit)? = null) {
    val c = Shell.colors
    if (!controller.supportsCasting && onOwnDevices == null) return
    var attempt by remember(controller) { mutableIntStateOf(0) }
    if (controller.supportsCasting) DisposableEffect(controller, attempt) {
        controller.startCastDiscovery()
        onDispose { controller.stopCastDiscovery() }
    }
    val cast = state.castState
    val connected = cast.status == CastConnectionStatus.CONNECTED
    val local = !connected && cast.status != CastConnectionStatus.CONNECTING
    ActionRow(Glyphs.Devices, stringResource(Res.string.shell_np_this_device), accent = local, selected = local) {
        if (cast.device != null) controller.disconnectCast()
    }
    if (onOwnDevices != null) {
        // The setting, read as the list opens; upstream's sheet shows the live state and the transfer.
        val dcOn = Settings.shared.deviceConnectEnabled
        ActionRow(
            Glyphs.Devices,
            stringResource(Res.string.shell_np_your_devices),
            trailing = if (dcOn) stringResource(Res.string.shell_np_your_devices_on) else null,
        ) { onOwnDevices() }
        if (!dcOn) {
            Text(
                stringResource(Res.string.shell_np_your_devices_off_hint),
                style = Shell.type.bodySmall,
                color = c.ink2,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
        }
    }
    if (!controller.supportsCasting) return
    state.castDevices.forEach { device ->
        val active = cast.device?.id == device.id
        ActionRow(
            Glyphs.Speaker,
            device.name,
            accent = active && connected,
            trailing = if (active && connected) stringResource(Res.string.shell_np_connected) else null,
        ) { if (active) controller.disconnectCast() else controller.castTo(device) }
    }
    if (state.castDevices.isEmpty() && local) {
        val failed = cast.error == CastError.DISCOVERY_FAILED
        var waiting by remember(controller, attempt, failed) { mutableStateOf(!failed) }
        LaunchedEffect(controller, attempt, failed) {
            if (!failed) {
                delay(10_000)
                waiting = false
            }
        }
        if (waiting) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Equalizer(color = c.ink2, height = 10.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(Res.string.shell_np_devices_searching), style = Shell.type.bodySmall, color = c.ink2)
            }
        } else {
            Text(
                stringResource(if (failed) Res.string.shell_np_devices_failed else Res.string.shell_np_devices_empty),
                style = Shell.type.body, color = c.ink, modifier = Modifier.padding(12.dp),
            )
            Text(stringResource(Res.string.shell_np_devices_none), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.padding(horizontal = 12.dp))
            ActionRow(null, stringResource(Res.string.shell_np_devices_retry), accent = true) { attempt++ }
        }
    }
    if (connected) {
        ActionRow(Glyphs.Close, stringResource(Res.string.shell_np_disconnect)) { controller.disconnectCast() }
    }
}

@Composable
private fun SheetHeader(song: SongItem) {
    val c = Shell.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ShellArt(song.displayThumbnailUrl, Modifier.size(48.dp), shape = RoundedCornerShape(4.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = Shell.type.label.copy(fontWeight = FontWeight.Bold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artists.joinToString(", ") { it.name }, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(1.dp).background(c.hairline))
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun ActionRow(glyph: ImageVector?, label: String, accent: Boolean = false, enabled: Boolean = true, trailing: String? = null, selected: Boolean? = null, onClick: () -> Unit) {
    val c = Shell.colors
    val (source, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.ink.copy(alpha = 0.06f) else Color.Transparent, ShellMotion.emphasized())
    val tint = when {
        !enabled -> c.ink2.copy(alpha = 0.6f)
        accent -> c.accent
        else -> c.ink
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(8.dp)).background(bg).hoverable(source)
            .then(if (enabled) Modifier.shellPressable(onClick, label = label, selected = selected) else Modifier)
            // The label replaces the row's text for screen readers, so the trailing status is said as its state.
            .then(if (enabled && trailing != null) Modifier.semantics { stateDescription = trailing } else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            Glyph(glyph, tint, 22.dp)
            Spacer(Modifier.width(16.dp))
        }
        Text(label, style = Shell.type.body, color = tint, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (trailing != null) IndexLabel(trailing, color = c.accent)
    }
}

/**
 * Shell's bottom sheet for phones: a scrim and a rounded panel that springs up (H-Motion), closing on
 * scrim tap or Back. The caller keeps it composed and toggles [visible].
 */
@Composable
internal fun BoxScope.ShellBottomSheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val c = Shell.colors
    if (visible) com.metrolist.shared.ui.navigation.NavigationBackHandler(enabled = true) { onDismiss() }
    val close = stringResource(SharedRes.string.close)
    AnimatedVisibility(visible, enter = fadeIn(ShellMotion.emphasized()), exit = fadeOut(ShellMotion.exit()), modifier = Modifier.matchParentSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .semantics { contentDescription = close },
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically(ShellMotion.spring()) { it } + fadeIn(ShellMotion.emphasized()),
        exit = slideOutVertically(ShellMotion.exit()) { it } + fadeOut(ShellMotion.exit()),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().tvLayer().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(c.surface1)
                // Swallows taps so they do not reach the scrim. Not clickable: that would be a focus stop with no mark.
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 8.dp).padding(bottom = 8.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(c.ink2.copy(alpha = 0.5f)))
            }
            content()
        }
    }
}

/** Header for a full-screen surface (lyrics, queue): the song's title with a close chevron. */
@Composable
internal fun SurfaceHeader(title: String, subtitle: String?, onClose: () -> Unit) {
    val c = Shell.colors
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyphs.ChevronDown, stringResource(Res.string.shell_np_close), onClose, c.ink, iconSize = 24.dp)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = Shell.type.label.copy(fontWeight = FontWeight.Bold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Shell.type.bodySmall, color = c.ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.size(48.dp))
    }
}

/**
 * Lyrics for whatever is playing, loading them on first show. The offset is the song's own plus the
 * global lyrics offset from Settings, as upstream's lyrics apply them.
 */
@Composable
internal fun ShellLyricsFor(song: SongItem, services: ShellPlayerServices, live: LivePosition, onSeek: (Long) -> Unit, modifier: Modifier, compact: Boolean, contentPadding: PaddingValues = PaddingValues(0.dp)) {
    val spoken = ShellReadAlong.applies(song)
    // A book reads from its captions only; everything else asks the lyric sources first.
    val book = spoken && ShellReadAlong.isBook(song)
    if (!book) LaunchedEffect(song.id) { services.ensureLyrics(song) }
    val found = if (book) emptyList() else services.lyrics()
    val searching = !book && services.lyricsLoading()
    // Spoken word with no lyrics reads along from the upload's captions (ShellReadAlong).
    val reads = spoken && found.isEmpty() && !searching
    if (reads) {
        LaunchedEffect(song.id, ShellReadAlong.attempt) {
            if (!book) delay(ShellReadAlong.SETTLE_MS)
            ShellReadAlong.load(song)
        }
    }
    val transcript = if (reads) ShellReadAlong.state(song.id) else null
    val ready = transcript as? ShellReadAlong.State.Ready
    val text = ready?.entries
    // The book's own text says where it is from, and when it cannot follow the reading.
    val source = when {
        ready == null || !ready.fromBook -> null
        ready.follows -> stringResource(Res.string.shell_read_source)
        else -> stringResource(Res.string.shell_read_source_still)
    }
    Column(modifier) {
        if (source != null) IndexLabel(source, Modifier.fillMaxWidth().padding(top = contentPadding.calculateTopPadding(), bottom = 6.dp), caps = false)
        ShellLyricsView(
            entries = text ?: found,
            loading = searching || (reads && (transcript == null || transcript == ShellReadAlong.State.Loading)),
            position = { live.ms },
            // Captions carry the upload's own timing; the lyric offsets are for lyrics from elsewhere.
            offsetMs = if (text != null) 0 else LyricsUtils.combinedLyricsOffsetMs(services.lyricsOffsetMs(), Settings.shared.globalLyricsOffsetMs),
            onSeek = onSeek,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = contentPadding,
            compact = compact,
            empty = when {
                !spoken -> LyricsEmptyState.Lyrics
                transcript == ShellReadAlong.State.Failed -> LyricsEmptyState.TextFailed
                else -> LyricsEmptyState.NoText
            },
            onRetry = { ShellReadAlong.retry(song.id) },
            reading = text != null,
            // Text with no timing opens near the listener's place: as far into the book as into the recording.
            opensAt = if (ready != null && !ready.follows) live.ms / ((song.duration ?: 0).toFloat() * 1000f).coerceAtLeast(1f) else null,
        )
    }
}

/** "1 h 12 min" or "38 min" for a queue's total length in seconds. */
@Composable
private fun queueLength(seconds: Long): String {
    val minutes = ((seconds + 30) / 60).toInt()
    return if (minutes >= 60) stringResource(Res.string.shell_sp_hours_minutes, minutes / 60, minutes % 60) else stringResource(Res.string.shell_sp_minutes, minutes)
}
