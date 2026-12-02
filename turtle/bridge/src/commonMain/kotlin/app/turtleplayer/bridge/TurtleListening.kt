package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.events.ListeningStats
import app.turtleplayer.events.ListeningStatsBuilder
import app.turtleplayer.events.ListeningTrack
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalTimeResolver
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * One song in a listening summary with the upstream item needed to play it, when it can be found.
 *
 * [song] is null for a song that only exists in imported history: nothing on the device knows its
 * YouTube id, so it can be counted and named but not played. The UI shows such a row without a play
 * action rather than guessing an id or building an artwork URL.
 */
data class ListeningSong(
    val entry: ListeningTrack,
    val song: SongItem?,
)

/** A finished summary: the figures, and the top songs paired with what can play them. */
data class ListeningSummary(
    val stats: ListeningStats,
    val songs: List<ListeningSong>,
)

/**
 * Where the summary of one window stands. [data] survives a later failure, as elsewhere in the
 * bridge, so a page that has numbers keeps showing them.
 */
data class ListeningState(
    val window: ListeningWindow = ListeningWindow.FOUR_WEEKS,
    val data: ListeningSummary? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loadedAtMs: Long? = null,
)

/**
 * Summarizes the stored listening history for Shell's listening page.
 *
 * The history is read a page at a time through [SqlitePlayEventStore.playsAfter] and folded into a
 * [ListeningStatsBuilder], so a years-long log (an imported one can hold a hundred thousand plays)
 * never sits in memory at once and the playback path is never blocked for longer than one page.
 * Nothing is computed until a window is asked for, and nothing listens to new plays: the page is for
 * reading now, not a figure that ticks while the app sits in the tray.
 *
 * Each window's result is kept for [maxAgeMs] and recomputed on Retry or when the stored history
 * changes ([invalidate]), so moving between windows and back costs nothing. One computation at a time
 * per window; a second ask joins the first.
 *
 * Stored rows are read as they are, not through the taste lens: resetting what the recommendations
 * learn must not rewrite what the listener actually played. For the same reason the end-reason
 * figures count only plays this device labelled itself ([ListeningStats.labelledPlays]).
 */
class TurtleListening(
    private val store: suspend () -> SqlitePlayEventStore?,
    /** The upstream item for a YouTube id, from everything the app has seen ([SongCache]). */
    private val resolve: suspend (String) -> SongItem?,
    /** Keeps only what the listener's content blocks allow (upstream's `BlockedContent`). */
    private val blocked: (List<SongItem>) -> List<SongItem> = { BlockedContent.filterItems(it).filterIsInstance<SongItem>() },
    /** True for a song or artist the listener hid in Turtle. */
    private val hidden: (SongItem) -> Boolean = { TurtleBridge.hiddenSet.hides(it) },
    private val dayOf: (Long) -> Long,
    private val time: LocalTimeResolver,
    private val clock: Clock = Clock.System,
    private val scope: CoroutineScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t -> TurtleLog.error("listening: summary failed", t) },
        ),
    private val pageSize: Int = PAGE_SIZE,
    private val maxAgeMs: Long = MAX_AGE_MS,
) {
    private val mutable = MutableStateFlow(ListeningState())
    val state: StateFlow<ListeningState> = mutable.asStateFlow()

    private val lock = Mutex()
    private val kept = HashMap<ListeningWindow, Pair<Long, ListeningSummary>>()

    // Bumped by [invalidate]: a computation started before it read the old history, so its result
    // is neither kept nor shown, and a later ask never joins it.
    private var generation = 0L
    private val inFlight = HashMap<ListeningWindow, Pair<Long, Deferred<ListeningSummary?>>>()

    /** Shows [window], from what is kept when it is fresh, and computes it otherwise. */
    fun select(
        window: ListeningWindow,
        force: Boolean = false,
    ) {
        scope.launch { summarize(window, force) }
    }

    /** As [select], waiting for the result. Joins a computation already running for [window]. */
    suspend fun summarize(
        window: ListeningWindow,
        force: Boolean = false,
    ): ListeningState = summarize(window, force, onlyIfShown = false)

    /** With [onlyIfShown], does nothing once another window is shown: a recompute never takes over the page. */
    private suspend fun summarize(
        window: ListeningWindow,
        force: Boolean,
        onlyIfShown: Boolean,
    ): ListeningState {
        val running =
            lock.withLock {
                if (onlyIfShown && mutable.value.window != window) return@withLock null
                val joinable = inFlight[window]?.takeIf { it.first == generation && it.second.isActive }
                val fresh = kept[window]?.takeIf { !force && clock.nowMs() - it.first < maxAgeMs }
                if (fresh != null && joinable == null) {
                    mutable.value = ListeningState(window, fresh.second, loading = false, failed = false, loadedAtMs = fresh.first)
                    return@withLock null
                }
                // The window being left behind leaves nothing on screen: its figures belong to it, not to this one.
                mutable.value = ListeningState(window, kept[window]?.second, loading = true, loadedAtMs = kept[window]?.first)
                joinable ?: (generation to scope.async { compute(window) }).also { inFlight[window] = it }
            }
        if (running == null) return mutable.value
        val summary = running.second.await()
        lock.withLock { if (inFlight[window]?.second === running.second) inFlight.remove(window) }
        return publish(window, summary, running.first)
    }

    /**
     * The stored history changed (a play removed, history cleared, an import added or removed): kept
     * summaries are dropped and the period last shown is computed again, even with the page closed,
     * so it never comes back with the old figures. A page never opened costs nothing.
     */
    suspend fun invalidate() {
        lock.withLock {
            generation++
            kept.clear()
            inFlight.clear()
        }
        val shown = mutable.value
        // Checked again under the lock: the listener may have chosen another period since.
        if (shown.data != null || shown.loading) scope.launch { summarize(shown.window, force = true, onlyIfShown = true) }
    }

    private suspend fun publish(
        window: ListeningWindow,
        summary: ListeningSummary?,
        gen: Long,
    ): ListeningState {
        val at = clock.nowMs()
        lock.withLock {
            // Computed from the history before an invalidate: neither kept nor shown. Checked and
            // shown under the lock, so an invalidate cannot land in between.
            if (gen != generation) return mutable.value
            if (summary != null) kept[window] = at to summary
            mutable.update { current ->
                if (current.window != window) {
                    current
                } else if (summary == null) {
                    current.copy(loading = false, failed = true)
                } else {
                    ListeningState(window, summary, loading = false, failed = false, loadedAtMs = at)
                }
            }
        }
        return mutable.value
    }

    /** Null on any failure: the page then offers Retry and keeps whatever figures it had. */
    private suspend fun compute(window: ListeningWindow): ListeningSummary? =
        try {
            val db = store() ?: return null
            val now = clock.nowMs()
            val from = window.startMs(now)
            val builder = ListeningStatsBuilder(window, now, dayOf, time)
            var pages = 0
            var atMs = Long.MIN_VALUE
            var id = Long.MIN_VALUE
            while (true) {
                val page = db.playsAfter(from, atMs, id, pageSize)
                if (page.isEmpty()) break
                builder.add(page)
                pages++
                val last = page.last()
                atMs = last.startedAtMs
                id = last.id
                if (page.size < pageSize) break
                // Let anything else on this dispatcher run between pages.
                yield()
            }
            // Which artists are new needs the history before the window, so it cannot come from the
            // fold; over all time there is no "before", and every artist would count as new.
            val newArtists = if (window == ListeningWindow.ALL) null else db.artistsFirstHeardSince(from)
            // Whether anything at all was played before the window, which decides whether a streak
            // reaching its first day is really that short or only looks it.
            val before = from > 0 && (db.firstStoredPlayMs() ?: from) < from
            val stats = builder.build(newArtists, historyBeforeWindow = before)
            val songs = stats.topTracks.map { ListeningSong(it, playable(it)) }
            TurtleLog.info("listening: ${window.name} summary over ${stats.plays} plays ($pages pages)")
            ListeningSummary(stats, songs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: could not summarize ${window.name}", e)
            null
        }

    /**
     * What plays this song: the upstream item the app has seen, which carries artwork and the album,
     * or failing that an item built from the play's own metadata, which streams but has no artwork.
     *
     * Null for a song nothing on the device can play, and for one the listener has told the app to
     * keep away from them — a hidden song, a blocked artist, something explicit with explicit hidden.
     * The page still lists and counts it, because it was played and the figures have to add up, but
     * its row has no play action and it never reaches the Play or Shuffle queue.
     */
    private suspend fun playable(top: ListeningTrack): SongItem? {
        val id = top.track.youtubeId ?: return null
        val item =
            resolve(id) ?: SongItem(
                id = id,
                title = top.track.title,
                thumbnail = null,
                artists =
                    top.track.artists
                        .filter { it.isNotBlank() }
                        .map { ArtistTiny(null, it) },
                album = null,
                duration =
                    top.track.durationMs
                        ?.takeIf { it > 0 }
                        ?.div(1000),
                isExplicit = top.track.explicit,
            )
        return item.takeIf { allowed(it) }
    }

    /** Fails open: when the block lists cannot be read, a song is offered rather than lost. */
    private fun allowed(song: SongItem): Boolean =
        try {
            blocked(listOf(song)).isNotEmpty() && !hidden(song)
        } catch (e: Exception) {
            TurtleLog.error("listening: block lists unavailable; offering the top songs unfiltered", e)
            true
        }

    companion object {
        /**
         * Plays read per page. Large enough that a normal history is one or two reads, small enough
         * that a page is a few hundred kilobytes rather than the whole log.
         */
        const val PAGE_SIZE = 2_000

        /** A summary is a snapshot; five minutes is long enough to move between windows and back. */
        const val MAX_AGE_MS = 5 * 60 * 1000L
    }
}
