package app.turtleplayer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** A confirmed change, valid only in this order. A swap never moves the buffered next song. */
internal class MixChange(val ids: List<String>, val first: Int, private val earlier: Int?) {
    fun matches(queue: List<SongItem>, current: Int): Boolean =
        current in 0 until first && ids.size == queue.size && ids.indices.all { ids[it] == queue[it].id }

    fun sooner(current: Int): List<Int>? {
        val target = earlier?.takeIf { current >= 0 && it > current + 1 } ?: return null
        return ids.indices.map { index ->
            when (index) {
                first -> target
                target -> first
                else -> index
            }
        }
    }
}

/** The mix's next songs that a re-steer leaves alone (InfinityMix.resteerRemovals keeps the same). */
private const val KEPT_NEXT = 2

/** How a re-steer ended. */
internal enum class InfinitySteer {
    /** New songs are queued and the old picks they replace are gone. */
    REMIXED,

    /** New songs are queued, behind songs that stay: old picks the player kept, or ones the listener put there. */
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
    private val next: (suspend (count: Int, queued: Set<String>) -> InfinityBatch?)? = null,
    private val removals: suspend (queueIds: List<String>, currentIndex: Int) -> Set<Int> = { ids, index -> TurtleBridge.infinityResteerRemovals(ids, index) },
    private val landMs: Long = 3_000L,
    private val trimMs: Long = 1_000L,
    /** Told which queued songs are the mix's own whenever that changes, so a relaunch can still tell them from the listener's. */
    private val onOwned: (Set<String>) -> Unit = {},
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

    // Ids the mix itself queued, that have been in the queue ever since and that the listener has not placed themselves.
    private var owned: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            onOwned(value)
        }
    private var skippedArtists by mutableStateOf(emptySet<String>())

    fun skipping(id: String): Boolean = id in skippedArtists

    /** Only future picks change. An undo from a previous mix cannot change this one. */
    fun skipArtist(id: String): () -> Unit {
        val mix = epoch
        skippedArtists = skippedArtists + id
        return { if (mix == epoch) skippedArtists = skippedArtists - id }
    }
    var change by mutableStateOf<MixChange?>(null)
        private set

    /** A mix opened with [ids] of its own (or none is playing any more): everything still under way for the last one stops. */
    fun reset(ids: Collection<String> = emptyList()) {
        skippedArtists = emptySet()
        change = null
        epoch++
        supersede()
        owed = 0
        owedHead = emptySet()
        owned = ids.toSet()
    }

    /** The listener put this song where it is, so it is theirs now: a re-steer leaves it alone. */
    fun placed(id: String) {
        owned = owned - id
    }

    /** Stops gathering songs for a setting that has just changed. */
    fun supersede() {
        change = null
        gathering?.cancel()
    }

    /** The queue changed: a pick the listener took out is no longer the mix's, should they add it back. */
    fun seen(queueIds: Collection<String>) {
        // Once two occurrences exist, the survivor could be a manual addition.
        owned = ownedIn(queueIds, owned)
        if (change?.ids != queueIds) change = null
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
            if (mine != revision || mix != epoch || !active(controller)) return@withLock InfinitySteer.SUPERSEDED
            val replaced = old.take(added.size)
            val trimmed = trim(controller, replaced.toHashSet(), mix, mine)
            if (mine != revision || mix != epoch || !active(controller)) return@withLock InfinitySteer.SUPERSEDED
            val now = controller.state.value
            val ids = now.queue.map { it.id }
            val first = ids.indexOfFirst { it in added }
            if (first > now.currentQueueIndex && now.currentQueueIndex >= 0 && ids.count { it == ids[first] } == 1) {
                val earlier = if (ids.distinct().size != ids.size) null else {
                    (now.currentQueueIndex + 2 until first).firstOrNull { ids[it] in owned }
                }
                change = MixChange(ids, first, earlier)
            }
            // With nothing of the mix's to replace, songs that stand in front of the new ones are not re-mixed.
            val behindOthers = replaced.isEmpty() && first > now.currentQueueIndex + KEPT_NEXT + 1
            if (trimmed && !behindOthers) InfinitySteer.REMIXED else InfinitySteer.ADDED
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
        // A manual addition can race either the lookup or commit. Never claim its slot.
        val existing = controller.state.value.queue.mapTo(HashSet()) { it.id }
        val fresh = songs.filterNot { song -> song.id in existing || song.artists.any { it.id in skippedArtists } }.distinctBy { it.id }
        val requested = fresh.mapTo(HashSet()) { it.id }
        if (fresh.isEmpty()) {
            batch.retract(ids)
            return Append.Nothing
        }
        if (head.isEmpty()) controller.addToQueue(fresh) else ShellQueue.appendBehindHead(controller, head, fresh)
        // Android appends asynchronously; a player may also refuse some songs or all of them.
        withTimeoutOrNull(landMs) { controller.state.first { s -> present(s, requested).size == requested.size } }
        val counts = controller.state.value.queue.groupingBy { it.id }.eachCount()
        val landed = requested.filterTo(HashSet()) { counts[it] == 1 }
        if (landed.size < ids.size) batch.retract(ids - landed)
        if (mix != epoch || !active(controller)) return Append.Superseded
        if (landed.isEmpty()) return Append.Nothing
        owned = owned + landed
        owed = 0
        owedHead = emptySet()
        return Append.Landed(landed)
    }

    private suspend fun gather(count: Int, queued: Set<String>): InfinityBatch? =
        coroutineScope {
            val job = async {
                if (next != null) next(count, queued)
                else TurtleBridge.infinityDraft(count, queued, skippedArtists)?.let(::BridgeBatch)
            }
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
    private suspend fun trim(controller: PlaybackController, ids: Set<String>, mix: Int, mine: Int): Boolean {
        repeat(TRIM_TRIES) {
            val state = controller.state.value
            val indices = removable(state).filterTo(HashSet()) { state.queue[it].id in ids }
            val now = controller.state.value
            if (mine != revision || mix != epoch || !active(controller)) return true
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

/** The songs of [owned] that are certainly still the mix's: in the queue exactly once, since of two copies one may be the listener's. */
internal fun ownedIn(queueIds: Collection<String>, owned: Set<String>): Set<String> {
    val copies = queueIds.groupingBy { it }.eachCount()
    return owned.filterTo(HashSet()) { copies[it] == 1 }
}
