package app.turtleplayer.bridge

import androidx.sqlite.SQLiteDriver
import app.turtleplayer.core.Clock
import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.LensedPlayEventStore
import app.turtleplayer.events.ListeningCalendar
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningSessionTracker
import app.turtleplayer.events.LocalDay
import app.turtleplayer.events.PlayContext
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.PlayEventStore
import app.turtleplayer.events.imports.ListenBrainzHistoryImporter
import app.turtleplayer.events.imports.PlayerHistoryImporter
import app.turtleplayer.events.imports.SpotifyHistoryImporter
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.taste.CatalogWithObserved
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.CoListeningGraph
import app.turtleplayer.taste.CoListeningStore
import app.turtleplayer.taste.EmbeddingStore
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.Served
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.api.playlistSongs
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.OfflineSongAvailability
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.RadioQueuePage
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.settings.LibraryFilterType
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.screens.HomeShelf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.koin.core.error.NoDefinitionFoundException
import org.koin.core.module.Module
import org.koin.core.scope.Scope
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Where our database lives on this platform, and which SQLite driver opens it. */
internal class TurtleDatabaseSpec(val driver: SQLiteDriver, val path: String)

internal expect fun Scope.turtleDatabaseSpec(): TurtleDatabaseSpec

/** Device time zone, so "hour of day" features match the listener's day. */
@OptIn(ExperimentalTime::class)
internal val deviceTime = LocalTimeResolver { epochMs ->
    val local = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
    local.hour to local.dayOfWeek.isoDayNumber
}

/** The listener's calendar day, so Daily Mixes turn over at their midnight. */
@OptIn(ExperimentalTime::class)
internal val deviceDay: (Long) -> Long = { epochMs ->
    Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault()).date.toEpochDays().toLong()
}

/**
 * Milliseconds from [epochMs] to the next day part in [zone]: the next local 00:00, 06:00, 12:00 or
 * 18:00 strictly after it (PlayContext's hour buckets). At least 1.
 */
@OptIn(ExperimentalTime::class)
internal fun msUntilNextDayPart(epochMs: Long, zone: TimeZone): Long {
    val local = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone)
    val nextHour = (local.hour / 6 + 1) * 6
    val date = if (nextHour >= 24) local.date.plus(DatePeriod(days = 1)) else local.date
    val next = LocalDateTime(date, LocalTime(nextHour % 24, 0)).toInstant(zone).toEpochMilliseconds()
    return (next - epochMs).coerceAtLeast(1)
}

/** Time to the next day part on this device, so Home's Right now card turns over on time. */
internal val deviceUntilDayPart: (Long) -> Long = { msUntilNextDayPart(it, TimeZone.currentSystemDefault()) }

/** The listener's calendar, for the listening page's months, years and "On this day". */
@OptIn(ExperimentalTime::class)
internal val deviceCalendar: ListeningCalendar =
    object : ListeningCalendar {
        override fun dateOf(epochMs: Long): LocalDay = LocalDay.ofEpochDay(deviceDay(epochMs))

        @OptIn(ExperimentalTime::class)
        override fun startOf(date: LocalDay): Long =
            LocalDate.fromEpochDays(date.epochDay()).atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
    }

/** App-lifetime work (index sync, taste updates), independent of any screen or service. */
class TurtleScope(
    val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t -> TurtleLog.error("background task failed", t) },
    ),
)

/** Upstream's "Pause listening history" (Privacy settings); read on each use so toggling it applies at once. */
internal fun listenHistoryPaused(): Boolean = Settings.shared.pauseListenHistory

/**
 * Koin bindings for Turtle Player. The app loads this after upstream's modules, so any binding here
 * overrides upstream's (see turtle/HOOKS.md). Upstream's `MusicDatabase` is registered by the app
 * modules on both platforms.
 */
val turtleModule: Module = module {
    single { TurtleScope() }
    // Start our runtime when the app starts (in the background), not on first playback: Home needs
    // our shelves and search needs the library index before anything plays.
    single(createdAtStart = true) { TurtleAutoStart(get()) }
    single {
        val spec = turtleDatabaseSpec()
        SqlitePlayEventStore(spec.driver, spec.path)
    }
    // History as taste reads it: through the listener's repair, reset and "don't learn from" choices
    // (TasteHistoryLens), read on every history read and every new play. Writes go straight to the database.
    single<PlayEventStore> {
        val db = get<SqlitePlayEventStore>()
        LensedPlayEventStore(db) { readHistoryLens(db) }
    }
    single {
        ListeningSessionTracker(
            get(), Clock.System, deviceTime,
            checkpoint = get<SqlitePlayEventStore>(), recording = { !listenHistoryPaused() },
        )
    }
    single { PlayerObserver(get()) }
    single { SongWhys(get()) }
    single { SpotifyHistoryImporter(get(), deviceTime) }
    single { ListenBrainzHistoryImporter(get(), deviceTime) }
    single { MetrolistHistoryImport({ get<MusicDatabase>() }, get(), PlayerHistoryImporter(get(), deviceTime)) }

    single { SongCache() }
    single { LocalLibrary() }
    // Likes reach taste from upstream's like state (any screen, account likes too), dated on device.
    single {
        val store = get<SqlitePlayEventStore>()
        LibrarySync(
            { get<MusicDatabase>() }, get(), get(),
            likes = { SongLikeState.likedSongsFlow },
            likeTimes = LikeTimes(read = { store.pref(PREF_LIKE_TIMES) }, write = { store.setPref(PREF_LIKE_TIMES, it) }),
        )
    }


    // Co-listening learned on device from radio pages and back-to-back plays (no downloaded packs yet).
    single { CoListeningGraph() }
    single { CoListeningStore(get()) }
    single<EmbeddingStore> { get<CoListeningStore>() }
    single { UpstreamBlocks({ get<MusicDatabase>() }) }
    single { CoListeningSync(get(), get(), get(), get(), get(), learning = { !listenHistoryPaused() }) }
    single {
        TasteEngine(
            events = get(), store = get(), catalog = CatalogWithObserved(get<LibrarySync>(), get()),
            freshReleases = YouTubeFreshReleases(get(), get(), get()) { get<MusicDatabase>() },
            upstream = YouTubeRadioSource(get(), get()), localDay = deviceDay,
            contextAt = { ms -> deviceTime.hourAndWeekday(ms).let { (hour, weekday) -> PlayContext(hour, weekday) } },
            blocks = get<UpstreamBlocks>(),
            onObserveError = { TurtleLog.error("taste: a play could not be learned from; the profile is rebuilt on next use", it) },
        )
    }
    // Shell's listening page. Reads the stored history on demand; nothing runs until it is opened.
    single {
        TurtleListening(
            store = { get<SqlitePlayEventStore>() },
            resolve = { id -> get<SongCache>().get(id) },
            library = { get<LibrarySync>().saved.value?.tracks },
            dayOf = deviceDay,
            time = deviceTime,
            calendar = deviceCalendar,
            // Upstream's song table, for top artists and albums the cache has not seen; empty if it cannot be read.
            songRows = { ids ->
                try {
                    get<MusicDatabase>().dao().getSongsByIds(ids).map { it.toSongItem() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("listening: song table unavailable", e)
                    emptyList()
                }
            },
            searchArtist = { name -> YouTubeArtistPicksSource().searchArtists(name) },
        )
    }
    single { TurtleSearch(get(), get(), get()) }
    single { TurtleHomeShelves(get(), get(), get(), get(), untilDayPartChangeMs = deviceUntilDayPart) }
    single { TurtleHomeRows(get(), get(), get(), database = { get<MusicDatabase>() }, blockChanges = get<UpstreamBlocks>().changes) }
    single { InfinityMix(get(), get(), get(), get()) }
    single { PlaylistAddWatcher({ get<MusicDatabase>() }, get(), get(), get()) }
    // Saves with their time, for the discovery measurement; recorded only while history is recording, like plays.
    single { SaveWatcher(get(), get<LibrarySync>().librarySongs, likes = { SongLikeState.newLikes }, recording = { !listenHistoryPaused() }) }
    single {
        TurtleRuntime(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            saves = get(),
            listening = get(),
            // Desktop and Android bind it (AppModule, HOOKS.md #101); iOS has none, so the song table's flags decide, as upstream.
            offlineSongIds = { getOrNull<OfflineSongAvailability>()?.songIds() },
            songWhys = get(),
        )
    }
}

/**
 * Entry points for upstream hook lines. Upstream builds its players and queues outside Koin, so
 * each hook is a single call here rather than an injected dependency. Every entry point fails
 * open: if our code throws or Koin is not ready, upstream's own behavior is kept.
 */
object TurtleBridge {
    private class NotReady : Exception()

    /**
     * Our runtime, or null when Koin or our module is not loaded yet. `startKoin` publishes the
     * global context before it finishes loading modules, so "Koin exists" is not "we exist".
     */
    private fun runtimeOrThrow(): TurtleRuntime {
        val koin = KoinPlatform.getKoinOrNull() ?: throw NotReady()
        return try {
            koin.get<TurtleRuntime>().also { it.start() }
        } catch (_: NoDefinitionFoundException) {
            throw NotReady()
        }
    }

    private val runtime: TurtleRuntime?
        get() = try {
            runtimeOrThrow()
        } catch (_: NotReady) {
            null
        } catch (e: Exception) {
            TurtleLog.error("runtime unavailable; upstream behavior kept", e)
            null
        }

    /**
     * Hook: attach the listening-event log to a player. Both platforms' players expose these flows.
     * Desktop builds its player before Koin is up, so this retries until our module is loaded; the
     * current song is a StateFlow, so nothing playing at attach time is missed.
     */
    fun observePlayer(scope: CoroutineScope, currentSong: StateFlow<SongItem?>, isPlaying: StateFlow<Boolean>, onEndOfTrack: Flow<*>) {
        val ours = isolatedChild(scope, "player observer")
        // Needs nothing from the runtime, so it starts now: a TV's screensaver pauses the music otherwise.
        ours.launch { TvAwake.whilePlaying(isPlaying) }
        ours.launch {
            val r = withTimeoutOrNull(STARTUP_WAIT_MS) {
                var found: TurtleRuntime? = null
                while (found == null) {
                    found = try {
                        // The caller's scope is the UI thread on both platforms; building the graph is not.
                        withContext(Dispatchers.Default) { runtimeOrThrow() }
                    } catch (_: NotReady) {
                        delay(KOIN_POLL_MS)
                        null
                    }
                }
                found
            }
            if (r == null) {
                TurtleLog.error("turtleModule not loaded after ${STARTUP_WAIT_MS / 1000}s; listening events are not recorded")
                return@launch
            }
            r.observer.attach(ours, currentSong, isPlaying, onEndOfTrack)
            TurtleLog.info("player observer attached")
            if (!supportsPlaybackDiagnostics) return@launch
            ours.launch { r.crashResume(currentSong, isPlaying) }
            // Drive log heartbeat: a gap between two beats means the system froze or killed the player.
            // Only while something is playing, which is when a gap means anything; a bare timer wrote to
            // disk every 30 s for the life of the process, playing or not. A single line on pause keeps a
            // reader able to tell a pause from a freeze.
            var beating = false
            while (isActive) {
                if (!isPlaying.value) {
                    if (beating) {
                        beating = false
                        DriveLog.line("heartbeat", "paused song=${currentSong.value?.let { "${it.id} ${it.title}" }}")
                    }
                    isPlaying.first { it }
                    continue
                }
                beating = true
                DriveLog.line("heartbeat", "playing=true song=${currentSong.value?.let { "${it.id} ${it.title}" }}")
                delay(HEARTBEAT_MS)
            }
        }
    }

    /**
     * Starts the runtime as soon as Koin can resolve it. Retries only while our definitions are missing
     * (Koin still loading modules); a real build failure is logged once and upstream behavior kept.
     */
    internal suspend fun startWhenReady() {
        withTimeoutOrNull(STARTUP_WAIT_MS) {
            while (true) {
                try {
                    runtimeOrThrow()
                    return@withTimeoutOrNull
                } catch (_: NotReady) {
                    delay(KOIN_POLL_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("runtime unavailable; upstream behavior kept", e)
                    return@withTimeoutOrNull
                }
            }
        }
    }

    /**
     * The Infinity Mix's opening songs: up to two, local favourites first, to play at once (empty when
     * our runtime is not available). Ask [infinityDraft] for [infinityRestAfter] more once they play.
     * Off the calling thread. With a [seed], the mix starts from it ("From [InfinitySeed.title]").
     */
    suspend fun infinityMix(seed: InfinitySeed? = null): List<SongItem> = withContext(Dispatchers.Default) { runtime?.infinityMix(seed) }.orEmpty()

    /** The playing mix stops following its seed, back to the whole taste; Shell re-steers after it. */
    suspend fun infinityDropSeed() {
        try {
            runtime?.infinity?.dropSeed()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not drop the seed", e)
        }
    }

    /** A YouTube Moods & genres category as an Infinity pick. */
    fun infinityCategory(item: com.metrolist.shared.model.BrowseItem): InfinityCategory = InfinityCategories.of(item)

    /**
     * [query] when Turtle's search engine reads it as a mood phrase ("rainy sunday jazz"), so search can
     * offer an Infinity Mix from it; null otherwise or without our runtime. On device: no network call.
     */
    suspend fun infinityMoodPhrase(query: String): String? =
        try {
            withContext(Dispatchers.Default) { runtime?.moodPhrase(query) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("search: could not read a mood phrase", e)
            null
        }

    /** How many songs complete a new mix's first batch after its [opening] songs. */
    fun infinityRestAfter(opening: Int): Int = (INFINITY_FIRST_BATCH - opening).coerceAtLeast(0)

    /**
     * The Infinity Mix's next songs after the ones already [queued], not yet the mix's own: hand the
     * draft to [infinityCommit] right before queueing it. Null when unavailable or it failed. Off the
     * calling thread: Shell asks for this from a MainScope, which is the UI thread on both platforms.
     */
    suspend fun infinityDraft(count: Int, queued: Set<String>, skipArtists: Set<String> = emptySet()): InfinityDraft? =
        infinityStep("extend the mix", null) { it.draft(count, queued, skipArtists) }

    /** The mix opens with [songs] from Home, since [infinityMix] had nothing to go on. Call right before playing them. */
    suspend fun infinityOpenWith(songs: List<SongItem>) = infinityStep("open with songs from Home", Unit) { it.openWith(songs) }

    /** The songs of [draft] to queue now, counted and tagged as the mix's; empty when that mix is over. */
    suspend fun infinityCommit(draft: InfinityDraft): List<SongItem> =
        infinityStep("commit a batch", emptyList()) { it.commit(draft) }

    /** The player did not take the songs [ids] of a committed [draft]: they are the mix's no longer. */
    suspend fun infinityRetract(draft: InfinityDraft, ids: Set<String>) =
        infinityStep("take a batch back", Unit) { it.retract(draft, ids) }

    private suspend fun <T> infinityStep(what: String, failed: T, step: suspend (InfinityMix) -> T): T =
        try {
            withContext(Dispatchers.Default) { runtime?.infinity?.let { step(it) } } ?: failed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not $what", e)
            failed
        }

    /**
     * Queue indices to drop when the listener re-steers the Infinity Mix ([queueIds] is the whole
     * queue, [currentIndex] the playing song): the mix's own songs after its next two. Songs the
     * listener added stay. Empty when unavailable or the mix is no longer the listener's queue.
     */
    suspend fun infinityResteerRemovals(
        queueIds: List<String>,
        currentIndex: Int,
    ): Set<Int> =
        try {
            runtime?.infinity?.resteerRemovals(queueIds, currentIndex).orEmpty()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not work out what to re-steer", e)
            emptySet()
        }

    /**
     * Picks up the Infinity Mix the player restored after a relaunch ([queueIds] is the whole queue,
     * [currentIndex] the playing song). False when the queue is not that mix, a mix already started in
     * this run, or our runtime is unavailable. Off the calling thread.
     */
    suspend fun infinityResume(
        queueIds: List<String>,
        currentIndex: Int,
    ): Boolean =
        try {
            withContext(Dispatchers.Default) { runtime?.infinity?.resume(queueIds, currentIndex) } ?: false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not resume the mix", e)
            false
        }

    /** Takes back an [infinityResume] whose queue the listener replaced before Shell could claim it. */
    suspend fun infinityAbandonResume() {
        try {
            runtime?.infinity?.abandonResume()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not abandon the resume", e)
        }
    }

    /**
     * A new queue occurrence begins (Shell's Start radio): what Turtle learned and tagged for the last
     * queue stops applying. Call it before starting the new queue. No-op without our runtime.
     */
    suspend fun beginOccurrence() {
        try {
            runtime?.observer?.beginOccurrence()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("player observer: could not begin a queue occurrence", e)
        }
    }

    /** Forgets the Infinity Mix's tuning and picks (listening history is kept). */
    suspend fun infinityStartFresh() {
        runtime?.infinity?.startFresh()
    }

    /** Saves the genres and moods the Infinity Mix is built from; [categories] describes newly picked YouTube ones. */
    suspend fun setInfinityGenres(
        ids: List<String>,
        categories: List<InfinityCategory> = emptyList(),
    ) {
        runtime?.infinity?.setGenres(ids, categories)
    }

    /**
     * About how many favourites the Infinity Mix could pick from now, for the dial's explanation; null
     * when our runtime is unavailable or the count fails. Off the calling thread; never waits on a batch.
     */
    suspend fun infinityFavourites(): Int? =
        try {
            withContext(Dispatchers.Default) { runtime?.infinity?.favouriteCount() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not count favourites", e)
            null
        }

    /**
     * Search's local stage: songs from the listener's library for [query], shown while YouTube Music
     * answers and preferred offline. Null until the library index is ready, when nothing matches, or
     * when our runtime is unavailable (fail open). Off the calling thread. [offline]: YouTube could not
     * be reached, so only songs that can play offline count; [fresh] false (typing) may reuse a recent
     * read of which songs those are.
     */
    suspend fun searchLocal(query: String, offline: Boolean = false, fresh: Boolean = true): SearchSummaryPage? =
        try {
            withContext(Dispatchers.Default) { runtime?.searchLocal(query, offline, fresh) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("search: local stage unavailable", e)
            null
        }

    /**
     * Which of [songs] can really play with no connection (TurtleRuntime.playsOffline). Null when that
     * can't be known here, and then nothing may say a song is ready offline. Off the calling thread.
     */
    suspend fun playsOffline(songs: List<SongItem>): Set<String>? =
        try {
            withContext(Dispatchers.Default) { runtime?.playsOffline(songs) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("offline: could not check what is stored", e)
            null
        }

    /**
     * Artist picks for a young profile (ArtistPicks.kt); null until first read or when our runtime is
     * absent. Compose state: Home's card and the picks sheet follow changes. Read during composition,
     * so a runtime that cannot be built (Koin only maps a missing definition to null) fails open here.
     */
    val artistPicks: ArtistPicksState?
        get() =
            try {
                KoinPlatform.getKoinOrNull()?.getOrNull<TurtleRuntime>()?.artistPicks?.state
            } catch (e: Exception) {
                TurtleLog.error("artist picks unavailable", e)
                null
            }

    /** Reads the picks state again (the sheet opening). Off the calling thread; fails open. */
    suspend fun loadArtistPicks() = artistPicksCall("read artist picks") { it.refresh() }

    /** Artists matching [query] for the picks sheet; empty offline, on failure or without our runtime. */
    suspend fun searchArtists(query: String): List<ArtistItem> =
        try {
            withContext(Dispatchers.Default) { runtime?.artistPicks?.search(query).orEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("artist picks: search failed", e)
            emptyList()
        }

    /** Saves the listener's starting artists (replacing earlier ones); Made for you is rebuilt from them. */
    suspend fun saveArtistPicks(picks: List<ArtistItem>) = artistPicksCall("save artist picks") { it.save(picks) }

    /** "Skip" on Home's artist picks card. */
    suspend fun skipArtistPicks() = artistPicksCall("skip artist picks") { it.skip() }

    /** Forgets the starting artists (history is untouched). */
    suspend fun clearArtistPicks() = artistPicksCall("clear artist picks") { it.clear() }

    private suspend fun artistPicksCall(
        what: String,
        block: suspend (TurtleArtistPicks) -> Unit,
    ) {
        try {
            withContext(Dispatchers.Default) { runtime?.artistPicks?.let { block(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not $what", e)
        }
    }

    /** Picks, tuning and the reason behind each mix song, for the Infinity sheet and Now Playing. */
    val infinity: StateFlow<InfinityState>
        get() = infinityStateFlow

    /** A saved Shell preference (theme and the like), kept in our database; null when unset. */
    suspend fun uiPref(key: String): String? {
        val store = waitForStore() ?: return null
        return store.pref("ui_$key")
    }

    suspend fun setUiPref(key: String, value: String) {
        waitForStore()?.setPref("ui_$key", value)
    }

    /** Our database, waiting briefly for Koin at startup (the theme is restored before Koin settles). */
    private suspend fun waitForStore(): SqlitePlayEventStore? = withTimeoutOrNull(STARTUP_WAIT_MS) {
        var store: SqlitePlayEventStore? = null
        while (store == null) {
            // Shell restores its preferences from MainScope: resolving our singles is kept off the UI thread.
            store = withContext(Dispatchers.Default) { KoinPlatform.getKoinOrNull()?.getOrNull<SqlitePlayEventStore>() }
            if (store == null) delay(KOIN_POLL_MS)
        }
        store
    }

    /**
     * Shell hands over upstream's playback controller while it is on screen, so the listening log can
     * tell the next button from choosing another song, and see seeks. Needs no upstream hook line.
     */
    fun attachController(controller: PlaybackController) {
        PlaybackHints.controller = controller
    }

    /** Shell's player left the screen: drop the controller so it is not kept past its Activity. */
    fun detachController(controller: PlaybackController) {
        if (PlaybackHints.controller === controller) PlaybackHints.controller = null
    }

    /**
     * Shell: [songs] are about to play from [place] (row [row], a Home row key, or null). Call right
     * before starting playback. HOME_TURTLE rows carry each song's generator and slot. A YouTube
     * row's tags record each song's 1-based position in [songs], the row's songs in display order (a
     * repeated id keeps its first) and [youtubeOrder]: who ordered that row, or null for a row Turtle
     * never orders. Fails open.
     */
    fun attributePlay(
        place: PlayPlace,
        row: String?,
        songs: List<SongItem>,
        youtubeOrder: Served? = null,
    ) {
        try {
            val koin = KoinPlatform.getKoinOrNull() ?: return
            val observer = koin.getOrNull<PlayerObserver>() ?: return
            val home = koin.getOrNull<TurtleHomeShelves>()
            // Where a song sits in a YouTube row, in YouTube's order or Turtle's, is what reordering is
            // measured by. Other Home callers pass one tile or a whole mix queue.
            val youtubeRow = place == PlayPlace.HOME_YOUTUBE
            val served = if (youtubeRow) youtubeOrder else null
            val tags = LinkedHashMap<String, String>()
            songs.forEachIndexed { i, song ->
                if (song.id in tags) return@forEachIndexed
                val origin =
                    if (place == PlayPlace.HOME_TURTLE && row != null && home != null) {
                        home.originOf(row, song.id)
                    } else {
                        PlayOrigin(place, row = row, served = served)
                    }
                tags[song.id] = SurfaceTag.format(if (youtubeRow) origin.copy(position = i + 1) else origin)
            }
            val gen = observer.attribute(tags)
            // A Turtle mix's songs say why they are in it, in the queue and on Now Playing.
            if (place == PlayPlace.HOME_TURTLE && row != null) koin.getOrNull<TurtleRuntime>()?.explainHome(gen, row, songs.map { it.id })
        } catch (e: Exception) {
            TurtleLog.error("could not attribute a play to $place", e)
        }
    }

    /** Repairing older skips and resetting taste, for Turtle's settings; current after [loadTasteRepair]. */
    val tasteRepair: StateFlow<TasteRepairState> get() = tasteRepairState

    /** Reads the saved options and counts the older skips (no-op when our runtime is unavailable). Off the calling thread. */
    suspend fun loadTasteRepair() = tasteRepairCall("read taste repair") { it.loadTasteRepair() }

    /** Turns the repair of older skips on or off; taste, Home and search follow. Off the calling thread. */
    suspend fun setRepairOlderSkips(on: Boolean) = tasteRepairCall("change the skip repair") { it.setRepairOlderSkips(on) }

    /** Resets taste (stored history is kept; explicit likes and hides stay). Off the calling thread. */
    suspend fun resetTaste() = tasteRepairCall("reset taste") { it.resetTaste() }

    /** Takes the last taste reset back. Off the calling thread. */
    suspend fun undoTasteReset() = tasteRepairCall("undo the taste reset") { it.undoTasteReset() }

    /** The Your taste page's clusters; current after [loadTasteClusters]. */
    val tasteClusters: StateFlow<TasteClustersState> get() = tasteClustersState

    /** Reads the learned taste clusters; UNAVAILABLE without our runtime. Off the calling thread. */
    suspend fun loadTasteClusters() {
        try {
            withContext(Dispatchers.Default) {
                val r = runtime
                if (r != null) {
                    r.loadTasteClusters()
                } else {
                    tasteClustersState.value = TasteClustersState(TasteClustersStatus.UNAVAILABLE)
                }
                Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not read the taste clusters", e)
        }
    }

    /**
     * More of this, Less of this, or neither on a cluster [tasteClusters] shows; returns once Made for
     * you is re-mixed. False on failure or without our runtime. Off the calling thread.
     */
    suspend fun steerCluster(
        key: String,
        to: ClusterSteer,
    ): Boolean =
        try {
            withContext(Dispatchers.Default) { runtime?.steerCluster(key, to) } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not steer a taste cluster", e)
            false
        }

    private suspend fun tasteRepairCall(
        what: String,
        block: suspend (TurtleRuntime) -> Unit,
    ) {
        try {
            withContext(Dispatchers.Default) { runtime?.let { block(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not $what", e)
        }
    }

    /** Playlists and songs Turtle's taste leaves out ("Don't learn from this"), newest first; counted after [loadTasteRepair]. */
    val notLearned: StateFlow<List<NotLearnedEntry>> get() = notLearnedState

    /** The key [song]'s "Don't learn from this song" is stored under, to match against [notLearned]. */
    fun learnSongKey(song: SongItem): String = notLearnedSongKey(song)

    /** The key playlist [id]'s "Don't learn from this playlist" is stored under, to match against [notLearned]. */
    fun learnPlaylistKey(id: String): String = notLearnedPlaylistKey(id)

    /**
     * "Don't learn from this song": taste, Home and search stop counting its plays, other uploads and
     * imports included. Returns how many stored plays that leaves out; null when it already was, without
     * our runtime or on failure. Off the calling thread.
     */
    suspend fun dontLearnFromSong(song: SongItem): Int? =
        notLearnedCall("leave a song out of taste") {
            it.stopLearning(
                NotLearnedEntry(NotLearnedKind.SONG, notLearnedSongKey(song), song.title, song.artists.firstOrNull()?.name, song.thumbnail),
            )
        }

    /**
     * "Don't learn from this playlist": plays started from its page stop counting toward taste. Returns
     * how many stored plays that leaves out; null when it already was, without our runtime or on failure.
     */
    suspend fun dontLearnFromPlaylist(
        id: String,
        title: String,
        thumbnail: String?,
    ): Int? =
        notLearnedCall("leave a playlist out of taste") {
            it.stopLearning(NotLearnedEntry(NotLearnedKind.PLAYLIST, notLearnedPlaylistKey(id), title, thumbnail = thumbnail))
        }

    /** "Learn again": takes a "Don't learn from this" back. False when it was not left out, without our runtime or on failure. */
    suspend fun learnAgain(entry: NotLearnedEntry): Boolean = notLearnedCall("learn from ${entry.kind} again") { it.learnAgain(entry.kind, entry.key) } ?: false

    private suspend fun <T> notLearnedCall(
        what: String,
        block: suspend (TurtleRuntime) -> T?,
    ): T? =
        try {
            withContext(Dispatchers.Default) { runtime?.let { block(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not $what", e)
            null
        }

    /**
     * Shell: [songs] of playlist [playlistId] are about to play from its page. Call right before
     * starting playback. The rest of the playlist, which the page may not have loaded, is tagged the
     * same way, so "Don't learn from this playlist" covers the whole queue. Fails open.
     */
    fun attributePlaylist(
        playlistId: String,
        songs: List<SongItem>,
    ) {
        try {
            val observer = KoinPlatform.getKoinOrNull()?.getOrNull<PlayerObserver>() ?: return
            val tag = SurfaceTag.format(PlayOrigin(PlayPlace.PLAYLIST, row = HistoryLens.playlistRow(notLearnedPlaylistKey(playlistId))))
            observer.attribute(songs.associate { it.id to tag }, rest = tag)
        } catch (e: Exception) {
            TurtleLog.error("could not attribute a playlist play", e)
        }
    }

    /**
     * "Less like this" on a song, and what became of it. Off the calling thread, as [notInterested]:
     * Shell calls it from a MainScope. Never throws for a failure: the receipt says so.
     */
    suspend fun lessLikeThis(song: SongItem): FeedbackReceipt =
        try {
            withContext(Dispatchers.Default) { runtime?.lessLikeThis(song) } ?: FeedbackReceipt(song, FeedbackResult.UNAVAILABLE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not apply less like this", e)
            FeedbackReceipt(song, FeedbackResult.FAILED)
        }

    /**
     * Undo for the [lessLikeThis] that gave [receipt]: only what that tap changed, never an earlier or
     * a later mark on the song. ALREADY_APPLIED when there was nothing left to take back. Off the
     * calling thread, as [undoHidden].
     */
    suspend fun undoLessLikeThis(receipt: FeedbackReceipt): FeedbackResult =
        try {
            withContext(Dispatchers.Default) { runtime?.undoLessLikeThis(receipt) } ?: FeedbackResult.UNAVAILABLE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not undo less like this", e)
            FeedbackResult.FAILED
        }

    /**
     * "Not interested" on a Home song, artist or Turtle mix (no-op when our runtime is unavailable). Off the
     * calling thread: Shell calls it from the UI, and the engine re-ranks and rebuilds the profile.
     */
    suspend fun notInterested(target: NotInterested) {
        try {
            withContext(Dispatchers.Default) { runtime?.notInterested(target) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not hide ${target::class.simpleName}", e)
        }
    }

    /** "Show again" on the Hidden page (no-op when our runtime is unavailable). Off the calling thread, as [notInterested]. */
    suspend fun undoHidden(entry: HiddenEntry) {
        try {
            withContext(Dispatchers.Default) { runtime?.undoHidden(entry) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not show ${entry.kind} again", e)
        }
    }

    /**
     * Why Turtle added each song of the current queue (Smart Shuffle, radio, a Turtle mix), by song id.
     * Cleared whenever a new queue begins. The Infinity Mix explains its own songs ([infinity]).
     */
    val songWhys: StateFlow<SongWhyMap> get() = songWhysFlow

    /**
     * "Not for this reason" on a song Turtle added: Turtle stops adding songs for [reason], and the Hidden
     * page lists it as [title]. False when it was already dismissed (an Undo must leave that alone), or
     * when our runtime is unavailable or fails. Off the calling thread.
     */
    suspend fun notForReason(
        reason: Reason,
        title: String,
    ): Boolean =
        try {
            withContext(Dispatchers.Default) { runtime?.notForReason(reason, title) } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not dismiss a reason", e)
            false
        }

    /** Undo for [notForReason] (no-op when our runtime is unavailable). Off the calling thread. */
    suspend fun undoNotForReason(reason: Reason) {
        try {
            withContext(Dispatchers.Default) { runtime?.undoNotForReason(reason) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not take back a dismissed reason", e)
        }
    }

    /** What the listener hid in Turtle, for the Hidden page. */
    val hidden: StateFlow<List<HiddenEntry>> get() = hiddenEntriesState

    /**
     * True when [song] already carries a Turtle mark ("Not interested", "Less like this"), as last
     * published to [hidden]. Read before a new mark, so its Undo leaves an earlier one in place.
     */
    fun isMarked(song: SongItem): Boolean {
        val key = song.toTrackMeta().key.value
        return hiddenEntriesState.value.any { it.kind == HiddenKind.SONG && it.key == key }
    }

    /** What Home must not show. Compose state: read it during composition and Home follows changes. */
    val hiddenSet: HiddenSet get() = hiddenSetState

    /** Which Home item the next menu belongs to, for its "Not interested" row. */
    val homeMenu: HomeMenuLatch = HomeMenuLatch(Clock.System::nowMs)

    /**
     * Discovery dial: 0 familiar, 0.5 balanced, 1 adventurous. Saved, and applied to the taste engine.
     * The stop shows at once; the engine work runs off the calling thread and fails open.
     */
    suspend fun setDiscoveryDial(position: Double) {
        discoveryDialState.value = position
        try {
            withContext(Dispatchers.Default) { runtime?.setDiscoveryDial(position) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not apply the discovery dial", e)
        }
    }

    /** The dial's current position, restored from our database at startup. */
    val discoveryDial: StateFlow<Double> get() = discoveryDialState

    /** Our current home shelves (Turtle mixes), for screens that lay them out themselves. */
    val homeShelves: List<HomeShelf> get() = KoinPlatform.getKoinOrNull()?.getOrNull<TurtleHomeShelves>()?.shelves.orEmpty()

    /** What Turtle's Home row [homeKey] is made of, for its details page; null when unknown or our module is absent. */
    fun mixAbout(homeKey: String): MixAbout? = KoinPlatform.getKoinOrNull()?.getOrNull<TurtleHomeShelves>()?.about(homeKey)

    /**
     * The playable songs of a library album, artist or playlist (Liked included, newest first, as
     * the Liked page shows), so Shell's Your Library rows can play or queue them in place. Null when
     * it isn't one, has none, or fails to load. Independent of the runtime.
     */
    suspend fun collectionSongs(item: YTItem): List<SongItem>? =
        withContext(Dispatchers.Default) {
            CollectionSongs(
                liked = {
                    KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>()?.dao()?.likedSongsByCreateDateAsc()?.first()
                        ?.map { it.toSongItem() }?.asReversed()
                },
                album = { GlobalYouTubeRepository.instance.getAlbum(it, loadAllPages = false)?.songs },
                playlist = { GlobalYouTubeRepository.instance.getPlaylist(it).playlistSongs() },
                artist = { GlobalYouTubeRepository.instance.getArtistSongs(it) },
            ).songs(item)
        }

    /**
     * Shell is about to save [songIds] to a playlist in one go (a Turtle mix's Save): that is one
     * action, so the playlist-add watcher records none of them as a separate "added to playlist"
     * like. Call before opening the playlist picker. Fails open.
     */
    fun expectBulkPlaylistAdd(songIds: Collection<String>) {
        try {
            KoinPlatform.getKoinOrNull()?.getOrNull<PlaylistAddWatcher>()?.expectBulk(songIds)
        } catch (e: Exception) {
            TurtleLog.error("could not mark a bulk playlist save", e)
        }
    }

    /**
     * Upstream's add-to-playlist order (PickerOrder.kt) for the playlists [ids], which hook #33
     * passes oldest first. Null when upstream's database is absent, slow (1 s) or failing, so
     * Shell keeps the order it was given.
     */
    suspend fun pickerOrder(ids: List<String>): List<String>? =
        try {
            withTimeoutOrNull(1_000) {
                withContext<List<String>?>(Dispatchers.Default) {
                    val db = KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() ?: return@withContext null
                    val idSet = ids.toSet()
                    val playlists = db.dao().editablePlaylistsByCreateDateAsc().first().filter { it.id in idSet }
                    val playtimes = db.dao().playlistLibraryStats(ids).associate { it.playlistId to it.playtime }
                    val settings = Settings.shared
                    pickerOrder(
                        playlists,
                        playtimes,
                        settings.playlistPickerSort,
                        settings.playlistPickerSortDirection,
                        settings.librarySorting(LibraryFilterType.PLAYLISTS),
                        settings.libraryManualOrder,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("playlist picker: could not read the order", e)
            null
        }

    /** False until startup's Turtle shelves are published; true when our module is absent (fail open). Compose state. */
    val homeShelvesReady: Boolean get() = KoinPlatform.getKoinOrNull()?.getOrNull<TurtleHomeShelves>()?.ready ?: true

    private val homeRows: TurtleHomeRows? get() = KoinPlatform.getKoinOrNull()?.getOrNull<TurtleHomeRows>()

    /**
     * Home's Jump back in, newest first: null until first loaded, empty when our module is absent
     * (fail open). Compose state: read it during composition and Home follows changes.
     */
    val homeJumpBackIn: List<SongItem>?
        get() {
            val rows = homeRows ?: return emptyList()
            return rows.jumpBackIn
        }

    /** Which of YouTube's Home rows and grid suggestions match the listener's taste; null until scored. Compose state. */
    val homeRowsPick: HomeRowsPick? get() = homeRows?.pick

    /** Scores Home's candidate YouTube [rows] (HomeLayout.candidates) and grid suggestions [grid], off the calling thread. */
    suspend fun scoreHomeRows(
        rows: List<HomeShelf>,
        grid: List<YTItem>,
    ) {
        try {
            homeRows?.score(rows, grid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("home rows: could not score", e)
        }
    }

    /**
     * Smart Shuffle's opening (SmartShuffleBridge.kt): the head of a plain shuffle of [songs], to play
     * at once, while [smartShuffleRest] builds the rest with recommendations. Without our runtime, the
     * whole list plainly shuffled, with nothing to follow.
     */
    suspend fun smartShuffleOpen(
        songs: List<SongItem>,
        playlistId: String? = null,
    ): SmartShuffleRun =
        withContext(Dispatchers.Default) {
            val r = runtime
            val koin = KoinPlatform.getKoinOrNull()
            if (r == null || koin == null) {
                SmartShuffleRun(songs.filter { it.id.isNotBlank() }.distinctBy { it.id }.shuffled(), emptyList(), -1L, null)
            } else {
                // Its radio calls also teach the co-listening graph. From a playlist page, its plays carry the playlist.
                SmartShuffleBridge(
                    koin.get(), koin.get(), r.observer, YouTubeRadioSource(koin.get(), koin.get()),
                    whys = koin.getOrNull<SongWhys>(),
                ).open(songs, playlistId)
            }
        }

    /**
     * The rest of [run]'s Smart Shuffle after its head, taste-matched recommendations mixed in, to
     * append to the queue. Takes at most about 3 s; plainly shuffled when slow or failing, and empty
     * when there is nothing to add or the listener moved on. [morePlaylistId]: the page showed only
     * the first part of this YouTube playlist; the rest loads within the same budget, so long
     * playlists are shuffled whole, as upstream's Shuffle does.
     */
    suspend fun smartShuffleRest(run: SmartShuffleRun, morePlaylistId: String?): List<SongItem> {
        val bridge = run.bridge ?: return emptyList()
        val rest: (suspend () -> List<SongItem>?)? = morePlaylistId?.let { id -> { wholePlaylist(id) } }
        return try {
            bridge.rest(run, rest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("smart shuffle: could not build the rest", e)
            emptyList()
        }
    }

    /** Every playable song of a paged YouTube playlist; null when it fails (the caller bounds the time). */
    private suspend fun wholePlaylist(playlistId: String): List<SongItem>? =
        try {
            val repo = com.metrolist.shared.state.GlobalYouTubeRepository.instance
            repo.completePlaylistPage(repo.getPlaylistPageData(playlistId)).songs.filterNot { it.isUnavailable }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("smart shuffle: could not load the whole playlist", e)
            null
        }

    /**
     * Hook: re-rank upstream's filtered radio page with the taste engine. [seedId] is the song the
     * station was started from; null when no station was asked for, so the playing song seeds it.
     * [songsOnly]: the queue takes no videos or podcast episodes (upstream's `recommendationsSongsOnly`),
     * which matters for pages fetched past a page of ruled-out songs, as no caller filtered them.
     */
    suspend fun rankRadio(
        page: RadioQueuePage,
        seedId: String? = null,
        songsOnly: Boolean = false,
        // Off the calling thread, like every other entry point here. Upstream calls this from a
        // Dispatchers.Main scope on both platforms (MusicService's serviceScope, desktop's PlayerState),
        // so the whole radio ranking — scoring, sorting, spacing — ran on the thread drawing the UI,
        // at every autoplay page. Its own 1.5 s fail-open budget could not help: withTimeoutOrNull is
        // cooperative, and the scoring section has no suspension point to cancel at.
    ): RadioQueuePage = withContext(Dispatchers.Default) { runtime?.rankRadio(page, seedId, songsOnly) } ?: page

    /**
     * YouTube Music's Explore page (moods and genres, new releases, charts, community playlists) for
     * Shell's Explore, loaded on its own (TurtleExplore.kt): signed in, Home's feed does not carry it.
     * Independent of the runtime and Koin; an empty state when the loader cannot be reached.
     */
    val explore: StateFlow<ExploreState>
        get() =
            try {
                TurtleExplore.shared.state
            } catch (e: Exception) {
                TurtleLog.error("explore unavailable", e)
                noExplore
            }

    /** Loads Explore in the background unless a fresh one is kept; [force] reloads (Retry). Never throws. */
    fun loadExplore(force: Boolean = false) {
        try {
            TurtleExplore.shared.load(force)
        } catch (e: Exception) {
            TurtleLog.error("explore: could not start a load", e)
        }
    }

    private val noExplore: StateFlow<ExploreState> = kotlinx.coroutines.flow.MutableStateFlow(ExploreState(failed = true))

    /**
     * YouTube Music's whole Moods & genres page, grouped as YouTube groups it (TurtleMoods.kt). Its own
     * loader, so a failure here leaves the rest of Explore alone. Explore's page carries only the few
     * tiles YouTube puts on it; this one carries every category it offers.
     */
    val moods: StateFlow<MoodsState>
        get() =
            try {
                TurtleMoods.shared.state
            } catch (e: Exception) {
                TurtleLog.error("moods unavailable", e)
                noMoods
            }

    /** Loads the categories in the background unless a fresh set is kept; [force] reloads (Retry). Never throws. */
    fun loadMoods(force: Boolean = false) {
        try {
            TurtleMoods.shared.load(force)
        } catch (e: Exception) {
            TurtleLog.error("moods: could not start a load", e)
        }
    }

    private val noMoods: StateFlow<MoodsState> = kotlinx.coroutines.flow.MutableStateFlow(MoodsState(failed = true))

    /**
     * What the listener played, for Shell's listening page (TurtleListening.kt). Reads the stored
     * history when a period is asked for and keeps each period's summary briefly; nothing is computed
     * or watched until the page opens.
     */
    val listening: StateFlow<ListeningState>
        get() =
            try {
                listeningLoader()?.state ?: noListening
            } catch (e: Exception) {
                TurtleLog.error("listening unavailable", e)
                noListening
            }

    /** Shows [period], computing its summary unless a fresh one is kept; [force] recomputes (Retry). */
    fun loadListening(
        period: ListeningPeriod,
        force: Boolean = false,
    ) {
        try {
            listeningLoader()?.select(period, force)
        } catch (e: Exception) {
            TurtleLog.error("listening: could not start the $period summary", e)
        }
    }

    /** The listening page's calendar: months with listens and "On this day" (TurtleListening.kt). */
    val listeningCalendar: StateFlow<ListeningCalendarState>
        get() =
            try {
                listeningLoader()?.calendarState ?: noListeningCalendar
            } catch (e: Exception) {
                TurtleLog.error("listening calendar unavailable", e)
                noListeningCalendar
            }

    /** Computes the calendar unless a fresh one is kept for today; [force] recomputes. Never throws. */
    fun loadListeningCalendar(force: Boolean = false) {
        try {
            listeningLoader()?.loadCalendar(force)
        } catch (e: Exception) {
            TurtleLog.error("listening: could not start the calendar", e)
        }
    }

    /**
     * The YouTube Music page of a top artist nothing on the device has one for, when the listener taps
     * it; null when none is found or our module is not loaded.
     */
    suspend fun findArtistPage(name: String): String? =
        try {
            withContext(Dispatchers.Default) { listeningLoader()?.findArtistPage(name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: could not look up an artist", e)
            null
        }

    private val noListeningCalendar: StateFlow<ListeningCalendarState> =
        kotlinx.coroutines.flow.MutableStateFlow(ListeningCalendarState(failed = true))

    private fun listeningLoader(): TurtleListening? = KoinPlatform.getKoinOrNull()?.getOrNull<TurtleListening>()

    /** Whether Turtle's listening is here to delete from (not where our module is not loaded, as on iOS). */
    val listeningAvailable: Boolean get() = runCatching { listeningLoader() != null }.getOrDefault(false)

    /**
     * "Remove from your listening" on the listening page, for the song grouped under [identity] from
     * [storedKeys] (as [app.turtleplayer.events.ListeningTrack] carries them). False without our runtime or on failure. Off the calling thread.
     */
    suspend fun forgetListeningSong(
        identity: String,
        storedKeys: Set<String>,
    ): Boolean =
        try {
            withContext(Dispatchers.Default) { runtime?.forgetSong(identity, storedKeys) != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not remove a song from listening", e)
            false
        }

    /** "Clear listening history" in Settings. False without our runtime or on failure. Off the calling thread. */
    suspend fun clearListeningHistory(): Boolean =
        try {
            withContext(Dispatchers.Default) { runtime?.clearListeningHistory() != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not clear listening history", e)
            false
        }

    /** Size of the playback diagnostics log (the drive log) in bytes; null where none is kept (desktop, iOS). */
    val driveLogBytes: StateFlow<Long?> get() = DriveLog.bytes

    /** "Clear playback diagnostics" in Settings: deletes the drive log. False where none is kept or on failure. Off the calling thread. */
    suspend fun clearDriveLog(): Boolean =
        try {
            withContext(Dispatchers.Default) { DriveLog.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not clear the drive log", e)
            false
        }

    // Turtle data (TurtleBackup.kt): backing up and restoring turtle.db, and the note on a damaged one.
    private fun turtleStore(): SqlitePlayEventStore? = KoinPlatform.getKoinOrNull()?.getOrNull<SqlitePlayEventStore>()

    /** Whether Turtle's database is here to back up (not where our module is not loaded, as on iOS). */
    val turtleDataAvailable: Boolean get() = runCatching { turtleStore() != null }.getOrDefault(false)

    /** What a backup made now would hold; null without our database or on failure. Off the calling thread. */
    suspend fun turtleDataSummary(): TurtleBackupInfo? =
        turtleData("read Turtle data") { turtleStore()?.summary() }

    /** "Back up Turtle data": a consistent copy written to [to]. What it holds, or null on failure. */
    suspend fun backUpTurtleData(to: TurtleBackupFile): TurtleBackupInfo? =
        turtleData("back up Turtle data") {
            val store = turtleStore() ?: return@turtleData null
            val scratch = store.backupScratchPath
            try {
                store.snapshotTo(scratch).also {
                    to.copyFrom(scratch)
                    TurtleLog.info("turtle data: backed up ${it.plays} plays")
                }
            } finally {
                store.discard(scratch)
            }
        }

    /**
     * Copies the backup the listener picked beside turtle.db and checks it. A [TurtleBackupCheck.Ready]
     * copy waits there for [restoreTurtleData] or [discardCheckedBackup]; anything else is deleted.
     */
    suspend fun checkTurtleBackup(from: TurtleBackupFile): TurtleBackupCheck =
        turtleData("check a Turtle backup") {
            val store = turtleStore() ?: return@turtleData TurtleBackupCheck.NotTurtle
            val scratch = store.restoreScratchPath
            var ready = false
            try {
                if (!from.copyTo(scratch)) return@turtleData TurtleBackupCheck.NotTurtle
                store.inspectBackup(scratch).also { ready = it is TurtleBackupCheck.Ready }
            } finally {
                if (!ready) store.discard(scratch)
            }
        } ?: TurtleBackupCheck.NotTurtle

    /** Replaces Turtle's data with the backup [checkTurtleBackup] found ready. What was restored, or null on failure (data unchanged). */
    suspend fun restoreTurtleData(): TurtleBackupInfo? =
        turtleData("restore Turtle data") {
            val store = turtleStore() ?: return@turtleData null
            try {
                runtime?.restoreTurtleData(store.restoreScratchPath)
            } finally {
                store.discard(store.restoreScratchPath)
            }
        }

    /** The listener did not confirm the restore: the checked copy is deleted. */
    suspend fun discardCheckedBackup() {
        turtleData("discard a checked backup") { turtleStore()?.let { it.discard(it.restoreScratchPath) } }
    }

    /** A damaged turtle.db that was set aside, until dismissed; null otherwise. */
    suspend fun turtleDataSetAside(): TurtleDataSetAside? =
        turtleData("read the set-aside note") { turtleStore()?.setAside() }

    suspend fun dismissTurtleDataSetAside() {
        turtleData("dismiss the set-aside note") { turtleStore()?.dismissSetAside() }
    }

    /** Off the calling thread; null (and logged) on failure, as the other Settings actions fail open. */
    private suspend fun <T> turtleData(
        what: String,
        block: suspend () -> T?,
    ): T? =
        try {
            withContext(Dispatchers.Default) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not $what", e)
            null
        }

    private val noListening: StateFlow<ListeningState> = kotlinx.coroutines.flow.MutableStateFlow(ListeningState(failed = true))

    // Spoken word (TurtleSpoken.kt): podcast shelves, the audiobook catalog and per-book resume.
    /** Podcasts and audiobooks for Shell; independent of the runtime, so it works before it starts. */
    val spoken: TurtleSpoken get() = TurtleSpoken

    private const val KOIN_POLL_MS = 100L
    private const val STARTUP_WAIT_MS = 60_000L
    private const val HEARTBEAT_MS = 30_000L
}

/**
 * Whether our runtime should warm the stream resolver at startup. Android and iOS upstream already
 * do this from their UI; desktop never does, so its first play pays the full extractor warm-up.
 */
internal expect val warmStreamResolverOnStart: Boolean

/**
 * Loads the audio decoder ahead of the first play, where it is a set of native files that otherwise
 * load on that play. The first time a PC sees them its antivirus checks each one: on Windows that made
 * the first song take 9 to 10 seconds to start. Slow, so off the UI thread. Nothing to do on phones.
 */
internal expect fun loadAudioDecoder()

/**
 * Off in tests that fill upstream's database before they start the runtime themselves: an automatic
 * start that wins that race reads an empty database, and its import and first library read are the
 * only ones (seen on a two-core Linux runner, never on a faster machine).
 */
internal var turtleAutoStart: Boolean = true

/**
 * Created eagerly by Koin; starts the runtime off the UI thread as soon as Koin can resolve it,
 * retrying briefly when it races module loading.
 */
class TurtleAutoStart(turtleScope: TurtleScope) {
    init {
        if (turtleAutoStart) turtleScope.scope.launch {
            // Before the runtime starts: no screen may restore a stored Spotify session first.
            TurtleDefaults.applyEveryStart()
            RefusedHosts.install(GlobalYouTube.client)
            TurtleBridge.startWhenReady()
        }
    }
}
