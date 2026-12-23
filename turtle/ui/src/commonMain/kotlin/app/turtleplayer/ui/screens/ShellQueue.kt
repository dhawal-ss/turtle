package app.turtleplayer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.isRecommendationGeneratedQueueSource
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.flow.first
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

    /** The name Shell last gave a queue, to hand to [rollBack] when the player refuses the next one. */
    internal fun mark(): Any? = anchor

    /** Puts back what [mark] returned: the player never took the queue Shell just tried to start. */
    internal fun rollBack(mark: Any?) {
        anchor = mark as Anchor?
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
     * Waits until the player's queue is the one Shell just started with [songs]: one of them is playing
     * and nothing but them and upstream's autoplay is queued. A song of theirs sitting in the old queue
     * is not enough. False after [timeoutMs].
     */
    internal suspend fun started(controller: PlaybackController, songs: List<SongItem>, timeoutMs: Long): Boolean {
        val ids = songs.mapTo(HashSet()) { it.id }
        return withTimeoutOrNull(timeoutMs) {
            controller.state.first { s ->
                s.currentSong?.id in ids && s.queue.isNotEmpty() &&
                    s.queue.all { it.id in ids || it.queueSourceTitle.isRecommendationGeneratedQueueSource() }
            }
        } != null
    }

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
        com.metrolist.shared.turtle.TurtleUiSlots.desktopExtras?.queueEdits?.let {
            it.apply(controller.state.value.queue, indices)
            return
        }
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
