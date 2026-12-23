package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.FeedbackReceipt
import app.turtleplayer.bridge.FeedbackResult
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_less_failed
import app.turtleplayer.ui.generated.resources.shell_less_undo_failed
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.getString

/** Player actions any surface can start, which outlive the sheet or panel that asked. */
internal object ShellActions {
    private val scope = kotlinx.coroutines.MainScope()

    /**
     * Starts the Infinity Mix. The first time, the sheet opens so the listener can pick genres and moods;
     * the sheet also says what to do when nothing could be started.
     */
    fun playInfinity(controller: PlaybackController, title: String) {
        if (!TurtleBridge.infinity.value.configured) {
            ShellInfinity.sheetOpen = true
            return
        }
        ShellInfinity.play(controller, title)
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

    private val less =
        LessLikeThis(scope) { notice ->
            val text = if (notice == LessNotice.MARK_FAILED) Res.string.shell_less_failed else Res.string.shell_less_undo_failed
            scope.launch { ShellSnackbar.show(getString(text)) }
        }

    /** See [LessLikeThis.mark]. Keep the result to offer Undo for exactly this tap. */
    fun lessLikeThis(controller: PlaybackController, song: SongItem, blocked: Boolean = false): LessAction = less.mark(controller, song, blocked)

    /** See [LessLikeThis.undo]. */
    fun undoLessLikeThis(action: LessAction) = less.undo(action)
}

/** Turtle's side of "less like this"; tests replace it. */
internal interface FeedbackMarks {
    suspend fun mark(song: SongItem): FeedbackReceipt

    suspend fun undo(receipt: FeedbackReceipt): FeedbackResult
}

private object TurtleMarks : FeedbackMarks {
    override suspend fun mark(song: SongItem) = TurtleBridge.lessLikeThis(song)

    override suspend fun undo(receipt: FeedbackReceipt) = TurtleBridge.undoLessLikeThis(receipt)
}

/** What the listener has to be told about a tap that did not work. */
internal enum class LessNotice { MARK_FAILED, UNDO_FAILED }

/**
 * One place in one queue: an entry by its index and the songs in front of it, since the player gives
 * entries no id and a song can be queued twice. The songs behind may change (autoplay, a retuned mix).
 */
internal class QueuePlace private constructor(
    val index: Int,
    val songId: String,
    private val before: List<String>,
    private val behind: Set<String>,
) {
    /**
     * [queue] still has this entry where it was. With nothing in front, a new queue opening with the same
     * song looks alike, so something that was behind it must still be. A song that was alone in its queue
     * has neither, and passes only as [grown]: when songs are expected to have been added behind it.
     */
    fun isIn(queue: List<SongItem>, grown: Boolean = false): Boolean {
        if (queue.getOrNull(index)?.id != songId) return false
        for (i in before.indices) if (queue[i].id != before[i]) return false
        if (before.isNotEmpty()) return true
        if (behind.isEmpty()) return grown || queue.size == 1
        return queue.drop(index + 1).any { it.id in behind }
    }

    /** This entry is the one playing. False when it can't be told. */
    fun isCurrent(state: PlaybackUiState): Boolean =
        state.currentQueueIndex == index && state.currentSong?.id == songId && isIn(state.queue)

    fun isSameAs(other: QueuePlace): Boolean = index == other.index && songId == other.songId && before == other.before

    companion object {
        /** Where [songId] is playing in [state]; null when another song is on. */
        fun of(state: PlaybackUiState, songId: String): QueuePlace? {
            val index = state.currentQueueIndex
            if (state.currentSong?.id != songId || state.queue.getOrNull(index)?.id != songId) return null
            val ids = state.queue.map { it.id }
            return QueuePlace(index, songId, ids.take(index), ids.drop(index + 1).toSet())
        }
    }
}

/** One "less like this" tap: what it marked, the entry that was playing, and where its own skip led. */
internal class LessAction(
    val controller: PlaybackController,
    val song: SongItem,
    /** The entry playing at the tap; null when another song was on, and then nothing is skipped. */
    val place: QueuePlace?,
    /** The song is also blocked upstream, which holds whatever becomes of this mark. */
    val blocked: Boolean,
) {
    /** Where the skip landed. [commands] is the player's count of queue commands then. */
    class Landing(val index: Int, val songId: String?, val commands: Long)

    /** The player's count of queue commands at the tap (always 0 on phones, which don't count them). */
    val commands: Long = controller.playbackReplacementGeneration
    val receipt = CompletableDeferred<FeedbackReceipt>()

    /** Completed with null when this action did not move the player on. */
    val landing = CompletableDeferred<Landing?>()
    var undone = false
}

/**
 * "Less like this" and its Undo, outliving the sheet or panel that asked. Every tap is its own
 * [LessAction]: taps on different songs never wait for or drop each other (the bridge keeps changes to
 * one song in order), and only a repeat of a tap still under way is folded into it. Runs on the main thread.
 */
internal class LessLikeThis(
    private val scope: CoroutineScope,
    private val marks: FeedbackMarks = TurtleMarks,
    private val tell: (LessNotice) -> Unit,
) {
    private val pending = ArrayList<LessAction>()

    /**
     * Marks [song], then skips it if the entry playing now still is by then. A mark that did not take is
     * told, unless the song is [blocked] too: then it stays away regardless.
     */
    fun mark(controller: PlaybackController, song: SongItem, blocked: Boolean = false): LessAction {
        val place = QueuePlace.of(controller.state.value, song.id)
        pending.firstOrNull { it.isRepeatedBy(controller, song, place, blocked) }?.let { return it }
        val action = LessAction(controller, song, place, blocked)
        pending += action
        scope.launch {
            try {
                val receipt = marks.mark(song)
                action.receipt.complete(receipt)
                if (!blocked && !receipt.taken) tell(LessNotice.MARK_FAILED)
                action.landing.complete(skip(action))
            } finally {
                action.receipt.cancel()
                action.landing.complete(null)
                pending -= action
            }
        }
        return action
    }

    /**
     * Takes back what [action] did and nothing else: its mark, and its skip when that is still the last
     * thing that happened to the player. A second Undo of the same action does nothing.
     */
    fun undo(action: LessAction) {
        if (action.undone) return
        action.undone = true
        scope.launch {
            val receipt = action.receipt.await()
            if (receipt.taken && marks.undo(receipt) == FeedbackResult.FAILED) tell(LessNotice.UNDO_FAILED)
        }
        // Apart: taking the mark back can wait for the Infinity Mix, the song should not.
        scope.launch { goBack(action) }
    }

    private fun LessAction.isRepeatedBy(controller: PlaybackController, song: SongItem, place: QueuePlace?, blocked: Boolean): Boolean {
        if (undone || this.controller !== controller || this.song.id != song.id || this.blocked != blocked) return false
        val mine = this.place ?: return place == null
        return place != null && mine.isSameAs(place)
    }

    private suspend fun skip(action: LessAction): LessAction.Landing? {
        val from = action.place ?: return null
        val player = action.controller
        if (action.undone || player.playbackReplacementGeneration != action.commands || !from.isCurrent(player.state.value)) return null
        val last = player.state.value.queue.lastIndex
        player.skipToNext()
        val commands = player.playbackReplacementGeneration
        // The song and the index arrive one after the other; both have to show the new entry.
        val state =
            withTimeoutOrNull(LAND_TIMEOUT_MS) {
                player.state.first { it.currentQueueIndex != from.index && it.queue.getOrNull(it.currentQueueIndex)?.id == it.currentSong?.id }
            } ?: return null
        // Anywhere else, or after another command, it was not this skip that got there.
        val next = state.currentQueueIndex == from.index + 1 || (state.currentQueueIndex == 0 && from.index == last)
        if (!next || player.playbackReplacementGeneration != commands || !from.isIn(state.queue, grown = true)) return null
        return LessAction.Landing(state.currentQueueIndex, state.currentSong?.id, commands)
    }

    private suspend fun goBack(action: LessAction) {
        val from = action.place ?: return
        val landing = action.landing.await() ?: return
        val player = action.controller
        val state = player.state.value
        if (player.playbackReplacementGeneration != landing.commands) return
        if (state.currentQueueIndex != landing.index || state.currentSong?.id != landing.songId) return
        if (from.isIn(state.queue, grown = true)) player.playQueueIndex(from.index)
    }

    private val FeedbackReceipt.taken get() = result == FeedbackResult.APPLIED || result == FeedbackResult.ALREADY_APPLIED

    private companion object {
        /** Desktop resolves the next song before it changes to it; the last song in a queue never does. */
        const val LAND_TIMEOUT_MS = 15_000L
    }
}
