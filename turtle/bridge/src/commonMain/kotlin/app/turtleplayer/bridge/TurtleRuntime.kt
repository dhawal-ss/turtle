package app.turtleplayer.bridge

import kotlinx.coroutines.flow.StateFlow
import app.turtleplayer.search.DocType
import app.turtleplayer.search.LexicalQuery
import app.turtleplayer.search.LocalItem
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.LocalSource
import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.FeedbackKind
import app.turtleplayer.events.listeningIdentity
import app.turtleplayer.events.imports.ImportReport
import app.turtleplayer.events.imports.StagedImport
import app.turtleplayer.events.imports.commit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind
import app.turtleplayer.taste.ClusterAnchor
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.DiscoveryDial
import app.turtleplayer.taste.Hidden
import app.turtleplayer.taste.LessLikeThis
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.SavedKind
import app.turtleplayer.taste.Served
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteCluster
import app.turtleplayer.taste.TasteEngine
import app.turtleplayer.taste.TasteProfile
import app.turtleplayer.taste.eligibleExternal
import app.turtleplayer.taste.hidden
import app.turtleplayer.taste.undo
import com.metrolist.shared.api.searchSummaryOverride
import com.metrolist.shared.model.RadioQueuePage
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.screens.homeShelvesOverride
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.viewmodels.libraryContentSearchOverride
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.TimeSource

/** Wires our engines into the running app once, and serves the upstream hook calls. */
@OptIn(ExperimentalAtomicApi::class, ExperimentalTime::class)
class TurtleRuntime(
    private val turtleScope: TurtleScope,
    val observer: PlayerObserver,
    private val librarySync: LibrarySync,
    private val library: LocalLibrary,
    private val taste: TasteEngine,
    private val cache: SongCache,
    private val search: TurtleSearch,
    private val home: TurtleHomeShelves,
    private val store: SqlitePlayEventStore,
    val infinity: InfinityMix,
    private val coListening: CoListeningSync,
    private val history: MetrolistHistoryImport,
    private val playlistAdds: PlaylistAddWatcher,
    private val blocks: UpstreamBlocks,
    private val homeRows: TurtleHomeRows,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** How long radio ranking may take before upstream's order is kept. */
    private val rankTimeoutMs: Long = RANK_TIMEOUT_MS,
    /** Upstream's content settings for a radio song, read when the page is served. Tests replace it. */
    private val blocked: (SongItem) -> Boolean = upstreamBlocked,
    /** The next page of a radio station; only used to page past a page of ruled-out songs. Tests replace it. */
    private val continueRadio: suspend (String) -> RadioQueuePage = youTubeRadioContinuation,
    /** Records likes and library adds with their time, for outcome measurement only (SaveWatcher.kt). */
    private val saves: SaveWatcher? = null,
    /** The listening page's summaries, dropped when history changes. */
    private val listening: TurtleListening? = null,
    /** Whether the device is online; offline, search's local stage keeps only songs that can play. */
    private val isOnline: () -> Boolean = { PlaybackNetworkStateStore.current.connected },
    /** Song ids whose audio is stored and readable (upstream's OfflineSongAvailability, bound on desktop and Android); null reads the song table's flags. */
    private val offlineSongIds: suspend () -> Set<String>? = { null },
    /** Whether the file behind one of the listener's own songs can be read. Tests replace it. */
    private val localFileReadable: (String?) -> Boolean = ::localSongFileReadable,
    /** How long the first fresh shelves wait for startup's history import. Tests shorten it. */
    private val historyImportWaitMs: Long = HISTORY_IMPORT_WAIT_MS,
    /** Why Turtle added each song of the current queue, for Shell's reason lines (SongWhys.kt). */
    private val songWhys: SongWhys? = null,
) {
    private val started = AtomicBoolean(false)

    /** Completed once the saved taste state has been read (or found unreadable), so nothing saves defaults over it. */
    private val tasteRestored = CompletableDeferred<Unit>()

    /** Completed once startup's Metrolist history import has finished (or failed), so the first fresh shelves include it. */
    private val historyImported = CompletableDeferred<Unit>()

    /** Set when the first fresh shelves stopped waiting for a slow import: the import then rebuilds them. */
    private val shelvesBuiltBeforeImport = AtomicBoolean(false)

    /** Completed once the saved Hidden records are back (after [tasteRestored]), so radio can match other uploads of hidden songs. */
    private val hiddenRestored = CompletableDeferred<Unit>()

    // Display data of what the listener hid in Turtle (titles, thumbnails), saved under [PREF_HIDDEN].
    private val hiddenLock = Mutex()
    private var hiddenRecords: List<HiddenEntry> = emptyList()
    private val publishLock = Mutex()

    // "Less like this" passes on the Infinity Mix still waiting for its lock, by song id: Undo waits for them.
    private val passLock = Mutex()
    private val pendingPasses = HashMap<String, Job>()

    // Search's last read of [offlineSongIds], with when it started.
    private class OfflineIds(val atMs: Long, val ids: Set<String>?)
    private val offlineIdsLock = Mutex()
    private val offlineIds = AtomicReference<OfflineIds?>(null)

    /** One history write at a time: imports (startup's Metrolist one too), removals and clearing. */
    private val importWrites = Mutex()

    /** Repairing older skips, resetting taste and "Don't learn from this": how taste reads stored history, never the history itself. */
    private val historyLens = TasteHistoryLens(store, taste, tasteRepairState, notLearnedState)

    /** Skippable artist picks for a young profile (ArtistPicks.kt): saved with the taste state, Home rebuilt after. */
    val artistPicks =
        TurtleArtistPicks(
            taste, store, cache, coListening,
            awaitRestored = { tasteRestored.await() },
            saveTaste = { saveTasteState() },
            refreshHome = {
                home.refresh()
                homeRows.invalidate()
            },
        )

    /** Resumes after a crash or system kill mid-song, then keeps the playing mark (CrashResume.kt). */
    suspend fun crashResume(currentSong: StateFlow<SongItem?>, isPlaying: StateFlow<Boolean>) = CrashResume.run(store, currentSong, isPlaying)

    /** Idempotent. Called from the first player hook, which runs early on both platforms. */
    fun start() {
        if (!started.compareAndSet(expectedValue = false, newValue = true)) return
        val scope = turtleScope.scope
        DriveLog.start(scope)
        librarySync.start(scope)
        observer.startCheckpoints(scope)
        // Pausing listening history drops the play in progress at once, even when the player is in the
        // background with Shell gone. Explicit votes (likes, playlist adds, Not interested) still apply.
        observer.followHistoryPause(scope, settledSnapshotFlow { listenHistoryPaused() })
        playlistAdds.start(scope)
        // Early: in-app like events are not replayed, so a like made before this collects is lost.
        saves?.start(scope)
        blocks.start(scope)
        scope.launch { TurtleDefaults.applyOnce(store) }
        // Load history and build the taste profile now, so the first radio page is not ranked cold.
        scope.launch {
            try {
                readTasteState(store, taste)
            } finally {
                tasteRestored.complete(Unit)
            }
            // A failure anywhere up to the import must not hold fresh shelves for good.
            var imported = false
            try {
                try {
                    restoreHidden()
                } finally {
                    hiddenRestored.complete(Unit)
                }
                // Home's Turtle row keys are rebuilt with the shelves (a cluster mix's id is its index), so
                // which rows are dismissed is worked out again for each new set.
                scope.launch { settledSnapshotFlow { home.shelves.map { it.key } }.collect { publishHidden() } }
                restoreDiscoveryDial()
                // So playlist pages and Now Playing know what taste leaves out before Settings opens.
                runCatching { historyLens.loadNotLearned() }
                    .onFailure { if (it is CancellationException) throw it else TurtleLog.error("could not read what taste leaves out", it) }
                infinity.restore()
                // Before the first profile build, so a listener coming from Metrolist is not cold. Under
                // the history write lock, so a clear or removal never lands between staging and commit.
                imported =
                    runCatching { importWrites.withLock { history.runOnce() } }
                        .onFailure { if (it is CancellationException) throw it else TurtleLog.error("history import failed", it) }
                        .getOrDefault(false)
                // A listener coming from Metrolist sees the imported plays without waiting for their next play.
                homeRows.refreshJumpBackIn()
                runCatching { taste.refresh() }
            } finally {
                historyImported.complete(Unit)
            }
            // Home may have been scored on the profile from before the import: score it again.
            homeRows.invalidate()
            // The first fresh shelves stopped waiting and were built without the import: build them again,
            // after any build still running, so its shelves are not kept.
            if (imported && shelvesBuiltBeforeImport.load()) home.rebuild()
        }
        // After the saved controls are back, so the first Jump back in already leaves out muted artists.
        // Its own launch: Home's grid waits for Jump back in, so a failed restore must not stop it.
        scope.launch {
            tasteRestored.await()
            homeRows.start(scope)
        }
        // Each new queue occurrence starts a fresh short-term session in the engine at once, before its
        // plays arrive, so its first ranking keeps what they teach (rankExternal's station is the backstop).
        // The first value too: otherwise the first radio page after launch, ranked for an occurrence the
        // engine was never told about, would reset away everything played since launch.
        scope.launch {
            observer.occurrences.collect { occ ->
                try {
                    taste.beginOccurrence(stationKey(occ))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("taste: could not begin queue occurrence $occ", e)
                }
            }
        }
        // A song's reason never outlives its queue.
        songWhys?.let { w -> scope.launch { observer.occurrences.collect { w.onOccurrence(it) } } }
        taste.observe(scope)
        coListening.start(scope, taste)
        artistPicks.start(scope, store.newEvents)
        // Finishes and quick skips of Infinity songs tune their genre without a tap; every play also
        // moves the exploration state, which is saved with the listener's controls.
        scope.launch {
            store.newEvents.collect {
                try {
                    infinity.onPlayEvent(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("infinity: could not read a play", e)
                }
                saveTasteState()
            }
        }
        libraryContentSearchOverride = ::searchLibrary
        searchSummaryOverride = ::rerankSearch
        homeShelvesOverride = home::mergeInto
        scope.launch {
            // After the saved kept shelves are back in the engine, so restored rows are not replaced by a fresh build.
            // Saved shelves come from our own database and show at once; only fresh builds resolve
            // through the library mirror, so they wait for its first sync.
            tasteRestored.await()
            home.start(
                scope,
                libraryReady = {
                    if (withTimeoutOrNull(10_000L) { librarySync.awaitReady() } == null) {
                        TurtleLog.info("home: library unavailable, refreshing again after recovery")
                        scope.launch {
                            librarySync.awaitReady()
                            home.refresh()
                        }
                    }
                    awaitStartupImport()
                },
            )
        }
        // Liked and library songs (YouTube Music likes included) count toward taste from the first launch.
        scope.launch {
            var likedBefore: Set<TrackKey>? = null
            librarySync.saved.collect { saved ->
                if (saved == null) return@collect
                runCatching { taste.setSavedTracks(saved.tracks, saved.likesComplete) }
                    .onFailure { if (it is CancellationException) throw it else TurtleLog.error("could not apply saved songs", it) }
                val liked = saved.tracks.filter { it.kind == SavedKind.LIKED }.mapTo(HashSet()) { it.meta.key }
                val before = likedBefore
                likedBefore = liked
                if (before == null || before == liked) return@collect
                val added = liked.count { it !in before }
                turtleScope.scope.launch { likesChanged(burst = added >= LIKE_BURST) }
            }
        }
        if (warmStreamResolverOnStart) scope.launch {
            // Leave first composition and database recovery ahead of speculative resolver work.
            delay(1_000L)
            warmStreamResolver()
        }
        scope.launch(Dispatchers.IO) {
            delay(1_000L)
            // A play that comes first or meanwhile waits only for what is left; a failure shows on that play.
            runCatching { loadAudioDecoder() }.onFailure { TurtleLog.error("audio decoder did not load ahead", it) }
        }
        scope.launch {
            // The first search of a run costs far more than the rest while its code loads, and it used to be
            // the first letter typed that paid. One broad search nobody sees takes that on instead.
            librarySync.awaitReady()
            delay(2_000L)
            runCatching { search.local("s", typing = true) }
                .onFailure { if (it is CancellationException) throw it else TurtleLog.error("search did not warm up", it) }
        }
        scope.launch { watchLikes() }
        TurtleLog.info("runtime started")
    }

    /**
     * Returns once startup's Metrolist import has finished, so the day's and week's kept shelves are not
     * built from the history before it; after [historyImportWaitMs] at most, as a first import can be slow.
     */
    internal suspend fun awaitStartupImport() {
        if (withTimeoutOrNull(historyImportWaitMs) { historyImported.await() } == null) {
            shelvesBuiltBeforeImport.store(true)
            TurtleLog.info("home: history import still running, fresh shelves built without it")
        }
    }

    /** Echo Music-style warm-up: pays the extractor and token setup before the first play, not on it. */
    private suspend fun warmStreamResolver() {
        val resolver = withTimeoutOrNull(RESOLVER_WAIT_MS) {
            var r = GlobalYouTubeRepository.streamResolver
            while (r == null) {
                delay(200)
                r = GlobalYouTubeRepository.streamResolver
            }
            r
        } ?: return
        val startedAt = TimeSource.Monotonic.markNow()
        runCatching { resolver.prewarm() }
            .onSuccess { TurtleLog.info("stream resolver warmed in ${startedAt.elapsedNow().inWholeMilliseconds}ms") }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("stream resolver warm-up failed", it) }
    }

    /**
     * Orders upstream's radio candidates (already filtered for blocked and queued songs) with the
     * taste engine. [seedId] is the song the station was started from: it seeds the ranking only
     * when we know that song, and the page is ranked by taste alone otherwise.
     *
     * Every way out applies the same exclusions first ([eligibleExternal]): Not interested songs and
     * every other upload of them, muted artists, duplicate uploads, the seed's own song, upstream's
     * content settings as they are now, and, for a [songsOnly] queue, videos and podcast episodes.
     * Only ranking itself is optional: when it cannot finish in time, upstream's order is kept.
     * A page left with no song pages on (bounded), so a station of hidden songs does not stall.
     */
    suspend fun rankRadio(
        page: RadioQueuePage,
        seedId: String? = null,
        songsOnly: Boolean = false,
    ): RadioQueuePage {
        // The queue occurrence this page is for, read before anything slow: tags and the engine's station follow it.
        val gen = observer.occurrence()
        var seedFrom = "not looked up"
        // The station's song, seen by the catch below too: every way out says which radio a song is from.
        var seedSong: SongItem? = null
        var current = page
        var paged = 0
        var eligible: List<SongItem>? = null
        return try {
            cache.putAll(page.songs)
            // Hides and mutes are empty until the saved state and the Hidden records are back: wait, briefly (a cold start).
            withTimeoutOrNull(RESTORE_WAIT_MS) {
                tasteRestored.await()
                hiddenRestored.await()
            }
            // A station's own song when one was asked for, never the playing song instead of it and never
            // a candidate: callers took the station's song off the page, and the exclusions drop a candidate
            // seed. With no station asked for (a queue running on), the radio is the playing song's.
            seedSong =
                withTimeoutOrNull(SEED_WAIT_MS) {
                    val playing = observer.currentSong()
                    when {
                        seedId == null -> playing?.also { seedFrom = "player ${it.id}" }
                        playing?.id == seedId -> playing.also { seedFrom = "player" }
                        else -> cache.get(seedId)?.also { seedFrom = "song cache" }
                    }
                }
            val seed = seedSong?.toTrackMeta()
            if (seed == null) seedFrom = "unknown, seedless"
            var songs = eligibleSongs(page, seedId, seed, songsOnly)
            eligible = songs
            if (songs.isEmpty() && page.continuation != null) {
                val more =
                    pageUntilEligible(page, MAX_EXTRA_PAGES, PAGING_DEADLINE_MS, continueRadio) { next ->
                        cache.putAll(next.songs)
                        eligibleSongs(next, seedId, seed, songsOnly)
                    }
                current = more.page
                songs = more.eligible
                eligible = songs
                paged = more.fetched
            }
            val label = seedLabel(seedId, seedFrom) + if (paged > 0) "; paged $paged" else ""
            if (songs.size < 2) {
                val kept = served(current, songs, Served.PROVIDER, gen, seedSong)
                TurtleLog.info("radio: $label; kept a ${current.songs.size}-song page (${kept.songs.size} left)")
                return kept
            }
            if (observer.occurrence() != gen) {
                // The listener started something else while the page loaded: a page of the earlier queue
                // must not move the engine's session back to it, and its songs carry no tag.
                TurtleLog.info("radio: $label; the queue moved on while the page loaded, kept upstream order")
                return served(current, songs, Served.PROVIDER, gen, seedSong)
            }
            // The profile ranking read, kept to say which songs are new to the listener.
            var rankedWith: TasteProfile? = null
            val ranked =
                try {
                    withTimeoutOrNull(rankTimeoutMs) {
                        // Learned only from a known seed: an unknown one would link the wrong artist.
                        if (seed != null) coListening.observeRadio(seed, current.songs)
                        // With the profile now: it knows the recording of a hidden song the cache has forgotten.
                        val profile = taste.profile().also { rankedWith = it }
                        val hidden = hiddenRecordings(taste.controls, profile, hiddenSongRecords(), cache)
                        val byId = songs.associateBy { it.id }
                        val metas = songs.map { it.toTrackMeta() }
                        taste.rankExternal(seed, metas, hiddenRecordings = hidden, station = stationKey(gen)).mapNotNull { item ->
                            item.track.youtubeId?.let(byId::get)?.let { song ->
                                song to SurfaceTag.format(PlayOrigin(PlayPlace.RADIO, item.source, item.slot, served = Served.RANKED))
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("radio: $label; ranking failed, kept upstream order", e)
                    return served(current, songs, Served.FAILED, gen, seedSong)
                }
            if (ranked == null) {
                TurtleLog.info(
                    "radio: $label; ranking exceeded ${rankTimeoutMs}ms, kept upstream order of ${songs.size} of ${current.songs.size}",
                )
                return served(current, songs, Served.TIMEOUT, gen, seedSong)
            }
            // Tagged only once ranking is done, so a timeout never leaves songs marked as ranked; and only
            // for the occurrence the page was ranked for: a result that comes back after it ended is not.
            observer.tagAll(ranked.map { (song, tag) -> song.id to tag }, gen)
            val profile = rankedWith
            songWhys?.put(
                gen,
                ranked.associate { (song, _) ->
                    song.id to radioWhy(seed, Served.RANKED, newToYou = profile?.let { p -> (p.track(song.toTrackMeta().key)?.plays ?: 0) == 0 })
                },
            )
            val stale = if (observer.occurrence() != gen) " for an earlier queue, untagged" else ""
            TurtleLog.info("radio: $label; ranked ${ranked.size} of ${current.songs.size} candidates$stale")
            current.copy(songs = ranked.map { it.first })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Only the steps before ranking get here (the seed lookup, paging); the page keeps the basic exclusions.
            TurtleLog.error("radio: ${seedLabel(seedId, seedFrom)}; could not prepare the page, kept upstream order", e)
            served(current, eligible ?: basicExclusions(current, seedId, songsOnly), Served.FAILED, gen, seedSong)
        }
    }

    private fun seedLabel(
        seedId: String?,
        from: String,
    ) = if (seedId == null) "no station asked, seed $from" else "seed $seedId ($from)"

    /** The saved Hidden page records (titles and artists of hidden songs), read under their lock. */
    private suspend fun hiddenSongRecords(): List<HiddenEntry> = hiddenLock.withLock { hiddenRecords }

    /**
     * [page]'s songs the listener may be offered, in upstream's order, by the rule ranking applies
     * ([eligibleExternal]) plus upstream's content settings ([blocked]) and, for a [songsOnly] queue,
     * no videos or episodes. The station's own song ([seedId]) is never a candidate, even when its
     * recording is unknown: pages fetched past the first skipped the caller's filter that drops it.
     * Lock-free on the engine: its controls are read without its mutex, and the profile is skipped.
     * Falls back to [basicExclusions] when a step fails.
     */
    private suspend fun eligibleSongs(
        page: RadioQueuePage,
        seedId: String?,
        seed: TrackMeta?,
        songsOnly: Boolean,
    ): List<SongItem> =
        try {
            val controls = taste.controls
            val hidden = hiddenRecordings(controls, profile = null, records = hiddenSongRecords(), cache = cache)
            val playable = page.songs.filterNot { it.id == seedId || (songsOnly && it.notASong()) || blocked(it) }
            eligibleExternal(seed, playable.map { it.toTrackMeta() }, controls, hidden).backTo(playable)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("radio: could not apply every exclusion, kept Not interested songs and muted artists out", e)
            basicExclusions(page, seedId, songsOnly)
        }

    /**
     * The last resort: [page]'s songs without Not interested uploads and muted artists (and, for a
     * [songsOnly] queue, videos and episodes), the rule that needs nothing but the engine's controls.
     * Only when even that fails is the page kept as it came.
     */
    private fun basicExclusions(
        page: RadioQueuePage,
        seedId: String?,
        songsOnly: Boolean,
    ): List<SongItem> =
        try {
            val controls = taste.controls
            page.songs.filterNot { song ->
                if (song.id == seedId || (songsOnly && song.notASong())) return@filterNot true
                val meta = song.toTrackMeta()
                meta.artistKey in controls.mutedArtists || meta.key in controls.lessLikeThisTracks
            }
        } catch (e: Exception) {
            TurtleLog.error("radio: could not apply the listener's exclusions", e)
            page.songs
        }

    /**
     * [page] with [songs] (upstream's order, minus what the listener ruled out), tagged with why it
     * was not ranked ([served]). Chips and continuation stay, even when no song is left.
     */
    private suspend fun served(
        page: RadioQueuePage,
        songs: List<SongItem>,
        served: Served,
        gen: Long,
        seed: SongItem?,
    ): RadioQueuePage {
        val kept = if (songs == page.songs) page else page.copy(songs = songs)
        tagServed(kept, served, gen, seed)
        return kept
    }

    /** Why a radio song is queued: the station's song ([seed]) and who ordered it. No "Not for this reason" on radio. */
    private fun radioWhy(
        seed: TrackMeta?,
        served: Served,
        newToYou: Boolean?,
    ) = SongWhy(
        PlayPlace.RADIO,
        seed?.let { Reason.UpstreamRadio(it.key) },
        seed?.title?.takeIf { it.isNotBlank() },
        newToYou = newToYou,
        served = served,
        canDismiss = false,
    )

    /**
     * Tags a radio page we return unranked with why ([served]); no source or slot, so per-source
     * learning ignores it. Only while occurrence [gen] lasts. Bounded and never throws: the
     * observer's lock can be busy saving a play. Each song also says which radio it is from ([seed]);
     * whether it is new to the listener stays unknown here, as reading the profile waits on the engine.
     */
    private suspend fun tagServed(
        page: RadioQueuePage,
        served: Served,
        gen: Long,
        seed: SongItem?,
    ) {
        try {
            val why = radioWhy(seed?.toTrackMeta(), served, newToYou = null)
            songWhys?.put(gen, page.songs.associate { it.id to why })
        } catch (e: Exception) {
            TurtleLog.error("radio: could not say why ${page.songs.size} songs were queued", e)
        }
        val detail = SurfaceTag.format(PlayOrigin(PlayPlace.RADIO, served = served))
        try {
            withTimeoutOrNull(TAG_TIMEOUT_MS) { observer.tagAll(page.songs.map { it.id to detail }, gen) }
                ?: TurtleLog.info("radio: could not tag ${page.songs.size} songs as ${served.tag} in time")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("radio: could not tag songs as ${served.tag}", e)
        }
    }

    /**
     * The listener's own songs for [query], before YouTube answers (or without it): null until the
     * library index has finished its first sync, when nothing matches, or on failure. Offline, or when
     * [offline] says YouTube could not be reached, only songs that can play offline are kept. [fresh]
     * false (typing) may reuse offline ids read in the last [OFFLINE_IDS_TTL_MS].
     */
    suspend fun searchLocal(query: String, offline: Boolean = false, fresh: Boolean = true): SearchSummaryPage? {
        if (query.isBlank()) return null
        if (!librarySync.isReady() && withTimeoutOrNull(2_000L) { librarySync.awaitReady() } == null) return null
        return try {
            val playable = if (isOnline() && !offline) {
                // Online again: the next offline period reads the ids anew.
                offlineIds.store(null)
                null
            } else {
                librarySync.playableOffline(offlineIdsFor(fresh))
            }
            search.local(query.trim(), playable, typing = !fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("search: local stage failed", e)
            null
        }
    }

    /**
     * Which of [songs] can play with no connection, from the files themselves and not the song table's
     * flags, which outlive a deleted file. Null when this platform can't check its files (iOS), so nothing
     * is claimed. Always a fresh read: a download that just finished counts at once.
     */
    suspend fun playsOffline(songs: List<SongItem>): Set<String>? {
        val stored = offlineIdsFor(fresh = true) ?: return null
        return songs.filter { song ->
            if (song.isLocal || song.id.startsWith("local_")) localFileReadable(song.endpointParams) else song.id in stored
        }.mapTo(HashSet()) { it.id }
    }

    /** [query] when the search engine reads it as a mood phrase (an Infinity Mix can start from it); null otherwise. */
    suspend fun moodPhrase(query: String): String? = search.moodPhrase(query)

    /**
     * The offline ids (file checks and a database pass), read one caller at a time so keystrokes
     * that overlap share one read; [fresh] always reads them again. A read whose caller a newer
     * keystroke cancels still finishes and fills the cache, so the keystroke waiting on the lock reuses it.
     */
    private suspend fun offlineIdsFor(fresh: Boolean): Set<String>? =
        offlineIdsLock.withLock {
            val now = nowMs()
            val held = offlineIds.load()
            if (!fresh && held != null && now >= held.atMs && now - held.atMs < OFFLINE_IDS_TTL_MS) return@withLock held.ids
            withContext(NonCancellable) { offlineSongIds().also { offlineIds.store(OfflineIds(now, it)) } }
        }

    /**
     * Re-ranks upstream's online search page; null keeps upstream's page. Upstream calls this from its
     * view model's Main scope, so the merge, block lists and affinity rebuild move off it here.
     */
    private suspend fun rerankSearch(query: String, page: SearchSummaryPage): SearchSummaryPage? =
        try {
            withContext(Dispatchers.Default) { search.rerank(query, page) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("search: re-ranking failed, kept upstream results", e)
            null
        }

    /** A like made anywhere in the app becomes a taste signal for the song playing now. */
    private suspend fun watchLikes() {
        var previous: Set<String>? = null
        // A flow of upstream's since its merge of 5 Dec 2026; it was Compose state, read through settledSnapshotFlow.
        SongLikeState.likedSongIds.collect { liked ->
            val before = previous
            previous = liked
            if (before == null) return@collect
            val current = observer.currentSong()?.id ?: return@collect
            if (current in liked && current !in before) {
                observer.feedback(FeedbackKind.LIKED)
                // Tunes the Infinity Mix only when this play is one of its own picks: by its tag, or (an
                // untagged song, as the one playing when a mix was resumed) while the live mix served it.
                observer.currentSong()?.let { infinity.feedback(it, liked = true, origin = observer.currentOrigin()) }
            }
            if (current !in liked && current in before) observer.feedback(FeedbackKind.UNLIKED)
        }
    }

    // One change at a time to what the listener ruled out, per song (a few songs may share a lock). Never
    // held while waiting for the Infinity Mix, so a slow refill holds up no other tap.
    private val markLocks = List(16) { Mutex() }

    private suspend fun <T> changingMark(
        key: TrackKey,
        block: suspend () -> T,
    ): T = markLocks[key.value.hashCode().and(Int.MAX_VALUE) % markLocks.size].withLock { block() }

    // The tap that made each song's mark, while nothing newer was said about the song; and the last tap
    // whose pass on the Infinity Mix stands, by song id. An Undo takes back only what is still its own.
    private val ownersLock = Mutex()
    private val markOwners = HashMap<TrackKey, FeedbackReceipt>()
    private val passOwners = HashMap<String, FeedbackReceipt>()

    private suspend fun forgetMarkOwner(key: TrackKey) = ownersLock.withLock { markOwners.remove(key) }

    /** Marks [song]; false when that could not be saved, and then the mark is not kept in memory either. */
    private suspend fun saveMark(track: TrackMeta): Boolean {
        var saved = false
        try {
            taste.lessLikeThis(LessLikeThis.Track(track.key, track.artistKey))
            saved = saveTasteState()
        } finally {
            if (!saved) withContext(NonCancellable) { taste.updateControls { it.undo(Hidden.Track(track.key, track.artistKey)) } }
        }
        return saved
    }

    /**
     * "Less like this" on a song: applied to the taste engine at once, saved, and recorded on its play
     * event. A mark that can't be saved is not kept, and the receipt says so.
     */
    suspend fun lessLikeThis(song: SongItem): FeedbackReceipt {
        // Restoring the saved controls replaces them, so a change made before that would be lost.
        tasteRestored.await()
        // Read first, while the song is still on. The playing song's own origin; another song is judged by
        // the live mix's picks alone.
        val origin = if (observer.currentSong()?.id == song.id) observer.currentOrigin() else null
        val meta = song.toTrackMeta()
        val receipt =
            changingMark(meta.key) {
                if (meta.key in taste.listenerControls.lessLikeThisTracks) return@changingMark FeedbackReceipt(song, FeedbackResult.ALREADY_APPLIED)
                if (!saveMark(meta)) return@changingMark FeedbackReceipt(song, FeedbackResult.FAILED)
                rememberHidden(songEntry(song))
                FeedbackReceipt(song, FeedbackResult.APPLIED).also { ownersLock.withLock { markOwners[meta.key] = it } }
            }
        if (receipt.result == FeedbackResult.FAILED) return receipt
        // Only now: a marked play makes the mark again when it is stored, saved or not.
        observer.feedbackIfPlaying(song.id, FeedbackKind.LESS_LIKE_THIS)
        publishHidden()
        // The Infinity Mix's pass waits for the mix's lock, which a refill holds across network calls
        // for up to its budget, so it runs in the background and Shell's skip never waits on it.
        // [undoLessLikeThis] waits for it, so an Undo never overtakes the pass it takes back.
        receipt.pass =
            queuePass(song.id) {
                infinity.feedback(song, liked = false, origin = origin)
                ownersLock.withLock { passOwners[song.id] = receipt }
            }
        refreshHome()
        return receipt
    }

    /** Runs [work] on the Infinity Mix in the background, after what is already waiting for [songId]. */
    private suspend fun queuePass(
        songId: String,
        work: suspend () -> Unit,
    ): Job =
        passLock.withLock {
            val before = pendingPasses[songId]
            lateinit var pass: Job
            pass =
                turtleScope.scope.launch {
                    try {
                        before?.join()
                        work()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        TurtleLog.error("infinity: could not apply a pass", e)
                    } finally {
                        withContext(NonCancellable) { passLock.withLock { if (pendingPasses[songId] === pass) pendingPasses.remove(songId) } }
                    }
                }
            pendingPasses[songId] = pass
            pass
        }

    /**
     * Takes back what the [lessLikeThis] that gave [receipt] changed and nothing newer: its pass on the
     * Infinity Mix, unless a later tap passed the song again, and its mark, unless the listener has said
     * something about the song since: then ALREADY_APPLIED.
     */
    suspend fun undoLessLikeThis(receipt: FeedbackReceipt): FeedbackResult {
        val song = receipt.song
        // Waits for its own pass, which would otherwise land after this.
        receipt.pass?.join()
        if (receipt.pass != null) {
            queuePass(song.id) {
                val own = ownersLock.withLock { (passOwners[song.id] === receipt).also { if (it) passOwners.remove(song.id) } }
                if (own) infinity.undoPass(song)
            }.join()
        }
        val key = song.toTrackMeta().key
        return changingMark(key) {
            when {
                ownersLock.withLock { markOwners[key] } !== receipt -> FeedbackResult.ALREADY_APPLIED
                takeBackHidden(songEntry(song)) -> FeedbackResult.APPLIED.also { forgetMarkOwner(key) }
                else -> FeedbackResult.FAILED
            }
        }
    }

    /** Waits for the Infinity Mix's pass on [songId] that [lessLikeThis] left running, if any. */
    internal suspend fun awaitPendingPass(songId: String) {
        passLock.withLock { pendingPasses[songId] }?.join()
    }

    /**
     * "Not interested" on a Home item: a song is ruled out through a stored feedback event (its play is
     * not marked and it keeps playing), an artist is muted, a Turtle mix is dismissed (a no-op once the
     * mix has left Home). Turtle never writes YouTube dislikes.
     */
    suspend fun notInterested(target: NotInterested) {
        tasteRestored.await()
        val entry =
            when (target) {
                is NotInterested.Song -> {
                    val feedback = TrackFeedback(track = target.song.toTrackMeta(), kind = TrackFeedbackKind.NOT_INTERESTED, atMs = nowMs())
                    changingMark(feedback.track.key) {
                        val id = store.appendFeedback(feedback)
                        taste.onFeedback(feedback.copy(id = id))
                        // Said again on purpose: an older tap's Undo leaves it.
                        forgetMarkOwner(feedback.track.key)
                    }
                    songEntry(target.song)
                }

                is NotInterested.Artist -> {
                    // Songs carry the raw artist name, so the mute is keyed on it; the alias is only the title.
                    val artist = ArtistKey.of(target.artist.title)
                    taste.updateControls { it.copy(mutedArtists = it.mutedArtists + artist) }
                    HiddenEntry(HiddenKind.ARTIST, artist.value, target.title, thumbnail = target.artist.thumbnail)
                }

                is NotInterested.Mix -> {
                    val shelf = home.engineShelf(target.homeKey) ?: return
                    taste.lessLikeThis(shelf.lessLikeThis)
                    HiddenEntry(HiddenKind.MIX, shelf.reason.key, target.title)
                }
            }
        saveTasteState()
        rememberHidden(entry)
        publishHidden()
        refreshHome()
    }

    /** "Show again" on the Hidden page: takes the entry back, play-level marks included. */
    suspend fun undoHidden(entry: HiddenEntry) {
        if (entry.kind != HiddenKind.SONG) {
            takeBackHidden(entry)
            return
        }
        val key = TrackKey(entry.key)
        changingMark(key) {
            takeBackHidden(entry)
            forgetMarkOwner(key)
        }
    }

    /** [undoHidden], under the song's [changingMark] for a song. False when it could not be saved. */
    private suspend fun takeBackHidden(entry: HiddenEntry): Boolean {
        tasteRestored.await()
        when (entry.kind) {
            HiddenKind.SONG -> {
                val key = TrackKey(entry.key)
                val cached = if (key.scheme == TrackKey.YOUTUBE) cache.get(key.id) else null
                // The track's own artist, so the undo takes back the artist's mark too (a record may lack it).
                val track =
                    cached?.toTrackMeta()
                        ?: taste.profile().track(key)?.meta
                        ?: TrackMeta(key, entry.title, listOfNotNull(entry.artist))
                val feedback = TrackFeedback(track = track, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = nowMs())
                val id = store.appendFeedback(feedback)
                taste.onFeedback(feedback.copy(id = id))
            }

            HiddenKind.ARTIST -> {
                taste.updateControls { it.undo(Hidden.Artist(ArtistKey(entry.key))) }
            }

            HiddenKind.MIX -> {
                taste.updateControls { it.undo(Hidden.Shelf(entry.key)) }
            }

            HiddenKind.CLUSTER -> {
                clusterAnchorOf(entry.key)?.let { a -> taste.updateControls { it.undo(Hidden.Cluster(a)) } }
            }
        }
        hiddenLock.withLock { hiddenRecords = hiddenRecords.filterNot { it.kind == entry.kind && it.key == entry.key } }
        val saved = saveTasteState()
        saveHiddenRecords()
        publishHidden()
        refreshHome()
        // Daily Mixes are kept for the day: the cluster's mix comes back only with a rebuild.
        if (entry.kind == HiddenKind.CLUSTER) {
            turtleScope.scope.launch {
                home.rebuild()
                loadTasteClusters()
            }
        }
        return saved
    }

    // The clusters the Your taste page last showed, by key, so a steer acts on what the listener saw.
    private val steerLock = Mutex()

    @Volatile
    private var shownClusters: Map<String, TasteCluster> = emptyMap()

    /** Reads the learned taste clusters for the Your taste page into [tasteClustersState]. */
    suspend fun loadTasteClusters() {
        try {
            tasteRestored.await()
            val profile = taste.profile()
            val (state, byKey) =
                tasteClustersOf(
                    profile,
                    taste.listenerControls,
                    taste.coldStartPlays,
                    artistName = { taste.displayName(it) ?: it.value },
                    sample = { key ->
                        profile.track(key)?.meta?.let { meta ->
                            val id = meta.youtubeId ?: key.id.takeIf { key.scheme == TrackKey.YOUTUBE }
                            TasteSample(id, meta.title, meta.primaryArtist.ifBlank { null }, id?.let { cache.get(it)?.thumbnail })
                        }
                    },
                )
            shownClusters = byKey
            tasteClustersState.value = state
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not read the taste clusters", e)
            tasteClustersState.value = TasteClustersState(TasteClustersStatus.UNAVAILABLE)
        }
    }

    /**
     * More of this, Less of this, or neither on a shown cluster ([TasteClusterUi.key]). Saved at once;
     * a Less is listed on the Hidden page; Made for you is rebuilt before this returns, so the change
     * shows when the listener looks. False when the cluster is no longer shown.
     */
    suspend fun steerCluster(
        key: String,
        to: ClusterSteer,
    ): Boolean =
        steerLock.withLock {
            tasteRestored.await()
            val cluster = shownClusters[key] ?: return@withLock false
            taste.steerCluster(cluster, to)
            if (to == ClusterSteer.LESS) {
                val label = cluster.topArtists.take(3).map { taste.displayName(it) ?: it.value }.joinToString(", ")
                rememberHidden(HiddenEntry(HiddenKind.CLUSTER, ClusterAnchor.of(cluster.centroid).hiddenKey(), label))
            }
            // Drops the record of an anchor the steer removed.
            publishHidden()
            withContext(NonCancellable) { home.rebuild() }
            saveTasteState()
            loadTasteClusters()
            turtleScope.scope.launch { homeRows.onControlsChanged() }
            true
        }

    /**
     * Takes back [lessLikeThis] on [song]: the Infinity Mix's pass, and with [mark] (false when the song
     * was marked before) the track and artist marks and the Hidden-list record, as "Show again" does.
     */
    suspend fun undoLessLikeThis(song: SongItem, mark: Boolean = true) {
        // The pass may still be waiting for the mix's lock: take it back only once it has landed.
        awaitPendingPass(song.id)
        infinity.undoPass(song)
        if (mark) undoHidden(songEntry(song))
    }

    /**
     * Why each of [songIds], played from Turtle's Home row [row] in occurrence [gen], is in that mix: the
     * engine's own item reason, with the name it needs. A song whose reason describes only the whole mix,
     * or whose name is unknown, gets none. In the background; never throws.
     */
    fun explainHome(
        gen: Long,
        row: String,
        songIds: List<String>,
    ) {
        val whys = songWhys ?: return
        turtleScope.scope.launch {
            try {
                val shelf = home.engineShelf(row) ?: return@launch
                whys.put(gen, homeWhys(shelf, songIds, taste, nowMs()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("home: could not say why a mix's songs were queued", e)
            }
        }
    }

    /**
     * "Not for this reason" on a song Turtle added: [reason] stops producing songs (Smart Shuffle seeds,
     * the engine's generators, the day's mixes) and the Hidden page lists it as [title], where "Show
     * again" takes it back. False when it was already dismissed, so an Undo leaves that one alone.
     */
    suspend fun notForReason(
        reason: Reason,
        title: String,
    ): Boolean {
        tasteRestored.await()
        // The saved Hidden records too, so restoring them never drops this one's title.
        hiddenRestored.await()
        if (reason.key in taste.listenerControls.suppressedReasons) return false
        taste.lessLikeThis(LessLikeThis.ForReason(reason))
        saveTasteState()
        rememberHidden(HiddenEntry(HiddenKind.MIX, reason.key, title))
        publishHidden()
        refreshHome()
        // Home's mixes drop the reason's songs when they are published again: publish them now.
        turtleScope.scope.launch { home.refresh() }
        return true
    }

    /** Undo for [notForReason]: "Show again" on its Hidden entry. */
    suspend fun undoNotForReason(reason: Reason) {
        undoHidden(HiddenEntry(HiddenKind.MIX, reason.key, ""))
        turtleScope.scope.launch { home.refresh() }
    }

    /** Home follows the listener's new controls in the background: callers (the player's skip) must not wait on it. */
    private fun refreshHome() {
        turtleScope.scope.launch { homeRows.onControlsChanged() }
    }

    private fun songEntry(song: SongItem) =
        HiddenEntry(HiddenKind.SONG, song.toTrackMeta().key.value, song.title, song.artists.firstOrNull()?.name, song.thumbnail)

    private suspend fun rememberHidden(entry: HiddenEntry) {
        hiddenLock.withLock { hiddenRecords = hiddenRecords.filterNot { it.kind == entry.kind && it.key == entry.key } + entry }
        saveHiddenRecords()
    }

    private suspend fun saveHiddenRecords() {
        // Written under the lock it is read under: two changes saved at once never land older-last.
        hiddenLock.withLock {
            val text = HiddenRecords.encode(hiddenRecords)
            runCatching { store.setPref(PREF_HIDDEN, text) }
                .onFailure { if (it is CancellationException) throw it else TurtleLog.error("could not save the hidden list", it) }
        }
    }

    private suspend fun restoreHidden() {
        try {
            val saved = HiddenRecords.decode(store.pref(PREF_HIDDEN))
            hiddenLock.withLock { hiddenRecords = saved }
            publishHidden()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not restore the hidden list", e)
        }
    }

    /**
     * Publishes what the listener hid in Turtle (never upstream's block list, which keeps its own pages):
     * the Hidden page's rows, titled from the saved records or the engine, and what Home filters out.
     */
    private suspend fun publishHidden() {
        try {
            // One at a time: each reads the controls when it starts, so the last to publish is the newest.
            publishLock.withLock { publishHiddenNow() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("could not publish the hidden list", e)
        }
    }

    private suspend fun publishHiddenNow() {
        // Records first: a record is added only after its control, so every record read here has its
        // control in [controls], and one added meanwhile is never pruned as stale.
        val records = hiddenLock.withLock { hiddenRecords }
        val controls = taste.listenerControls
        val entries =
            controls.hidden().map { h ->
                when (h) {
                    is Hidden.Track -> {
                        records.find(HiddenKind.SONG, h.track.value)
                            ?: HiddenEntry(HiddenKind.SONG, h.track.value, taste.displayName(h.track) ?: h.track.value)
                    }

                    is Hidden.Artist -> {
                        records.find(HiddenKind.ARTIST, h.artist.value)
                            ?: HiddenEntry(HiddenKind.ARTIST, h.artist.value, taste.displayName(h.artist) ?: h.artist.value)
                    }

                    is Hidden.Shelf -> {
                        records.find(HiddenKind.MIX, h.reasonKey) ?: HiddenEntry(HiddenKind.MIX, h.reasonKey, h.reasonKey)
                    }

                    is Hidden.Cluster -> {
                        // No title without a record: Shell shows its own then.
                        val key = h.anchor.hiddenKey()
                        records.find(HiddenKind.CLUSTER, key) ?: HiddenEntry(HiddenKind.CLUSTER, key, "")
                    }
                }
            }
        val listed = entries.mapTo(HashSet()) { it.kind to it.key }
        val stale =
            hiddenLock.withLock {
                val kept = hiddenRecords.filter { it !in records || (it.kind to it.key) in listed }
                (kept.size != hiddenRecords.size).also { hiddenRecords = kept }
            }
        if (stale) saveHiddenRecords()
        hiddenEntriesState.value = entries
        val dismissedRows =
            home.shelves.map { it.key }.filterTo(HashSet()) { key ->
                val reason = home.engineShelf(key)?.reason ?: return@filterTo false
                reason.key in controls.suppressedReasons
            }
        hiddenSetState =
            HiddenSet(
                songIds = controls.lessLikeThisTracks.filter { it.scheme == TrackKey.YOUTUBE }.mapTo(HashSet()) { it.id },
                artists = controls.mutedArtists,
                homeShelfKeys = dismissedRows,
            )
    }

    private fun List<HiddenEntry>.find(
        kind: HiddenKind,
        key: String,
    ) = firstOrNull { it.kind == kind && it.key == key }

    /** Discovery dial position: 0 familiar, 0.5 balanced, 1 adventurous. Saved across launches. */
    suspend fun setDiscoveryDial(position: Double) {
        val p = position.coerceIn(0.0, 1.0)
        taste.setDiscoveryDial(DiscoveryDial.fromPosition(p))
        runCatching { store.setPref(PREF_DIAL, p.toString()) }.onFailure { TurtleLog.error("could not save the discovery dial", it) }
    }

    /** Reads the saved taste repair options and counts the older skips, for the settings. */
    suspend fun loadTasteRepair() {
        historyLens.load()
    }

    /** "Repair older skips" on or off: taste, Home and search read history again. */
    suspend fun setRepairOlderSkips(on: Boolean) {
        // The reset's exploration snapshot and the rebuild save the taste state: never before it is restored.
        tasteRestored.await()
        if (historyLens.setRepairOlderSkips(on)) historyReadingChanged()
    }

    /** "Reset taste": plays stored so far stop counting (they are kept, and the reset can be undone). */
    suspend fun resetTaste() {
        tasteRestored.await()
        if (historyLens.reset()) historyReadingChanged()
    }

    /** "Undo reset". */
    suspend fun undoTasteReset() {
        tasteRestored.await()
        if (historyLens.undoReset()) historyReadingChanged()
    }

    /**
     * "Don't learn from this": taste, Home and search read history again without [entry]'s plays (they
     * stay stored and on the listening page). Returns how many stored plays it leaves out; null when it
     * already was left out.
     */
    suspend fun stopLearning(entry: NotLearnedEntry): Int? {
        tasteRestored.await()
        return historyLens.stopLearning(entry)?.also { historyReadingChanged() }
    }

    /** Takes a "Don't learn from this" back. False when [kind] [key] was not left out. */
    suspend fun learnAgain(
        kind: NotLearnedKind,
        key: String,
    ): Boolean {
        tasteRestored.await()
        return historyLens.learnAgain(kind, key).also { if (it) historyReadingChanged() }
    }

    /**
     * Stores a previewed history import (Spotify, ListenBrainz: stage it with the Koin importer, show
     * [StagedImport.preview], then call this on the listener's confirmation), then rebuilds taste,
     * Home and search from it. The write and the rebuild finish even if the caller is canceled, so
     * an import is never stored without the app reading it. Throws [IllegalStateException] when the
     * preview cannot be committed or is stale; stored history is then unchanged.
     */
    suspend fun commitHistoryImport(staged: StagedImport): ImportReport {
        tasteRestored.await()
        return withContext(NonCancellable) {
            // One write at a time: a preview's stale check and its replacement never interleave with another.
            val report = importWrites.withLock { store.commit(staged) }
            TurtleLog.info("history import: stored ${report.plays} plays (${report.distinctTracks} songs)")
            historyReadingChanged()
            report
        }
    }

    /** Removes every imported play from [source] (never this device's own plays) and rebuilds from what is left. */
    suspend fun removeImportedHistory(source: EventSource) {
        require(source != EventSource.LOCAL) { "plays recorded on this device are not an import" }
        tasteRestored.await()
        withContext(NonCancellable) {
            importWrites.withLock { store.replaceSource(source, emptyList()) }
            TurtleLog.info("history import: removed imported plays")
            historyReadingChanged()
        }
    }

    /**
     * "Remove from your listening": deletes every stored play of one song (imports included), as the
     * listening page groups it under [identity], then rebuilds from what is left. [storedKeys] are the
     * stored keys the page grouped there; another key goes only when every name it was stored under
     * is this song, so a key also stored under another song's name is kept. Finishes even if the
     * caller is canceled, as an import does. Returns how many plays were deleted.
     */
    suspend fun forgetSong(
        identity: String,
        storedKeys: Set<String> = emptySet(),
    ): Int {
        tasteRestored.await()
        return withContext(NonCancellable) {
            // Serialized with import commits, so a staged preview never interleaves with the delete.
            val n =
                importWrites.withLock {
                    // First, while Turtle's first play is still stored: the Metrolist import never brings the song back.
                    history.forget(identity, storedKeys)
                    val isSong = { t: TrackMeta -> t.key.value in storedKeys || listeningIdentity(t) == identity }
                    observer.forget(isSong).also { coListening.forgetLast(isSong) }
                }
            TurtleLog.info("listening: removed $n plays of one song")
            // The older-skips count Settings shows.
            runCatching { historyLens.load() }
            historyReadingChanged()
            n
        }
    }

    /**
     * "Clear listening history": deletes every stored play, imports included, and what was learned from
     * them (the co-listening graph, exploration, recent recommendations, kept shelves), then rebuilds.
     * What the listener chose stays: likes, hides, artist picks, the dial and the Infinity Mix's tuning.
     * Returns the count.
     */
    suspend fun clearListeningHistory(): Int {
        tasteRestored.await()
        return withContext(NonCancellable) {
            val n =
                importWrites.withLock {
                    // First: the Metrolist import never brings any of it back.
                    history.clear()
                    // No save of the graph between the delete and the reload, or it would write the old one back.
                    coListening.holdingSaves {
                        observer.clearHistory().also { coListening.reload() }
                    }
                }
            TurtleLog.info("listening: cleared $n plays")
            guarded("end a taste reset") { historyLens.onHistoryCleared() }
            guarded("forget what taste learned") { taste.forgetHistory() }
            guarded("rebuild the co-listening vectors") { withTimeoutOrNull(REBUILD_WAIT_MS) { coListening.rebuildNow() } }
            runCatching { historyLens.load() }
            historyReadingChanged()
            // Fetches from YouTube, so the clear does not wait for it.
            turtleScope.scope.launch { guarded("learn the artist picks again") { artistPicks.relearn() } }
            n
        }
    }

    /**
     * Replaces Turtle's data with a checked backup at [candidate] (see [SqlitePlayEventStore.restoreFrom]),
     * then reads everything kept in it again (taste state, the Hidden list, the dial, Infinity, the
     * co-listening graph, the taste repair options, audiobook positions) and rebuilds taste, Home, search
     * and the listening page from the restored plays. Finishes even if the caller is canceled.
     */
    suspend fun restoreTurtleData(candidate: String): TurtleBackupInfo {
        tasteRestored.await()
        return withContext(NonCancellable) {
            // No import, removal, co-listening save or taste save lands between the file swap and the reload.
            val info =
                importWrites.withLock {
                    coListening.holdingSaves {
                        swapTasteState(store, taste) { store.restoreFrom(candidate) }.also { coListening.reload() }
                    }
                }
            TurtleLog.info("turtle data: restored ${info.plays} plays (schema ${info.schemaVersion})")
            restoreHidden()
            restoreDiscoveryDial(resetWhenUnset = true)
            runCatching { infinity.reload() }
                .onFailure { TurtleLog.error("infinity: could not reload after a restore", it) }
            runCatching { historyLens.load() }
            runCatching { TurtleSpoken.restore(store.pref("ui_spoken_books")) }
            historyReadingChanged()
            info
        }
    }

    private suspend fun guarded(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("listening: could not $what", e)
        }
    }

    /** How taste reads history changed: rebuild the profile now, then Home, Jump back in and search. */
    private suspend fun historyReadingChanged() {
        search.historyChanged()
        // The listening page's kept summaries were read from the old history.
        runCatching { listening?.invalidate() }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("listening: could not invalidate", it) }
        runCatching { taste.refresh() }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("taste: could not rebuild after a history change", it) }
        // Shelves kept for the day or week were built from the old reading.
        taste.refreshShelves()
        saveTasteState()
        turtleScope.scope.launch {
            homeRows.onControlsChanged()
            // Not refresh: a build already running was planned from the history before.
            home.rebuild()
        }
    }

    /** The listener's likes changed and taste was rebuilt: Home follows, its rows re-scored at once. */
    private suspend fun likesChanged(burst: Boolean) {
        // A single like waits for the day's next build, so the day's kept mixes do not reshuffle on every
        // tap; refresh still builds a Made for you that was empty. A burst (sign-in, bulk like) rebuilds it.
        runCatching { if (burst) home.rebuild() else home.refresh() }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("home: could not refresh after likes changed", it) }
        runCatching { homeRows.invalidate() }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("home rows: could not re-score after likes changed", it) }
    }

    /**
     * "Less like this", mutes and the exploration state; without this they were lost at every restart.
     * False when it was not saved: the write failed, or saves are held this run (see [readTasteState]).
     */
    private suspend fun saveTasteState(): Boolean {
        // A play recorded at startup must not save defaults over the state (and the day's shelves) not yet read.
        tasteRestored.await()
        return runCatching { writeTasteState(store, taste) }
            .onFailure { if (it is CancellationException) throw it else TurtleLog.error("could not save taste state", it) }
            .getOrDefault(false)
    }

    /** [resetWhenUnset]: a restored backup without a saved dial goes back to balanced. */
    private suspend fun restoreDiscoveryDial(resetWhenUnset: Boolean = false) {
        val saved = runCatching { store.pref(PREF_DIAL)?.toDoubleOrNull() }.getOrNull() ?: (if (resetWhenUnset) BALANCED_DIAL else return)
        discoveryDialState.value = saved
        taste.setDiscoveryDial(DiscoveryDial.fromPosition(saved))
    }

    /**
     * The Infinity Mix's opening songs: up to two, local favourites first, to play at once while the
     * caller asks the mix for the rest of its first batch. Empty when the mix has nothing yet;
     * callers then fall back to quick picks. With a [seed], the mix starts from it.
     */
    suspend fun infinityMix(seed: InfinitySeed? = null): List<SongItem> =
        try {
            infinity.start(seed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not build a queue", e)
            emptyList()
        }

    /**
     * Typo-tolerant, relevance-ranked library search replacing upstream's SQL `LIKE`. Returns null
     * (keep upstream's query) until our index has finished its first sync.
     */
    suspend fun searchLibrary(query: String, offset: Int): List<SongItem>? {
        val term = query.trim()
        if (term.length < 2) return emptyList()
        if (!librarySync.isReady()) {
            TurtleLog.info("library search: index not ready, upstream query used")
            return null
        }
        val hits = library.read { lexical, _ ->
            lexical.search(LexicalQuery.of(term, asYouType = false), limit = offset + PAGE_SIZE, types = setOf(DocType.TRACK)) {
                LocalSource.LIBRARY in it.sources
            }
        }
        return hits.asSequence()
            .mapNotNull { (it.item as? LocalItem.Track)?.track }
            .filter { LocalSource.LIBRARY in it.sources }
            .drop(offset)
            .take(PAGE_SIZE)
            .mapNotNull { it.meta.youtubeId }
            .toList()
            .mapNotNull { cache.get(it) }
            .also { TurtleLog.info("library search: ${it.size} results from Turtle index") }
    }

    private companion object {
        const val RANK_TIMEOUT_MS = 1_500L
        const val TAG_TIMEOUT_MS = 200L
        const val RESTORE_WAIT_MS = 1_000L

        /** How long clearing listening history waits for the emptied graph's vectors; the loop finishes them anyway. */
        const val REBUILD_WAIT_MS = 5_000L

        /** How long the radio seed lookup may wait on the player's lock before ranking goes seedless. */
        const val SEED_WAIT_MS = 500L

        /** Continuation pages fetched past a page of ruled-out songs, and their total time: the listener waits on them. */
        const val MAX_EXTRA_PAGES = 3
        const val PAGING_DEADLINE_MS = 2_000L
        const val PAGE_SIZE = 200
        const val RESOLVER_WAIT_MS = 30_000L

        /** How long the first fresh shelves wait for startup's history import, by default. */
        const val HISTORY_IMPORT_WAIT_MS = 10_000L

        /** How long typing searches reuse the offline ids; a submitted search always reads them again. */
        const val OFFLINE_IDS_TTL_MS = 5_000L
        const val PREF_DIAL = "discovery_dial"
        const val PREF_HIDDEN = "hidden_items"
        const val BALANCED_DIAL = 0.5

        /** Likes added in one change (sign-in, account sync, bulk like) that rebuild Made for you at once. */
        const val LIKE_BURST = 10
    }
}

/** The saved [TasteEngine.exportState] in our pref table; Home saves it after every shelf build too. */
internal const val PREF_TASTE_STATE = "taste_state"

/** What became of one tap on a feedback control. */
enum class FeedbackResult {
    /** Done and saved. */
    APPLIED,

    /** It already was so; this tap changed nothing. */
    ALREADY_APPLIED,

    /** Turtle's side of the app is not running, so nothing was recorded. */
    UNAVAILABLE,

    /** It could not be saved, and was not kept in memory either. */
    FAILED,
}

/**
 * One "less like this" on [song] and what became of it. Each tap has its own (compared by identity), and
 * its Undo takes back only what that tap changed.
 */
class FeedbackReceipt(
    val song: SongItem,
    val result: FeedbackResult,
) {
    /** The Infinity Mix's pass this tap left running, which its Undo waits for. */
    internal var pass: Job? = null
}

/** A copy of saved taste state that [readTasteState] could not decode, kept before anything saves over it. */
internal const val PREF_TASTE_STATE_UNREADABLE = "taste_state_unreadable"

/** Held from export to write, so an older export (a play's) never lands after a newer one (a build's). */
private val tasteStateWrites = Mutex()

/** Stores whose saved taste state could not be read this run, so nothing saves over it. Guarded by [tasteStateWrites]. */
private val heldTasteStates = HashSet<SqlitePlayEventStore>()

/**
 * Restores [taste]'s saved state at start. A read that fails holds every save of this run, so the
 * stored state survives to the next launch; text that cannot be decoded is kept under
 * [PREF_TASTE_STATE_UNREADABLE] first, and saves resume from defaults.
 */
internal suspend fun readTasteState(
    store: SqlitePlayEventStore,
    taste: TasteEngine,
) {
    // Same lock order as writeTasteState: this lock, then the engine's.
    tasteStateWrites.withLock {
        val saved = try {
            store.pref(PREF_TASTE_STATE)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            heldTasteStates += store
            TurtleLog.error("could not read saved taste state; not saving over it this run", e)
            return@withLock
        }
        if (saved == null || taste.importState(saved)) return@withLock
        try {
            store.setPref(PREF_TASTE_STATE_UNREADABLE, saved)
            TurtleLog.error("saved taste state unreadable; kept a copy under $PREF_TASTE_STATE_UNREADABLE, starting from defaults")
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            heldTasteStates += store
            TurtleLog.error("saved taste state unreadable and could not be copied aside; not saving over it this run", e)
        }
    }
}

/**
 * Runs [swap] (a restore replacing turtle.db), then reads the taste state it brought back into [taste],
 * all under the taste-state lock, so no save of the old state lands between the two. A backup without
 * saved taste state keeps the current one, which the next save writes into the restored file.
 */
internal suspend fun <T> swapTasteState(
    store: SqlitePlayEventStore,
    taste: TasteEngine,
    swap: suspend () -> T,
): T =
    tasteStateWrites.withLock {
        val result = swap()
        heldTasteStates -= store
        val saved =
            try {
                store.pref(PREF_TASTE_STATE)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                TurtleLog.error("could not read the restored taste state", e)
                null
            }
        if (saved != null && !taste.importState(saved)) TurtleLog.error("restored taste state unreadable; kept the current one")
        result
    }

/** Saves [taste]'s state under [PREF_TASTE_STATE]. The runtime saves after every play, Home after every build. */
internal suspend fun writeTasteState(
    store: SqlitePlayEventStore,
    taste: TasteEngine,
): Boolean =
    tasteStateWrites.withLock {
        if (store in heldTasteStates) return@withLock false
        store.setPref(PREF_TASTE_STATE, taste.exportState())
        true
    }

/** The discovery dial as the UI shows it; balanced until our saved value is restored. */
internal val discoveryDialState = kotlinx.coroutines.flow.MutableStateFlow(0.5)
