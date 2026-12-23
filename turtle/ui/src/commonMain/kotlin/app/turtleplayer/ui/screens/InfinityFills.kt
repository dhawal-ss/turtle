package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.InfinityDraft
import app.turtleplayer.bridge.TurtleBridge
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Songs the bridge picked for the mix. They are the mix's own only between [commit] and [retract]. */
internal interface InfinityBatch {
    val songs: List<SongItem>

    /** Claims the songs right before they are queued; returns those still wanted (none once the mix is over). */
    suspend fun commit(): List<SongItem>

    /** The player never took the songs [ids]. */
    suspend fun retract(ids: Set<String>)
}

private class BridgeBatch(private val draft: InfinityDraft) : InfinityBatch {
    override val songs: List<SongItem> get() = draft.songs

    override suspend fun commit(): List<SongItem> = TurtleBridge.infinityCommit(draft)

    override suspend fun retract(ids: Set<String>) = TurtleBridge.infinityRetract(draft, ids)
}

/** How a re-steer ended. */
internal enum class InfinitySteer {
    /** New songs are queued and the old picks they replace are gone. */
    REMIXED,

    /** New songs are queued, but the player kept the old picks in front of them. */
    ADDED,

    /** Nothing new could be found or queued: Up next is as it was. */
    KEPT,

    /** A newer change, another queue or a new mix took over; it reports for itself. */
    SUPERSEDED,
}

/**
 * The Infinity Mix's queue top-ups and re-steers, one at a time. Old picks leave the queue only once
 * their replacements are seen in it, and only picks the mix put there itself: a song the listener
 * added, or one queued more than once, always stays. A change of the dial or the picks drops whatever
 * is still being gathered for the old setting. [next] and [removals] ask the bridge (tests pass their
 * own); [active] says the mix is still the queue playing.
 */
internal class InfinityFills(
    private val active: (PlaybackController) -> Boolean,
    private val next: suspend (count: Int, queued: Set<String>) -> InfinityBatch? = { count, queued -> TurtleBridge.infinityDraft(count, queued)?.let(::BridgeBatch) },
    private val removals: suspend (queueIds: List<String>, currentIndex: Int) -> Set<Int> = { ids, index -> TurtleBridge.infinityResteerRemovals(ids, index) },
    private val landMs: Long = 3_000L,
    private val trimMs: Long = 1_000L,
) {
    // Held while a batch is gathered and queued, and through a re-steer.
    private val lock = Mutex()

    // The batch being gathered; [supersede] cancels it, never the queueing that follows.
    private var gathering: Deferred<InfinityBatch?>? = null

    // Moves on with every queue Shell starts as the mix, so work for the last one stops.
    private var epoch = 0

    // Moves on with every re-steer: only the newest runs.
    private var revision = 0

    // Songs a superseded fill still owed, and the opening songs they were to go behind.
    private var owed = 0
    private var owedHead: Set<String> = emptySet()

    // Ids the mix itself queued and that have been in the queue ever since.
    private val owned = HashSet<String>()

    /** A mix opened with [ids] (or none is playing any more): everything still under way for the last one stops. */
    fun reset(ids: Collection<String> = emptyList()) {
        epoch++
        supersede()
        owed = 0
        owedHead = emptySet()
        owned.clear()
        owned += ids
    }

    /** Stops gathering songs for a setting that has just changed. */
    fun supersede() {
        gathering?.cancel()
    }

    /** The queue changed: a pick the listener took out is no longer the mix's, should they add it back. */
    fun seen(queueIds: Collection<String>) {
        owned.retainAll(queueIds.toHashSet())
    }

    /** [fill], unless a fill or re-steer is already running: that one tops the queue up. */
    suspend fun fillIfIdle(controller: PlaybackController, count: Int) {
        if (!lock.tryLock()) return
        try {
            append(controller, count, emptySet())
        } finally {
            lock.unlock()
        }
    }

    /** Appends [count] more mix songs once any fill or re-steer in flight is done; behind [head] when given. */
    suspend fun fill(controller: PlaybackController, count: Int, head: Set<String> = emptySet()) {
        if (count <= 0) return
        val mix = epoch
        lock.withLock { if (mix == epoch) append(controller, count, head) }
    }

    /**
     * Re-mixes Up next for a changed setting: gathers at least [count] new songs, queues them, and then
     * takes out the old picks they replace. The mix's next two stay, so nothing changes under the
     * listener's hand. When fewer songs come back than asked for, only as many old ones go.
     */
    suspend fun resteer(controller: PlaybackController, count: Int): InfinitySteer {
        val mine = ++revision
        val mix = epoch
        supersede()
        return lock.withLock {
            if (mine != revision || mix != epoch || !active(controller)) return@withLock InfinitySteer.SUPERSEDED
            val state = controller.state.value
            val old = removable(state).map { state.queue[it].id }
            val want = maxOf(count, old.size, owed)
            val added =
                when (val r = append(controller, want, owedHead)) {
                    is Append.Landed -> r.ids
                    Append.Nothing -> return@withLock InfinitySteer.KEPT
                    Append.Superseded -> return@withLock InfinitySteer.SUPERSEDED
                }
            val replaced = if (added.size >= minOf(count, old.size)) old else old.take(added.size)
            if (trim(controller, replaced.toHashSet(), mix)) InfinitySteer.REMIXED else InfinitySteer.ADDED
        }
    }

    private sealed interface Append {
        class Landed(val ids: Set<String>) : Append

        data object Nothing : Append

        data object Superseded : Append
    }

    /**
     * Gathers and appends [count] more mix songs; call with [lock] held. Behind the opening songs
     * ([head]), upstream's autoplay queued meanwhile goes first. Returns once the songs show in the
     * queue, so whatever takes the lock next sees them.
     */
    private suspend fun append(controller: PlaybackController, count: Int, head: Set<String>): Append {
        val mix = epoch
        val queued = controller.state.value.queue.mapTo(HashSet()) { it.id }
        val batch =
            try {
                gather(count, queued)
            } catch (e: CancellationException) {
                // This caller itself was cancelled, not only what it was gathering.
                currentCoroutineContext().ensureActive()
                if (mix == epoch) {
                    owed = maxOf(owed, count)
                    owedHead = owedHead + head
                }
                return Append.Superseded
            }
        if (mix != epoch || !active(controller)) return Append.Superseded
        if (batch == null || batch.songs.isEmpty()) return Append.Nothing
        val songs = batch.commit()
        if (songs.isEmpty()) return Append.Nothing
        val ids = songs.mapTo(HashSet()) { it.id }
        // The listener may have started something else while the bridge worked.
        if (mix != epoch || !active(controller)) {
            batch.retract(ids)
            return Append.Superseded
        }
        if (head.isEmpty()) controller.addToQueue(songs) else ShellQueue.appendBehindHead(controller, head, songs)
        // Android appends asynchronously; a player may also refuse some songs or all of them.
        withTimeoutOrNull(landMs) { controller.state.first { s -> present(s, ids).size == ids.size } }
        val landed = present(controller.state.value, ids)
        if (landed.size < ids.size) batch.retract(ids - landed)
        if (landed.isEmpty()) return Append.Nothing
        owned += landed
        owed = 0
        owedHead = emptySet()
        return Append.Landed(landed)
    }

    private suspend fun gather(count: Int, queued: Set<String>): InfinityBatch? =
        coroutineScope {
            val job = async { next(count, queued) }
            gathering = job
            try {
                job.await()
            } finally {
                if (gathering === job) gathering = null
            }
        }

    private fun present(state: PlaybackUiState, ids: Set<String>): Set<String> = state.queue.mapNotNullTo(HashSet()) { s -> s.id.takeIf { it in ids } }

    /** Queue indices a re-steer may take out now: what the bridge names, less any song the mix cannot be sure is its own. */
    private suspend fun removable(state: PlaybackUiState): List<Int> {
        val ids = state.queue.map { it.id }
        val copies = ids.groupingBy { it }.eachCount()
        return removals(ids, state.currentQueueIndex).filter { i -> ids.getOrNull(i)?.let { it in owned && copies[it] == 1 } == true }.sorted()
    }

    /** Takes the old picks [ids] out, judged again on the queue as it is now; false when the player kept them. */
    private suspend fun trim(controller: PlaybackController, ids: Set<String>, mix: Int): Boolean {
        repeat(TRIM_TRIES) {
            val state = controller.state.value
            val indices = removable(state).filterTo(HashSet()) { state.queue[it].id in ids }
            val now = controller.state.value
            if (mix != epoch || !active(controller)) return true
            // Moved while the bridge looked: these indices would hit other songs.
            if (now.currentQueueIndex != state.currentQueueIndex || now.queue != state.queue) return@repeat
            if (indices.isEmpty()) return true
            val gone = indices.mapTo(HashSet()) { state.queue[it].id }
            ShellQueue.remove(controller, indices)
            return withTimeoutOrNull(trimMs) { controller.state.first { s -> present(s, gone).isEmpty() } } != null
        }
        return false
    }

    private companion object {
        const val TRIM_TRIES = 3
    }
}
