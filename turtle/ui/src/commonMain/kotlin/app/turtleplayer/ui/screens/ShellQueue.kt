package app.turtleplayer.ui.screens

import app.turtleplayer.ui.components.whileStarted
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.isRecommendationGeneratedQueueSource
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Which queue Shell started, and under what name. Upstream's controllers drop `queueTitle` on both
 * platforms, so "is the Infinity Mix playing?" and "Playing from …" can't be read back from the
 * player. We remember the queue's first song instead: the queue is still ours while that song is in
 * it (autoplay only appends), and playing anything else replaces it.
 */
object ShellQueue {
    private class Anchor(val songId: String, val title: String, val sourceId: String?)

    private var anchor by mutableStateOf<Anchor?>(null)

    /** Plays [songs] as a named queue and remembers the name and, when known, the playlist or book id. */
    fun play(controller: PlaybackController, songs: List<SongItem>, title: String, startIndex: Int = 0, sourceId: String? = null) {
        val first = songs.getOrNull(startIndex) ?: return
        anchor = Anchor(first.id, title, sourceId)
        source = null
        ShellPodcastVideo.beforePlay(controller, first)
        controller.playQueue(songs, startIndex, queueTitle = title)
    }

    /** True once Shell knows which queue it started (in this run, or put back by [restore]). */
    val hasAnchor: Boolean get() = anchor != null

    /**
     * Puts back the anchor of a queue Shell started before a relaunch, which the player restored.
     * False when Shell has already started a queue in this run: the listener's choice wins.
     */
    fun restore(songId: String, title: String): Boolean {
        if (anchor != null) return false
        anchor = Anchor(songId, title, null)
        source = null
        return true
    }

    /**
     * Waits until the queue Shell just started shows [songId] in the controller's state (it lands
     * asynchronously on Android), so songs appended next go after it; false after [timeoutMs].
     */
    suspend fun landed(controller: PlaybackController, songId: String, timeoutMs: Long = 3_000): Boolean =
        withTimeoutOrNull(timeoutMs) { controller.state.first { s -> s.queue.any { it.id == songId } } } != null

    /**
     * Removes a queue index through upstream's phone player view model. Android's controller has no
     * removeQueueItems, so the phone player sheet registers this whenever it is composed, collapsed too.
     */
    var removeAt: ((Int) -> Unit)? = null

    /**
     * Removes queue indices, highest first. Desktop's and Android's controllers don't implement
     * removeQueueItems, so desktop goes through its player state (registered at startup) and phones
     * through [removeAt]; iOS's controller removes them itself.
     */
    internal fun remove(controller: PlaybackController, indices: Set<Int>) {
        if (indices.isEmpty()) return
        val descending = indices.sortedDescending()
        val desktopRemove = com.metrolist.shared.turtle.TurtleUiSlots.desktopExtras?.removeQueueIndex
        when {
            desktopRemove != null -> descending.forEach(desktopRemove)
            controller.removeQueueItems(indices) != null -> Unit
            else -> removeAt?.let { remove -> descending.forEach(remove) }
        }
    }

    /**
     * Appends [more] behind the opening songs ([headIds]) of a queue Shell started. Upstream's autoplay
     * may have queued its radio after them while [more] was built; those songs go first, so they never
     * play between the head and its rest.
     */
    internal fun appendBehindHead(controller: PlaybackController, headIds: Set<String>, more: List<SongItem>) {
        remove(controller, autoplayAfterHead(controller.state.value, headIds))
        controller.addToQueue(more)
    }

    private fun active(state: PlaybackUiState): Anchor? = anchor?.takeIf { a -> state.queue.any { it.id == a.songId } }

    /** The name of the Shell-started queue that is still playing, or null. */
    fun activeTitle(state: PlaybackUiState): String? = active(state)?.title

    /** The id of the library item the Shell-started queue came from, while it is still playing. */
    fun activeSourceId(state: PlaybackUiState): String? = active(state)?.sourceId

    private class Source(val id: String, val songIds: Set<String>, val link: QueueSource?)

    private var source by mutableStateOf<Source?>(null)

    /**
     * Remembers that a playlist or album page started (or shuffled) [songs], for its play/pause button,
     * and with [link], what "Playing from" opens.
     */
    internal fun markSource(id: String, songs: List<SongItem>, link: QueueSource? = null) {
        source = Source(id, songs.mapTo(HashSet()) { it.id }, link)
    }

    /** What the marked source opens, while the song playing is one of its songs (as [isSourceActive]). */
    internal fun activeLink(state: PlaybackUiState): QueueSource? = source?.takeIf { s -> state.currentSong?.id in s.songIds }?.link

    /**
     * [link] when "Playing from" names it: null when a Shell queue under another name is playing
     * ([anchorTitle]) or upstream's [queueTitle] names something else, so the text and what it opens
     * always agree.
     */
    internal fun playingFromLink(queueTitle: String?, anchorTitle: String?, link: QueueSource?): QueueSource? {
        if (link == null) return null
        if (anchorTitle != null && anchorTitle != link.title) return null
        val upstream = queueTitle?.takeIf { it.isNotBlank() }
        if (upstream != null && !upstream.equals(link.title, ignoreCase = true)) return null
        return link
    }

    /**
     * True while the queue playing came from the collection [id] holding [songs]: the page started it
     * and one of its songs is on, or (started elsewhere) the queue opens with that collection's songs.
     */
    fun isSourceActive(id: String, songs: List<SongItem>, state: PlaybackUiState): Boolean {
        val currentId = state.currentSong?.id ?: return false
        source?.let { s -> if (s.id == id) return currentId in s.songIds }
        if (songs.none { it.id == currentId }) return false
        val ids = songs.mapTo(HashSet()) { it.id }
        val head = state.queue.take(songs.size)
        return head.isNotEmpty() && head.count { it.id in ids } * 10 >= head.size * 9
    }
}

/** Where a queue Shell marked came from, so "Playing from" can open it. */
internal sealed interface QueueSource {
    val title: String

    data class Playlist(val item: PlaylistItem) : QueueSource {
        override val title: String get() = item.title
    }

    data class Album(val id: String, override val title: String) : QueueSource

    class Mix(val snapshot: MixSnapshot) : QueueSource {
        override val title: String get() = snapshot.title
    }
}

/**
 * Indices of upstream's autoplay songs (its radio and recommendations) after both the current entry
 * and the last of [headIds]; empty when no head song is queued. Songs the listener added stay.
 */
internal fun autoplayAfterHead(state: PlaybackUiState, headIds: Set<String>): Set<Int> {
    val lastHead = state.queue.indexOfLast { it.id in headIds }
    if (lastHead < 0) return emptySet()
    val from = maxOf(lastHead, state.currentQueueIndex) + 1
    return (from until state.queue.size).filterTo(HashSet()) { state.queue[it].queueSourceTitle.isRecommendationGeneratedQueueSource() }
}

/** How to take back a queue removal: [restore] puts the songs back, [discard] lets the undo go. */
internal class QueueUndo(val restore: () -> Unit, val discard: () -> Unit = {})

/**
 * Where a song just queued from the More menu landed, for its Undo: right after the current entry for
 * Play next. Add to queue lands at the end on desktop and iOS but before upstream's autoplay songs on
 * Android, so it is the first entry that differs from [before] (the queue when it was added), when
 * that is the song; else its last copy after the current one. Null when it isn't there (moved,
 * played, refused).
 */
internal fun addedQueueIndex(state: PlaybackUiState, songId: String, next: Boolean, before: List<SongItem>? = null): Int? {
    val current = state.currentQueueIndex
    val queue = state.queue
    if (next) return (current + 1).takeIf { queue.getOrNull(it)?.id == songId }
    if (before != null) {
        // The source too: an added copy can sit right before autoplay's own copy of the same song.
        val landed = queue.indices.firstOrNull { i ->
            i >= before.size || queue[i].id != before[i].id || queue[i].queueSourceTitle != before[i].queueSourceTitle
        }
        if (landed != null && landed > current && queue[landed].id == songId) return landed
    }
    return queue.indices.lastOrNull { it > current && queue[it].id == songId }
}

/** Queue edits Shell's queue surfaces make on this platform; a null [reorder] hides drag to reorder. */
internal class ShellQueueEditor(
    /** Removes these queue indices; null when nothing was removed. */
    val remove: (Set<Int>) -> QueueUndo?,
    /** The whole queue in a new order (old index at each position); false when the platform refused. */
    val reorder: ((List<Int>) -> Boolean)?,
)

/**
 * Desktop's undo for a queue removal: upstream exposes no restore there, so the songs go back on the
 * end of the queue and are then moved to where they were.
 */
internal object ShellQueueRestore {
    private val scope = kotlinx.coroutines.MainScope()

    fun reinsert(controller: PlaybackController, original: List<SongItem>, removed: List<Pair<Int, SongItem>>) {
        scope.launch {
            val before = controller.state.value.queue
            // Only songs actually gone: the platform may have refused the removal (locked queue).
            val missing = removed.filter { (_, song) -> before.count { it.id == song.id } < original.count { it.id == song.id } }
            if (missing.isEmpty()) return@launch
            controller.addToQueue(missing.map { it.second })
            val after = kotlinx.coroutines.withTimeoutOrNull(RESTORE_WAIT_MS) {
                controller.state.first { it.queue.size >= before.size + missing.size }
            }?.queue ?: return@launch
            if (after.size != before.size + missing.size) return@launch
            val order = before.indices.toMutableList()
            missing.forEachIndexed { k, (index, _) -> order.add(index.coerceIn(0, order.size), before.size + k) }
            controller.reorderQueue(order)
        }
    }

    private const val RESTORE_WAIT_MS = 2_000L
}

private fun PlaybackUiState.calm() = copy(
    positionMs = 0L,
    bufferedPositionMs = 0L,
    sleepTimerState = sleepTimerState.copy(remainingMs = null),
)

/**
 * Playback state without the position and sleep-timer countdown ticks, which update continuously:
 * screens that collect this recompose on song, queue, play/pause and mode changes only. Read the
 * position in a leaf with [rememberLivePosition], and the countdown from `controller.state` in a leaf.
 */
@androidx.compose.runtime.Composable
internal fun PlaybackController.rememberCalmState(): androidx.compose.runtime.State<PlaybackUiState> {
    val flow = androidx.compose.runtime.remember(this) {
        state.map { it.calm() }.distinctUntilChanged()
    }
    return flow.collectAsState(androidx.compose.runtime.remember(this) { state.value.calm() })
}

/** The playback position, polled while playing; only composables that read [ms] recompose. */
@androidx.compose.runtime.Stable
internal class LivePosition(initial: Long) {
    var ms by androidx.compose.runtime.mutableLongStateOf(initial)
}

@androidx.compose.runtime.Composable
internal fun rememberLivePosition(controller: PlaybackController, playing: Boolean, songId: String?): LivePosition {
    val live = androidx.compose.runtime.remember(controller) { LivePosition(controller.currentPositionMs()) }
    // Only while a window is actually showing. On desktop this poll is not the cheap default: it takes
    // the player lock and reads the native audio clock, four times a second, and it was undoing
    // upstream's own backoff for a hidden window. Nothing is drawing the seek bar then anyway; the
    // position is read once more as soon as a window comes back. On Android it stops while the
    // activity is stopped (screen off, app in the background), when upstream backs its own player
    // poll off to 1 s; it reads again first thing on start, so the seek bar is right after unlock.
    val visible = app.turtleplayer.ui.components.shellVisible()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(controller, songId, playing, visible, lifecycle) {
        live.ms = controller.currentPositionMs()
        if (!playing || !visible) return@LaunchedEffect
        lifecycle.whileStarted {
            while (true) {
                live.ms = controller.currentPositionMs()
                kotlinx.coroutines.delay(250)
            }
        }
    }
    return live
}

/**
 * "Less like this" from any surface: one at a time, outliving the sheet or panel that asked, and
 * skipping only if that song is still the one playing.
 */
internal object ShellActions {
    private val scope = kotlinx.coroutines.MainScope()
    private var lessJob: kotlinx.coroutines.Job? = null

    /** Starts the Infinity Mix; returns false (via [onEmpty]) when our engine has nothing yet. */
    fun playInfinity(controller: PlaybackController, title: String, onEmpty: () -> Unit = {}) {
        // First time: let the listener pick genres and moods before anything plays.
        if (!app.turtleplayer.bridge.TurtleBridge.infinity.value.configured) {
            ShellInfinity.sheetOpen = true
            return
        }
        ShellInfinity.play(controller, title, onNothing = onEmpty)
    }

    /**
     * Starts a radio from [song] as a new queue occurrence, so the last queue's tags and short-term
     * learning stop applying even when the song playing does not change. Waits only briefly for that.
     */
    fun startRadio(controller: PlaybackController, song: SongItem) {
        scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(OCCURRENCE_WAIT_MS) { app.turtleplayer.bridge.TurtleBridge.beginOccurrence() }
            controller.startRadio(song)
        }
    }

    private const val OCCURRENCE_WAIT_MS = 250L

    fun lessLikeThis(controller: PlaybackController, song: SongItem) {
        if (lessJob?.isActive == true) return
        lessJob = scope.launch {
            app.turtleplayer.bridge.TurtleBridge.lessLikeThis(song)
            kotlinx.coroutines.delay(250)
            if (controller.state.value.currentSong?.id == song.id) controller.skipToNext()
        }
    }

    /**
     * Undo for [lessLikeThis]: waits for the mark (so the undo never overtakes it), takes back the
     * Infinity Mix's pass and, with [takeBackMark] (false when the song was marked before the tap), the
     * mark. With [returnTo], goes back to the song if the skip moved past it.
     */
    fun undoLessLikeThis(controller: PlaybackController, song: SongItem, returnTo: Boolean, takeBackMark: Boolean = true) {
        scope.launch {
            lessJob?.join()
            app.turtleplayer.bridge.TurtleBridge.undoLessLikeThis(song, takeBackMark)
            if (returnTo) returnIndex(controller.state.value, song.id)?.let(controller::playQueueIndex)
        }
    }
}

/** Where Undo goes back to [songId]: its nearest copy before the current entry; null while it is still current. */
internal fun returnIndex(state: PlaybackUiState, songId: String): Int? {
    if (state.currentSong?.id == songId) return null
    return (state.currentQueueIndex - 1 downTo 0).firstOrNull { state.queue.getOrNull(it)?.id == songId }
}
