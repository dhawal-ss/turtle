package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.ListeningCalendar
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningStats
import app.turtleplayer.events.ListeningStatsBuilder
import app.turtleplayer.events.ListeningTrack
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalDay
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.onThisDayDates
import app.turtleplayer.events.range
import app.turtleplayer.taste.Find
import app.turtleplayer.taste.FindsReport
import app.turtleplayer.taste.SavedTrack
import app.turtleplayer.taste.YourFindsBuilder
import com.metrolist.shared.model.ArtistItem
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

/** One song Turtle found that the listener kept, with what can play it (as [ListeningSong.song]). */
data class FindSong(
    val find: Find,
    val song: SongItem?,
)

/** The period's finds ([FindsReport.kept]) paired with what can play them, in the same order. */
data class ListeningFinds(
    val report: FindsReport,
    val songs: List<FindSong>,
)

/**
 * A top artist or album with the page that opens it: [pageId] is the artist's channel or the album's
 * browse id, from what the app already knows of one of its songs; null when nothing does.
 */
data class ListeningPageLink(
    val name: String,
    val listens: Int,
    val pageId: String?,
    val thumbnail: String?,
)

/**
 * A finished summary: the figures, the top songs paired with what can play them, and the top artists
 * and albums with their pages. [finds] is null when this install has no measurement start
 * ([PREF_MEASURE_SINCE]): saves before it were never recorded.
 */
data class ListeningSummary(
    val stats: ListeningStats,
    val songs: List<ListeningSong>,
    val artists: List<ListeningPageLink> = emptyList(),
    val albums: List<ListeningPageLink> = emptyList(),
    val finds: ListeningFinds? = null,
)

/**
 * Where the summary of one period stands. [data] survives a later failure, as elsewhere in the
 * bridge, so a page that has numbers keeps showing them.
 */
data class ListeningState(
    val period: ListeningPeriod = ListeningPeriod.Rolling(ListeningWindow.FOUR_WEEKS),
    val data: ListeningSummary? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loadedAtMs: Long? = null,
)

/** One calendar month with listens: how many, and the time played in it, skips included. */
data class MonthTotal(
    val year: Int,
    val month: Int,
    val listens: Int,
    val msPlayed: Long,
)

/** Today's date in an earlier year, [yearsAgo] years back, and the songs heard most on it. */
data class OnThisDayYear(
    val date: LocalDay,
    val yearsAgo: Int,
    val listens: Int,
    val msPlayed: Long,
    val songs: List<ListeningSong>,
)

/**
 * The listening calendar: every month with listens, newest first, and "On this day" from earlier
 * years. [today] is null until it has been computed once.
 */
data class ListeningCalendarState(
    val today: LocalDay? = null,
    val months: List<MonthTotal> = emptyList(),
    val onThisDay: List<OnThisDayYear> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Summarizes the stored listening history for Shell's listening page.
 *
 * The history is read a page at a time through [SqlitePlayEventStore.playsAfter] and folded into a
 * [ListeningStatsBuilder], so a years-long log (an imported one can hold a hundred thousand plays)
 * never sits in memory at once and the playback path is never blocked for longer than one page.
 * Nothing is computed until a period is asked for, and nothing listens to new plays: the page is for
 * reading now, not a figure that ticks while the app sits in the tray.
 *
 * Each period's result is kept for [maxAgeMs] and recomputed on Retry or when the stored history
 * changes ([invalidate]), so moving between periods and back costs nothing. One computation at a time
 * per period; a second ask joins the first. The calendar (months with listens, On this day) is kept
 * the same way, per day.
 *
 * Stored rows are read as they are, not through the taste lens: resetting what the recommendations
 * learn must not rewrite what the listener actually played. For the same reason the end-reason
 * figures count only plays this device labelled itself ([ListeningStats.labelledPlays]).
 */
class TurtleListening(
    private val store: suspend () -> SqlitePlayEventStore?,
    /** The upstream item for a YouTube id, from everything the app has seen ([SongCache]). */
    private val resolve: suspend (String) -> SongItem?,
    /** The library with save times ([LibrarySync.saved]); null while it has not loaded. */
    private val library: () -> List<SavedTrack>? = { null },
    /** Keeps only what the listener's content blocks allow (upstream's `BlockedContent`). */
    private val blocked: (List<SongItem>) -> List<SongItem> = { BlockedContent.filterItems(it).filterIsInstance<SongItem>() },
    /** True for a song or artist the listener hid in Turtle. */
    private val hidden: (SongItem) -> Boolean = { TurtleBridge.hiddenSet.hides(it) },
    private val dayOf: (Long) -> Long,
    private val time: LocalTimeResolver,
    /** Where calendar months, years and days begin; the device's time zone in the app. */
    private val calendar: ListeningCalendar = ListeningCalendar.fixedOffset(),
    /** Upstream's stored song rows for these ids, for artist and album pages the cache does not know. */
    private val songRows: suspend (List<String>) -> List<SongItem> = { emptyList() },
    /** YouTube Music's artist search, only when the listener taps an artist with no known page. */
    private val searchArtist: suspend (String) -> List<ArtistItem> = { emptyList() },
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

    private val calendarMutable = MutableStateFlow(ListeningCalendarState())
    val calendarState: StateFlow<ListeningCalendarState> = calendarMutable.asStateFlow()

    private val lock = Mutex()
    private val kept = HashMap<ListeningPeriod, Pair<Long, ListeningSummary>>()

    // Bumped by [invalidate]: a computation started before it read the old history, so its result
    // is neither kept nor shown, and a later ask never joins it.
    private var generation = 0L
    private val inFlight = HashMap<ListeningPeriod, Pair<Long, Deferred<ListeningSummary?>>>()

    /** The day, generation and time the shown calendar was computed for. */
    private var calendarKept: Triple<LocalDay, Long, Long>? = null
    private var calendarRunning: Triple<LocalDay, Long, Deferred<ListeningCalendarState?>>? = null

    /** Shows [period], from what is kept when it is fresh, and computes it otherwise. */
    fun select(
        period: ListeningPeriod,
        force: Boolean = false,
    ) {
        scope.launch { summarize(period, force) }
    }

    /** As [select], waiting for the result. Joins a computation already running for [period]. */
    suspend fun summarize(
        period: ListeningPeriod,
        force: Boolean = false,
    ): ListeningState = summarize(period, force, onlyIfShown = false)

    /** [summarize] for a rolling [window]. */
    suspend fun summarize(
        window: ListeningWindow,
        force: Boolean = false,
    ): ListeningState = summarize(ListeningPeriod.Rolling(window), force)

    /** With [onlyIfShown], does nothing once another period is shown: a recompute never takes over the page. */
    private suspend fun summarize(
        period: ListeningPeriod,
        force: Boolean,
        onlyIfShown: Boolean,
    ): ListeningState {
        val running =
            lock.withLock {
                if (onlyIfShown && mutable.value.period != period) return@withLock null
                val joinable = inFlight[period]?.takeIf { it.first == generation && it.second.isActive }
                val fresh = kept[period]?.takeIf { !force && clock.nowMs() - it.first < maxAgeMs }
                if (fresh != null && joinable == null) {
                    mutable.value = ListeningState(period, fresh.second, loading = false, failed = false, loadedAtMs = fresh.first)
                    return@withLock null
                }
                // The period being left behind leaves nothing on screen: its figures belong to it, not to this one.
                mutable.value = ListeningState(period, kept[period]?.second, loading = true, loadedAtMs = kept[period]?.first)
                joinable ?: (generation to scope.async { compute(period) }).also { inFlight[period] = it }
            }
        if (running == null) return mutable.value
        val summary = running.second.await()
        lock.withLock { if (inFlight[period]?.second === running.second) inFlight.remove(period) }
        return publish(period, summary, running.first)
    }

    /**
     * The stored history changed (a play removed, history cleared, an import added or removed): kept
     * summaries and the calendar are dropped, and the period last shown and the calendar, if it was
     * loaded, are computed again, even with the page closed, so they never come back with the old
     * figures. A page never opened costs nothing.
     */
    suspend fun invalidate() {
        lock.withLock {
            generation++
            kept.clear()
            inFlight.clear()
            calendarKept = null
            calendarRunning = null
        }
        val shown = mutable.value
        // Checked again under the lock: the listener may have chosen another period since.
        if (shown.data != null || shown.loading) scope.launch { summarize(shown.period, force = true, onlyIfShown = true) }
        val calendarShown = calendarMutable.value
        if (calendarShown.today != null || calendarShown.loading) scope.launch { summarizeCalendar(force = true) }
    }

    private suspend fun publish(
        period: ListeningPeriod,
        summary: ListeningSummary?,
        gen: Long,
    ): ListeningState {
        val at = clock.nowMs()
        lock.withLock {
            // Computed from the history before an invalidate: neither kept nor shown. Checked and
            // shown under the lock, so an invalidate cannot land in between.
            if (gen != generation) return mutable.value
            if (summary != null) kept[period] = at to summary
            mutable.update { current ->
                if (current.period != period) {
                    current
                } else if (summary == null) {
                    current.copy(loading = false, failed = true)
                } else {
                    ListeningState(period, summary, loading = false, failed = false, loadedAtMs = at)
                }
            }
        }
        return mutable.value
    }

    /** Null on any failure: the page then offers Retry and keeps whatever figures it had. */
    private suspend fun compute(period: ListeningPeriod): ListeningSummary? =
        try {
            val db = store() ?: return null
            val now = clock.nowMs()
            val range = period.range(calendar, now)
            val from = range.fromMs
            val builder = ListeningStatsBuilder(period, from, range.untilMs, now, dayOf, time)
            // A song is a find only if nothing before played or saved it, so finds read the whole
            // history up to the period's end; the stats builder skips plays outside the period, so
            // one scan feeds both. Without a measurement start no saves were recorded, so there are
            // no finds to count.
            val measureSince = db.pref(PREF_MEASURE_SINCE)?.toLongOrNull()
            val finds =
                measureSince?.let {
                    YourFindsBuilder(fromMs = maxOf(it, from), saves = db.feedbackSince(0, Int.MAX_VALUE), library = library().orEmpty())
                }
            val scanFrom = if (finds != null) 0L else from
            val pages = fold(db, builder, scanFrom, range.untilMs, finds)
            // Which artists are new needs the history before the period, so it cannot come from the
            // fold; over all time there is no "before", and every artist would count as new.
            val allTime = period == ListeningPeriod.Rolling(ListeningWindow.ALL)
            val newArtists = if (allTime) null else db.artistsFirstHeardSince(from, range.untilMs)
            // Whether anything at all was played before the period, which decides whether a streak
            // reaching its first day is really that short or only looks it.
            val before = from > 0 && (db.firstStoredPlayMs() ?: from) < from
            val stats = builder.build(newArtists, historyBeforeWindow = before)
            val songs = stats.topTracks.map { ListeningSong(it, playable(it.track)) }
            val (artists, albums) = pageLinks(stats)
            val findsData =
                finds?.build()?.let { r ->
                    TurtleLog.info("listening: $period finds ${r.kept.size} of ${r.tried}")
                    ListeningFinds(r, r.kept.map { FindSong(it, playable(it.track)) })
                }
            TurtleLog.info("listening: $period summary over ${stats.plays} plays ($pages pages)")
            ListeningSummary(stats, songs, artists, albums, findsData)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: could not summarize $period", e)
            null
        }

    /**
     * Feeds every play from [fromMs] to before [untilMs] into [builder], and into [finds] when given,
     * a page at a time; returns the pages read.
     */
    private suspend fun fold(
        db: SqlitePlayEventStore,
        builder: ListeningStatsBuilder,
        fromMs: Long,
        untilMs: Long,
        finds: YourFindsBuilder? = null,
    ): Int {
        var pages = 0
        var atMs = Long.MIN_VALUE
        var id = Long.MIN_VALUE
        while (true) {
            val page = db.playsAfter(fromMs, atMs, id, pageSize, untilMs)
            if (page.isEmpty()) break
            builder.add(page)
            finds?.add(page)
            pages++
            val last = page.last()
            atMs = last.startedAtMs
            id = last.id
            if (page.size < pageSize) break
            // Let anything else on this dispatcher run between pages.
            yield()
        }
        return pages
    }

    /**
     * The top artists' and albums' pages, from the song each was heard most through: the app's own
     * item first ([resolve]), then upstream's stored rows ([songRows]) in one read. Nothing goes to
     * the network here; a row whose song nothing on the device knows has no page.
     */
    private suspend fun pageLinks(stats: ListeningStats): Pair<List<ListeningPageLink>, List<ListeningPageLink>> {
        val artists = stats.topArtists.take(LINK_ROWS)
        val albums = stats.topAlbums.take(LINK_ROWS)
        val ids = (artists.mapNotNull { it.sampleYoutubeId } + albums.mapNotNull { it.sampleYoutubeId }).distinct()
        val known = HashMap<String, SongItem>()
        for (id in ids) resolve(id)?.let { known[id] = it }
        val missing = ids.filter { it !in known }
        if (missing.isNotEmpty()) {
            val rows =
                try {
                    songRows(missing)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("listening: stored songs unavailable; top artists and albums without pages", e)
                    emptyList()
                }
            for (row in rows) if (row.id !in known) known[row.id] = row
        }
        val artistLinks =
            artists.map { artist ->
                val song = artist.sampleYoutubeId?.let { known[it] }
                val pageId = song?.artists?.firstOrNull { !it.id.isNullOrBlank() && ArtistKey.of(it.name) == artist.key }?.id
                ListeningPageLink(artist.name, artist.listens, pageId, thumbnail = null)
            }
        val albumLinks =
            albums.map { album ->
                val song = album.sampleYoutubeId?.let { known[it] }
                ListeningPageLink(album.album, album.listens, song?.album?.id?.takeIf { it.isNotBlank() }, song?.thumbnail)
            }
        return artistLinks to albumLinks
    }

    /** Shows the calendar, from what is kept for today when it is fresh, and computes it otherwise. */
    fun loadCalendar(force: Boolean = false) {
        scope.launch { summarizeCalendar(force) }
    }

    /** As [loadCalendar], waiting for the result. Joins a computation already running for today. */
    suspend fun summarizeCalendar(force: Boolean = false): ListeningCalendarState {
        val today = calendar.dateOf(clock.nowMs())
        val running =
            lock.withLock {
                val joinable = calendarRunning?.takeIf { it.first == today && it.second == generation && it.third.isActive }
                val fresh =
                    calendarKept?.takeIf {
                        !force && it.first == today && it.second == generation && clock.nowMs() - it.third < maxAgeMs
                    }
                if (fresh != null && joinable == null) return@withLock null
                // What it showed stays on screen while it is computed again.
                calendarMutable.update { it.copy(loading = true) }
                joinable ?: Triple(today, generation, scope.async { computeCalendar(today) }).also { calendarRunning = it }
            }
        if (running == null) return calendarMutable.value
        val result = running.third.await()
        val at = clock.nowMs()
        lock.withLock {
            if (calendarRunning?.third === running.third) calendarRunning = null
            // Read before an invalidate: neither kept nor shown.
            if (running.second != generation) return calendarMutable.value
            if (result == null) {
                calendarMutable.update { it.copy(loading = false, failed = true) }
            } else {
                calendarMutable.value = result
                calendarKept = Triple(running.first, running.second, at)
            }
        }
        return calendarMutable.value
    }

    /** Null on any failure, as for summaries. */
    private suspend fun computeCalendar(today: LocalDay): ListeningCalendarState? =
        try {
            val db = store() ?: return null
            val now = clock.nowMs()
            val firstMs = db.firstStoredPlayMs()
            if (firstMs == null) {
                ListeningCalendarState(today = today)
            } else {
                val first = calendar.dateOf(firstMs)
                // One indexed range read per month since the first play, newest first.
                val months = ArrayList<MonthTotal>()
                val todayIndex = today.year * 12 + today.month - 1
                val firstIndex = minOf(first.year * 12 + first.month - 1, todayIndex)
                for (index in todayIndex downTo firstIndex) {
                    val month = ListeningPeriod.Month(index.floorDiv(12), index.mod(12) + 1)
                    val range = month.range(calendar, now)
                    val (listens, msPlayed) = db.listenTotals(range.fromMs, range.untilMs)
                    if (listens > 0) months += MonthTotal(month.year, month.month, listens, msPlayed)
                    yield()
                }
                val years = ArrayList<OnThisDayYear>()
                for (date in onThisDayDates(today, first.year, ON_THIS_DAY_YEARS)) {
                    if (years.size >= ON_THIS_DAY_YEARS) break
                    val day = ListeningPeriod.Day(date)
                    val range = day.range(calendar, now)
                    val builder = ListeningStatsBuilder(day, range.fromMs, range.untilMs, now, dayOf, time, topLimit = ON_THIS_DAY_SONGS)
                    fold(db, builder, range.fromMs, range.untilMs)
                    val stats = builder.build()
                    if (stats.listens == 0) continue
                    years +=
                        OnThisDayYear(
                            date = date,
                            yearsAgo = today.year - date.year,
                            listens = stats.listens,
                            msPlayed = stats.msPlayed,
                            songs = stats.topTracks.map { ListeningSong(it, playable(it.track)) },
                        )
                }
                TurtleLog.info("listening: calendar of ${months.size} months, ${years.size} earlier years on this day")
                ListeningCalendarState(today = today, months = months, onThisDay = years)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: could not build the calendar", e)
            null
        }

    /**
     * The YouTube Music channel of an artist the listener tapped and nothing on the device has a page
     * for: the first artist result with exactly that name and a channel id. Only the name is sent,
     * as typing it into Search would. Null when none matches or the search fails.
     */
    suspend fun findArtistPage(name: String): String? {
        if (name.isBlank()) return null
        return try {
            val key = ArtistKey.of(name)
            searchArtist(name).firstOrNull { ArtistKey.of(it.title) == key && it.id.startsWith(CHANNEL_PREFIX) }?.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: artist search failed", e)
            null
        }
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
    private suspend fun playable(track: TrackMeta): SongItem? {
        val id = track.youtubeId ?: return null
        val item =
            resolve(id) ?: SongItem(
                id = id,
                title = track.title,
                thumbnail = null,
                artists =
                    track.artists
                        .filter { it.isNotBlank() }
                        .map { ArtistTiny(null, it) },
                album = null,
                duration =
                    track.durationMs
                        ?.takeIf { it > 0 }
                        ?.div(1000),
                isExplicit = track.explicit,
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

        /** A summary is a snapshot; five minutes is long enough to move between periods and back. */
        const val MAX_AGE_MS = 5 * 60 * 1000L

        /** Top artists and albums given pages: as many as the page lists. */
        const val LINK_ROWS = 10

        /** Earlier years shown under "On this day", and songs in each. */
        const val ON_THIS_DAY_YEARS = 5
        const val ON_THIS_DAY_SONGS = 3

        /** YouTube Music artist channels; the same rule as [YouTubeReleaseCatalog]. */
        private const val CHANNEL_PREFIX = "UC"
    }
}
