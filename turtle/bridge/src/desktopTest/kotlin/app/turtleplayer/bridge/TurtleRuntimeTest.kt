package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.PlayEventStore
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.events.listeningIdentity
import app.turtleplayer.events.imports.ExportFile
import app.turtleplayer.events.imports.PlayerHistoryImporter
import app.turtleplayer.events.imports.SpotifyHistoryImporter
import app.turtleplayer.taste.CatalogWithObserved
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.CoListeningGraph
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.RecommendationSource
import app.turtleplayer.taste.Served
import app.turtleplayer.taste.ShelfKind
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteConfig
import app.turtleplayer.taste.TasteEngine
import app.turtleplayer.taste.steer
import com.metrolist.shared.api.searchSummaryOverride
import androidx.sqlite.execSQL
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDatabaseBuilder
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.RadioQueueChip
import com.metrolist.shared.model.RadioQueuePage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.viewmodels.libraryContentSearchOverride
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Boots our Koin module on a real (temporary) upstream database, the way the desktop app does, and
 * drives the hook entry points. Guards against a wiring mistake silently disabling Turtle features,
 * since every hook falls back to upstream behavior when our runtime is missing.
 */
class TurtleRuntimeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir = Files.createTempDirectory("turtle-runtime-test").toFile()

    // Every test here starts the runtime itself, after it has put what it needs into the databases.
    @BeforeTest
    fun startByHand() {
        turtleAutoStart = false
    }

    @AfterTest
    fun tearDown() {
        turtleAutoStart = true
        scope.cancel()
        // The runtime's own work outlives Koin otherwise, and would keep running into the next test.
        GlobalContext
            .getOrNull()
            ?.getOrNull<TurtleScope>()
            ?.scope
            ?.cancel()
        libraryContentSearchOverride = null
        searchSummaryOverride = null
        stopKoin()
        dir.deleteRecursively()
    }

    private fun song(id: String, title: String, artist: String) =
        SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 200)

    /**
     * Our database in a temporary file, never the listener's real one: the runtime, co-listening and
     * the session checkpoint open [SqlitePlayEventStore] directly, so overriding [PlayEventStore] is not enough.
     */
    private suspend fun turtleDb(): SqlitePlayEventStore =
        SqlitePlayEventStore(JdbcSQLiteDriver(), File(dir, "turtle.db").absolutePath).also {
            // TurtleDefaults' keys, marked applied so a fresh database does not write the real desktop settings file.
            it.setPref("default_keep_playing_on_task_clear_v1", "applied")
            it.setPref("default_lyrics_paxsenix_off_v1", "applied")
        }

    private fun upstreamDb(): Module = module { single<MusicDatabase> { getDatabaseBuilder(File(dir, "metrolist.db")).build() } }

    private fun testStore(db: SqlitePlayEventStore): Module = module { single<SqlitePlayEventStore> { db } }

    /** Radio continuations asked for: no test reaches YouTube, and one that pages without a fake fails. */
    private val noNetwork: suspend (String) -> RadioQueuePage = { throw AssertionError("radio paged to $it without a fake") }

    /**
     * The runtime as Koin builds it, with the radio ranking budget [rankTimeoutMs], upstream's content
     * settings [blocked] (none, so the developer's own settings never leak in) and next radio pages [continueRadio].
     */
    private fun runtimeWith(
        rankTimeoutMs: Long,
        blocked: (SongItem) -> Boolean = { false },
        continueRadio: suspend (String) -> RadioQueuePage = noNetwork,
        historyImportWaitMs: Long = 10_000,
    ): Module =
        module {
            single {
                TurtleRuntime(
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    get(),
                    rankTimeoutMs = rankTimeoutMs,
                    blocked = blocked,
                    continueRadio = continueRadio,
                    listening = get(),
                    historyImportWaitMs = historyImportWaitMs,
                    songWhys = get(),
                )
            }
        }

    /** A generous budget, so a slow cold start cannot turn a ranking test into a timeout test. */
    private suspend fun bootTurtle(
        rankTimeoutMs: Long = 30_000,
        blocked: (SongItem) -> Boolean = { false },
        continueRadio: suspend (String) -> RadioQueuePage = noNetwork,
    ): Koin {
        val db = turtleDb()
        return startKoin { modules(listOf(upstreamDb(), turtleModule, testStore(db), runtimeWith(rankTimeoutMs, blocked, continueRadio))) }.koin
    }

    /** An app restart: the running runtime stops, a new one starts on the same databases with an empty song cache. */
    private suspend fun restartTurtle(rankTimeoutMs: Long = 30_000): Koin {
        GlobalContext.getOrNull()?.getOrNull<TurtleScope>()?.scope?.cancel()
        stopKoin()
        hiddenEntriesState.value = emptyList()
        return bootTurtle(rankTimeoutMs).also { koin ->
            // Started by the first hook call in the app; here at once, and waited for until the Hidden list is back.
            koin.get<TurtleRuntime>().start()
            withTimeout(30_000) { while (hiddenEntriesState.value.isEmpty()) delay(20) }
        }
    }

    /** A radio page with no chips. */
    private fun page(
        vararg songs: SongItem,
        continuation: String? = null,
        chips: List<RadioQueueChip> = emptyList(),
    ) = RadioQueuePage(songs = songs.toList(), chips = chips, continuation = continuation)

    private fun RadioQueuePage.ids() = songs.map { it.id }

    private suspend fun awaitPlaying(
        koin: Koin,
        id: String,
    ) = withTimeout(30_000) { while (koin.get<PlayerObserver>().currentSong()?.id != id) delay(20) }

    @Test
    fun runtimeWiresLibrarySearchAndRadioRanking() = runBlocking {
        // Desktop builds its player before startKoin runs; the hook must still attach.
        val current = MutableStateFlow<SongItem?>(null)
        TurtleBridge.observePlayer(scope, current, MutableStateFlow(true), MutableSharedFlow<Long>())

        val db = turtleDb()
        // startKoin publishes the global context before its modules finish loading: Koin "exists"
        // while our definitions are still missing. Reproduce that window explicitly.
        val koin = startKoin { modules(upstreamDb()) }.koin
        delay(500)
        loadKoinModules(listOf(turtleModule, testStore(db)))
        val dao = koin.get<MusicDatabase>().dao()
        val added = LocalDateTime(2026, 11, 1, 12, 0)
        dao.insert(SongEntity(id = "v1", title = "Bohemian Rhapsody", customArtist = "Queen", duration = 354, inLibrary = added))
        dao.insert(SongEntity(id = "v2", title = "Under Pressure", customArtist = "Queen", duration = 248, inLibrary = added))
        dao.insert(SongEntity(id = "v3", title = "Bohemian Like You", customArtist = "The Dandy Warhols", duration = 211))

        current.value = song("v1", "Bohemian Rhapsody", "Queen")

        // Library search: typo-tolerant, library songs only (v3 was only played, never added).
        val results = withTimeout(30_000) {
            while (libraryContentSearchOverride == null) delay(50)
            val search = assertNotNull(libraryContentSearchOverride)
            var r: List<SongItem>? = null
            while (r == null) {
                r = search("bohemain", 0)
                if (r == null) delay(100)
            }
            r
        }
        assertEquals(listOf("v1"), results.map { it.id })

        // The player hook attached once Koin came up: a played song lands in the event log.
        val store = koin.get<PlayEventStore>()
        current.value = song("v2", "Under Pressure", "Queen")
        withTimeout(10_000) { while (store.count() == 0L) delay(50) }
        assertEquals("yt:v1", store.since(0).first().trackKey.value)

        // Radio: same songs back, reordered at most, none invented or lost.
        val page = RadioQueuePage(
            songs = listOf(song("r1", "Song One", "Artist A"), song("r2", "Song Two", "Artist B"), song("r3", "Song Three", "Artist C")),
            chips = emptyList(),
            continuation = "next",
        )
        val ranked = TurtleBridge.rankRadio(page)
        assertEquals(page.songs.map { it.id }.toSet(), ranked.songs.map { it.id }.toSet())
        assertEquals("next", ranked.continuation)
        assertTrue(ranked.songs.size == 3)
    }

    @Test
    fun stationStartedOnAnotherSongIsSeededByThatSong() =
        runBlocking {
            val current = MutableStateFlow<SongItem?>(null)
            TurtleBridge.observePlayer(scope, current, MutableStateFlow(true), MutableSharedFlow<Long>())
            val koin = bootTurtle()
            // A still plays while the station on B loads its first page; B is a song the app has shown before.
            val a = song("a1", "Playing Before", "Old Artist")
            val b = song("b1", "Station Song", "Station Artist")
            current.value = a
            awaitPlaying(koin, a.id)
            koin.get<SongCache>().putAll(listOf(b))

            val page =
                RadioQueuePage(
                    songs = listOf(song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y"), song("z1", "Three", "Artist Z")),
                    chips = emptyList(),
                    continuation = "next",
                )
            val ranked = TurtleBridge.rankRadio(page, seedId = b.id)

            assertEquals(page.songs.map { it.id }.toSet(), ranked.songs.map { it.id }.toSet())
            val edges = koin.get<CoListeningGraph>().export().edges
            val stationArtist = b.toTrackMeta().artistKey
            val playingArtist = a.toTrackMeta().artistKey
            assertTrue(edges.isNotEmpty() && edges.all { it.a == stationArtist || it.b == stationArtist }, "edges: $edges")
            assertFalse(edges.any { it.a == playingArtist || it.b == playingArtist }, "edges: $edges")
        }

    @Test
    fun aRadioPageOutlivedByANewOccurrenceLabelsNothing() =
        runBlocking {
            val current = MutableStateFlow<SongItem?>(null)
            TurtleBridge.observePlayer(scope, current, MutableStateFlow(true), MutableSharedFlow<Long>())
            val koin = bootTurtle()
            val observer = koin.get<PlayerObserver>()
            val page = page(song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y"), song("z1", "Three", "Artist Z"))
            TurtleBridge.rankRadio(page)
            // Control: a ranked song played in the same occurrence carries the radio's tag.
            current.value = page.songs[0]
            awaitPlaying(koin, "x1")
            assertEquals(PlayPlace.RADIO, observer.currentOrigin()?.place)
            // Shell's Start radio (or the Infinity Mix) begins a new occurrence: the old page's tags are gone.
            TurtleBridge.beginOccurrence()
            current.value = page.songs[1]
            awaitPlaying(koin, "y1")
            assertNull(observer.currentOrigin())
        }

    @Test
    fun unknownStationRanksWithoutDroppingTheFirstCandidate() =
        runBlocking {
            // A cold observer: attached, nothing playing.
            val current = MutableStateFlow<SongItem?>(null)
            TurtleBridge.observePlayer(scope, current, MutableStateFlow(true), MutableSharedFlow<Long>())
            val koin = bootTurtle()

            val first = song("x1", "One", "Artist X")
            val page =
                RadioQueuePage(
                    songs = listOf(first, song("y1", "Two", "Artist Y"), song("z1", "Three", "Artist Z")),
                    chips = emptyList(),
                    continuation = "next",
                )
            val ranked = TurtleBridge.rankRadio(page, seedId = null)

            assertEquals(page.songs.map { it.id }.toSet(), ranked.songs.map { it.id }.toSet())
            // An unknown seed teaches the co-listening graph nothing.
            val learned = koin.get<CoListeningGraph>().export().edges
            assertTrue(learned.isEmpty())

            // The first candidate came back from the ranked path, not a fallback: its play says so.
            current.value = first
            awaitPlaying(koin, first.id)
            current.value = song("w1", "Next", "Artist W")
            val store = koin.get<PlayEventStore>()
            val played =
                withTimeout(30_000) {
                    var event = store.since(0).firstOrNull { it.trackKey == first.toTrackMeta().key }
                    while (event == null) {
                        delay(20)
                        event = store.since(0).firstOrNull { it.trackKey == first.toTrackMeta().key }
                    }
                    event
                }
            assertEquals(Served.RANKED, SurfaceTag.parse(played.surfaceDetail)?.served)
        }

    @Test
    fun unrankedPagesStillLeaveOutNotInterestedSongs() =
        runBlocking {
            // A zero budget always takes the timeout path. The station ends after the page "next" leads to.
            val asked = mutableListOf<String>()
            val koin =
                bootTurtle(rankTimeoutMs = 0, continueRadio = {
                    asked += it
                    page()
                })
            val hidden = song("h1", "Hidden", "Artist H")
            TurtleBridge.notInterested(NotInterested.Song(hidden))
            assertTrue(hidden.toTrackMeta().key in koin.get<TasteEngine>().controls.lessLikeThisTracks)
            val chips = listOf(RadioQueueChip(id = "c1", title = "Chill", playlistId = "RDc1", params = null, isSelected = false))

            // Nothing left on the page: it pages on, finds the station's end, and keeps the chips.
            val single = TurtleBridge.rankRadio(RadioQueuePage(songs = listOf(hidden), chips = chips, continuation = "next"), seedId = "s1")
            assertEquals(emptyList(), single.songs)
            assertEquals(listOf("next"), asked)
            assertEquals(null, single.continuation)
            assertEquals(chips, single.chips)

            val page =
                RadioQueuePage(
                    songs = listOf(hidden, song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y")),
                    chips = chips,
                    continuation = "more",
                )
            val timedOut = TurtleBridge.rankRadio(page, seedId = "s1")
            assertEquals(listOf("x1", "y1"), timedOut.songs.map { it.id })
            assertEquals("more", timedOut.continuation)
            assertEquals(chips, timedOut.chips)
        }

    @Test
    fun undoLessLikeThisLiftsTheMarkAndTheHiddenEntry() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val s = song("n1", "Never Again", "Artist N")
            val meta = s.toTrackMeta()
            fun isHidden() = TurtleBridge.hidden.value.any { it.kind == HiddenKind.SONG && it.key == meta.key.value }

            val receipt = TurtleBridge.lessLikeThis(s)
            assertEquals(FeedbackResult.APPLIED, receipt.result)
            val taste = koin.get<TasteEngine>()
            assertTrue(meta.key in taste.controls.lessLikeThisTracks)
            assertTrue(meta.artistKey in taste.controls.lessLikeThisArtists)
            // The Hidden list is published in the background.
            withTimeout(30_000) { while (!isHidden()) delay(20) }

            // "Never play" → Undo: the mark and the artist's mark go, and the song leaves the Hidden list.
            assertEquals(FeedbackResult.APPLIED, TurtleBridge.undoLessLikeThis(receipt))
            assertFalse(meta.key in taste.controls.lessLikeThisTracks)
            assertFalse(meta.artistKey in taste.controls.lessLikeThisArtists)
            withTimeout(30_000) { while (isHidden()) delay(20) }
        }

    @Test
    fun yourTasteNamesThinHistoryAndALessCornerCanBeShownAgain() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()

            // A fresh profile has no corners yet, and the page says how far it has to go.
            TurtleBridge.loadTasteClusters()
            val state = TurtleBridge.tasteClusters.value
            assertEquals(TasteClustersStatus.FEW_PLAYS, state.status)
            assertEquals(0, state.finishedPlays)
            assertEquals(TasteConfig().coldStartPlays, state.playsNeeded)
            assertFalse(TurtleBridge.steerCluster("0:nobody", ClusterSteer.LESS), "a corner the page never showed was steered")

            // A corner marked Less of this is listed on the Hidden page, and Show again takes it back.
            val taste = koin.get<TasteEngine>()
            taste.updateControls { it.steer(FloatArray(64) { i -> if (i == 3) 1f else 0f }, ClusterSteer.LESS) }
            val anchor = taste.listenerControls.mutedClusters.single()
            // Show again on something not hidden changes nothing, but publishes the list.
            TurtleBridge.undoHidden(HiddenEntry(HiddenKind.MIX, "mix:nobody", "Nobody Mix"))
            val listed = TurtleBridge.hidden.value.single { it.kind == HiddenKind.CLUSTER }
            assertEquals(anchor.hiddenKey(), listed.key)
            TurtleBridge.undoHidden(listed)
            assertTrue(taste.listenerControls.mutedClusters.isEmpty())
            assertTrue(TurtleBridge.hidden.value.none { it.kind == HiddenKind.CLUSTER })
        }

    @Test
    fun undoOfARepeatMarkKeepsTheEarlierOne() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val s = song("n2", "Not For Me", "Artist M")
            val meta = s.toTrackMeta()
            val taste = koin.get<TasteEngine>()
            assertFalse(TurtleBridge.isMarked(s))

            // "Not interested" on Home first, published to the Hidden list.
            TurtleBridge.notInterested(NotInterested.Song(s))
            withTimeout(30_000) { while (!TurtleBridge.isMarked(s)) delay(20) }

            // Later "Never play" on the same song, then Undo, as Shell's More menu does it.
            val receipt = TurtleBridge.lessLikeThis(s)
            assertEquals(FeedbackResult.ALREADY_APPLIED, receipt.result)
            assertEquals(FeedbackResult.ALREADY_APPLIED, TurtleBridge.undoLessLikeThis(receipt), "there was nothing of its own to take back")
            assertTrue(meta.key in taste.controls.lessLikeThisTracks, "the Home mark was wiped")
            assertTrue(meta.artistKey in taste.controls.lessLikeThisArtists, "the artist's mark was wiped")
            assertTrue(TurtleBridge.isMarked(s), "the song left the Hidden list")
        }

    /** Two taps on one song make one mark; only the tap that made it can take it back. */
    @Test
    fun aSecondTapChangesNothingAndItsUndoLeavesTheFirstMark() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val taste = koin.get<TasteEngine>()
            val s = song("d1", "Twice", "Artist D")
            val meta = s.toTrackMeta()
            val taps = List(2) { scope.async { TurtleBridge.lessLikeThis(s) } }.map { it.await() }
            assertEquals(setOf(FeedbackResult.APPLIED, FeedbackResult.ALREADY_APPLIED), taps.map { it.result }.toSet())
            assertEquals(1, taste.controls.lessLikeThisArtists[meta.artistKey])

            TurtleBridge.undoLessLikeThis(taps.first { it.result == FeedbackResult.ALREADY_APPLIED })
            assertTrue(meta.key in taste.controls.lessLikeThisTracks, "the second tap's Undo took the first tap's mark")
            TurtleBridge.undoLessLikeThis(taps.first { it.result == FeedbackResult.APPLIED })
            assertFalse(meta.key in taste.controls.lessLikeThisTracks)
        }

    /** A late Undo of an old tap must not roll back what the listener said about the song since. */
    @Test
    fun anUndoDoesNotTakeBackANewerMark() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val taste = koin.get<TasteEngine>()
            val s = song("d2", "Changed Mind", "Artist E")
            val key = s.toTrackMeta().key
            val first = TurtleBridge.lessLikeThis(s)
            withTimeout(30_000) { while (!TurtleBridge.isMarked(s)) delay(20) }
            TurtleBridge.undoHidden(TurtleBridge.hidden.value.single { it.key == key.value }) // Show again
            TurtleBridge.notInterested(NotInterested.Song(s)) // then Not interested, on Home
            assertEquals(FeedbackResult.ALREADY_APPLIED, TurtleBridge.undoLessLikeThis(first))
            assertTrue(key in taste.controls.lessLikeThisTracks, "an old Undo took back a newer mark")
        }

    /** A mark that could not be written is reported as failed and not half kept until the next launch. */
    @Test
    fun aMarkThatCannotBeSavedSaysSoAndLeavesNothingBehind() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val taste = koin.get<TasteEngine>()
            val s = song("d3", "Full Disk", "Artist F")
            val meta = s.toTrackMeta()
            TurtleBridge.lessLikeThis(song("d4", "Before", "Artist G")) // the database is up and working
            JdbcSQLiteDriver().open(File(dir, "turtle.db").absolutePath).use {
                it.execSQL("CREATE TRIGGER full_disk BEFORE INSERT ON pref WHEN NEW.key = '$PREF_TASTE_STATE' BEGIN SELECT RAISE(ABORT, 'disk full'); END")
            }
            assertEquals(FeedbackResult.FAILED, TurtleBridge.lessLikeThis(s).result)
            assertFalse(meta.key in taste.controls.lessLikeThisTracks, "a mark that was not saved is still acted on")
            assertFalse(meta.artistKey in taste.controls.lessLikeThisArtists)
            assertFalse(TurtleBridge.isMarked(s))
        }

    @Test
    fun withoutTheRuntimeAMarkIsUnavailable() =
        runBlocking {
            assertEquals(FeedbackResult.UNAVAILABLE, TurtleBridge.lessLikeThis(song("d5", "Nobody Home", "Artist H")).result)
        }

    // The same recording as h1 under another id (the video next to the audio upload).
    private val hidden = song("h1", "Hidden", "Artist H")
    private val hiddenTwin = song("h2", "Hidden", "Artist H")

    @Test
    fun hiddenAlternateUploadStaysOutOnEveryBranch() =
        runBlocking {
            // Timeout path, and a page left with one song.
            bootTurtle(rankTimeoutMs = 0)
            TurtleBridge.notInterested(NotInterested.Song(hidden))
            val timedOut = TurtleBridge.rankRadio(page(hiddenTwin, song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y")))
            assertEquals(listOf("x1", "y1"), timedOut.ids())
            val single = TurtleBridge.rankRadio(page(hiddenTwin, song("x1", "One", "Artist X")))
            assertEquals(listOf("x1"), single.ids())

            // Ranked path, on the same saved state.
            restartTurtle(rankTimeoutMs = 30_000)
            val ranked =
                TurtleBridge.rankRadio(
                    page(
                        hiddenTwin,
                        song("x1", "One", "Artist X"),
                        song("y1", "Two", "Artist Y"),
                        song("z1", "Three", "Artist Z"),
                    ),
                )
            assertEquals(setOf("x1", "y1", "z1"), ranked.ids().toSet())
        }

    @Test
    fun hiddenAlternateUploadStaysOutAfterRestart() =
        runBlocking {
            bootTurtle(rankTimeoutMs = 0)
            TurtleBridge.notInterested(NotInterested.Song(hidden))

            // A new launch: the song cache no longer knows h1; only the saved Hidden record names its recording.
            val koin = restartTurtle(rankTimeoutMs = 0)
            assertEquals(null, koin.get<SongCache>().get(hidden.id))
            val kept = TurtleBridge.rankRadio(page(hiddenTwin, song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y")))
            assertEquals(listOf("x1", "y1"), kept.ids())
        }

    @Test
    fun fallbackDedupesRecordingsAndDropsSeedUpload() =
        runBlocking {
            val koin = bootTurtle(rankTimeoutMs = 0)
            val station = song("s1", "Station Song", "Artist S")
            koin.get<SongCache>().putAll(listOf(station))
            val page =
                page(
                    song("s2", "Station Song", "Artist S"),
                    song("x1", "One", "Artist X"),
                    song("x2", "One", "Artist X"),
                    song("y1", "Two", "Artist Y"),
                    continuation = "more",
                )

            val kept = TurtleBridge.rankRadio(page, seedId = station.id)
            assertEquals(listOf("x1", "y1"), kept.ids(), "one upload per song, none of the station's own song")
            assertEquals("more", kept.continuation)
        }

    @Test
    fun blockedOnlyPageContinuesToTheNextEligiblePage() =
        runBlocking {
            val asked = mutableListOf<String>()
            bootTurtle(rankTimeoutMs = 0, continueRadio = {
                asked += it
                page(song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y"), continuation = "p3")
            })
            TurtleBridge.notInterested(NotInterested.Song(hidden))
            val chips = listOf(RadioQueueChip(id = "c1", title = "Chill", playlistId = "RDc1", params = null, isSelected = false))

            val next = TurtleBridge.rankRadio(page(hidden, hiddenTwin, continuation = "p2", chips = chips))
            assertEquals(listOf("p2"), asked)
            assertEquals(listOf("x1", "y1"), next.ids())
            assertEquals("p3", next.continuation, "the token after the page served, so the station moves on")
            assertEquals(chips, next.chips, "the station's chips stay")
        }

    @Test
    fun allBlockedPagesEndBoundedWithTheLastContinuation() =
        runBlocking {
            val asked = mutableListOf<String>()
            bootTurtle(rankTimeoutMs = 0, continueRadio = { token ->
                asked += token
                page(hidden, continuation = "p${token.removePrefix("p").toInt() + 1}")
            })
            TurtleBridge.notInterested(NotInterested.Song(hidden))

            val ended = TurtleBridge.rankRadio(page(hidden, continuation = "p1"))
            assertEquals(listOf("p1", "p2", "p3"), asked, "at most three extra pages")
            assertEquals(emptyList(), ended.songs)
            assertEquals("p4", ended.continuation, "the next attempt starts after the pages already seen")
        }

    @Test
    fun extraPagesNeverOfferTheStationsOwnSong() =
        runBlocking {
            // The station's song is unknown to the player and the cache (desktop's playFromId), so only its id
            // marks it; the caller took it off the first page, but not off the pages fetched past it.
            bootTurtle(rankTimeoutMs = 0, continueRadio = {
                page(song("st", "Station", "Artist S"), song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y"))
            })
            TurtleBridge.notInterested(NotInterested.Song(hidden))

            val next = TurtleBridge.rankRadio(page(hidden, continuation = "p2"), seedId = "st")
            assertEquals(listOf("x1", "y1"), next.ids())
        }

    @Test
    fun songsOnlyExtraPagesDropVideos() =
        runBlocking {
            val video = song("v1", "Video", "Artist V").copy(musicVideoType = "MUSIC_VIDEO_TYPE_OMV")
            bootTurtle(rankTimeoutMs = 0, continueRadio = { page(video, song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y")) })
            TurtleBridge.notInterested(NotInterested.Song(hidden))

            val songsOnly = TurtleBridge.rankRadio(page(hidden, continuation = "p2"), songsOnly = true)
            assertEquals(listOf("x1", "y1"), songsOnly.ids())
            val any = TurtleBridge.rankRadio(page(hidden, continuation = "p2"))
            assertEquals(listOf("v1", "x1", "y1"), any.ids())
        }

    @Test
    fun upstreamSettingsAppliedAtRankTime() =
        runBlocking {
            // The listener blocked x1 in upstream's settings after the page was fetched.
            bootTurtle(blocked = { it.id == "x1" })
            val ranked =
                TurtleBridge.rankRadio(
                    page(
                        song("x1", "One", "Artist X"),
                        song("y1", "Two", "Artist Y"),
                        song("z1", "Three", "Artist Z"),
                    ),
                )
            assertEquals(setOf("y1", "z1"), ranked.ids().toSet())
        }

    @Test
    fun exclusionFailureStillDropsNotInterested() =
        runBlocking {
            bootTurtle(rankTimeoutMs = 0, blocked = { error("settings unreadable") })
            TurtleBridge.notInterested(NotInterested.Song(hidden))
            val kept = TurtleBridge.rankRadio(page(hidden, song("x1", "One", "Artist X"), song("y1", "Two", "Artist Y")))
            assertEquals(listOf("x1", "y1"), kept.ids())
        }

    @Test
    fun committedHistoryImportReachesTasteAtOnceAndCanBeRemoved() =
        runBlocking {
            val koin = bootTurtle()
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            // Within taste's history window: yesterday.
            val ts = java.time.Instant.ofEpochMilli(System.currentTimeMillis() - 86_400_000L).toString()
            val text =
                """[{"ts":"$ts","ms_played":210000,"master_metadata_track_name":"Blinding Lights",
                "master_metadata_album_artist_name":"The Weeknd","reason_start":"clickrow","reason_end":"trackdone","incognito_mode":false}]"""
            val staged = koin.get<SpotifyHistoryImporter>().stage(listOf(ExportFile("Streaming_History_Audio_2026.json", text)))
            assertTrue(staged.preview.canCommit)
            val taste = koin.get<TasteEngine>()
            val key = TrackKey.fromMeta("The Weeknd", "Blinding Lights")
            assertNull(taste.profile().tracks[key], "staging writes nothing")

            assertTrue(runtime.commitHistoryImport(staged).committed)
            assertNotNull(taste.profile().tracks[key], "taste reads the import without waiting for a play")
            assertEquals(1L, koin.get<SqlitePlayEventStore>().sourceRange(EventSource.SPOTIFY_IMPORT)?.count)

            runtime.removeImportedHistory(EventSource.SPOTIFY_IMPORT)
            assertNull(taste.profile().tracks[key], "removing the import rebuilds taste without it")
            assertNull(koin.get<SqlitePlayEventStore>().sourceRange(EventSource.SPOTIFY_IMPORT))
        }

    /** A finished play of [meta] [daysAgo] days ago, from [source]. */
    private fun finishedPlay(
        meta: TrackMeta,
        daysAgo: Int,
        source: EventSource = EventSource.LOCAL,
    ) = PlayEvent(
        track = meta,
        sessionId = "s$daysAgo",
        position = 0,
        surface = Surface.SEARCH,
        startReason = StartReason.TAPPED,
        endReason = EndReason.COMPLETED,
        startedAtMs = System.currentTimeMillis() - daysAgo * 86_400_000L,
        msPlayed = 180_000,
        durationMs = 200_000,
        source = source,
        labelVersion = if (source == EventSource.LOCAL) PlayEvent.LABEL_VERSION else null,
    )

    /** Every ranked radio song names the station's song, and only a song never played is called new. */
    @Test
    fun radioSongsSayWhichRadioTheyCameFrom() =
        runBlocking {
            songWhysFlow.value = SongWhyMap()
            val koin = bootTurtle()
            koin.get<TurtleRuntime>().start()
            val station = song("b1", "Station Song", "Station Artist")
            koin.get<SongCache>().putAll(listOf(station))
            val heard = song("x1", "One", "Artist X")
            koin.get<SqlitePlayEventStore>().appendAll(listOf(finishedPlay(heard.toTrackMeta(), 1)))
            koin.get<TasteEngine>().refresh()

            val ranked = TurtleBridge.rankRadio(page(heard, song("y1", "Two", "Artist Y"), song("z1", "Three", "Artist Z")), seedId = station.id)

            assertEquals(setOf("x1", "y1", "z1"), ranked.ids().toSet())
            val whys = TurtleBridge.songWhys.value
            for (id in ranked.ids()) {
                val why = assertNotNull(whys[id], "no reason for $id")
                assertEquals(PlayPlace.RADIO, why.place)
                assertEquals(Reason.UpstreamRadio(station.toTrackMeta().key), why.reason)
                assertEquals("Station Song", why.subject)
                assertEquals(Served.RANKED, why.served)
                assertFalse(why.canDismiss)
            }
            assertEquals(false, whys["x1"]?.newToYou, "a song played yesterday called new")
            assertEquals(true, whys["y1"]?.newToYou)
        }

    /** A page kept in upstream's order still says which radio it is from, but never that Turtle ranked it. */
    @Test
    fun slowRadioIsStillLabelledButNotClaimedRanked() =
        runBlocking {
            songWhysFlow.value = SongWhyMap()
            val koin = bootTurtle(rankTimeoutMs = 0)
            val station = song("b2", "Slow Station", "Station Artist")
            koin.get<SongCache>().putAll(listOf(station))

            val kept = TurtleBridge.rankRadio(page(song("x2", "One", "Artist X"), song("y2", "Two", "Artist Y")), seedId = station.id)

            assertEquals(listOf("x2", "y2"), kept.ids())
            for (id in kept.ids()) {
                val why = assertNotNull(TurtleBridge.songWhys.value[id], "no reason for $id")
                assertEquals(Served.TIMEOUT, why.served)
                assertNull(why.newToYou)
                assertEquals("Slow Station", why.subject)
            }
        }

    @Test
    fun notForReasonSuppressesAndUndoes() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val koin = bootTurtle()
            val taste = koin.get<TasteEngine>()
            val reason = Reason.UpstreamRadio(TrackKey.youtube("seed1"))
            fun listed() = TurtleBridge.hidden.value.firstOrNull { it.kind == HiddenKind.MIX && it.key == reason.key }

            assertTrue(TurtleBridge.notForReason(reason, "Added by Turtle · like Seed"))
            assertTrue("upstream:yt:seed1" in taste.controls.suppressedReasons)
            withTimeout(30_000) { while (listed() == null) delay(20) }
            assertEquals("Added by Turtle · like Seed", listed()?.title)
            // Already dismissed: a second tap changes nothing, so its Undo must not take the first back.
            assertFalse(TurtleBridge.notForReason(reason, "Added by Turtle · like Seed"))

            TurtleBridge.undoNotForReason(reason)
            assertFalse(reason.key in taste.controls.suppressedReasons)
            withTimeout(30_000) { while (listed() != null) delay(20) }
        }

    @Test
    fun removeFromYourListeningDropsASongFromTasteAndThePage() =
        runBlocking {
            val koin = bootTurtle()
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            val store = koin.get<SqlitePlayEventStore>()
            val gone = TrackMeta(TrackKey.youtube("gone1"), "Forget Me", listOf("Some Artist"), durationMs = 200_000, youtubeId = "gone1")
            val kept = TrackMeta(TrackKey.youtube("kept1"), "Keep Me", listOf("Other Artist"), durationMs = 200_000, youtubeId = "kept1")
            store.appendAll(listOf(finishedPlay(gone, 1), finishedPlay(gone, 2), finishedPlay(kept, 1)))
            val taste = koin.get<TasteEngine>()
            taste.refresh()
            assertNotNull(taste.profile().tracks[gone.key])
            val listening = koin.get<TurtleListening>()
            val before = assertNotNull(listening.summarize(ListeningWindow.ALL).data)
            assertTrue(before.songs.any { it.entry.track.title == "Forget Me" })

            assertEquals(2, runtime.forgetSong(listeningIdentity(gone)))

            assertNull(taste.profile().tracks[gone.key], "taste is rebuilt without the removed song")
            assertTrue(store.forTrack(gone.key).isEmpty())
            assertEquals(1, store.forTrack(kept.key).size)
            // The page recomputes the period it showed rather than keeping the old summary.
            val after =
                withTimeout(30_000) {
                    var s = listening.state.value
                    while (s.loading || s.data == null || s.data === before) {
                        delay(20)
                        s = listening.state.value
                    }
                    s
                }
            assertTrue(assertNotNull(after.data).songs.none { it.entry.track.title == "Forget Me" })
        }

    @Test
    fun dontLearnFromThisLeavesPlaysOutOfTasteButOnTheListeningPage() =
        runBlocking {
            val koin = bootTurtle()
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            val store = koin.get<SqlitePlayEventStore>()
            val kids = TrackMeta(TrackKey.youtube("kids1"), "Baby Song", listOf("Kids Band"), durationMs = 200_000, youtubeId = "kids1")
            val mine = TrackMeta(TrackKey.youtube("mine1"), "My Song", listOf("My Band"), durationMs = 200_000, youtubeId = "mine1")
            val other = TrackMeta(TrackKey.youtube("other1"), "Other Song", listOf("Other Band"), durationMs = 200_000, youtubeId = "other1")
            val fromKids = SurfaceTag.format(PlayOrigin(PlayPlace.PLAYLIST, row = HistoryLens.playlistRow("PLkids")))
            store.appendAll(
                listOf(
                    finishedPlay(kids, 1).copy(surface = Surface.PLAYLIST, surfaceDetail = fromKids),
                    finishedPlay(kids, 2).copy(surface = Surface.PLAYLIST, surfaceDetail = fromKids),
                    finishedPlay(mine, 1),
                    finishedPlay(other, 1),
                ),
            )
            val taste = koin.get<TasteEngine>()
            taste.refresh()
            assertNotNull(taste.profile().tracks[kids.key])
            assertNotNull(taste.profile().artists[kids.artistKey])

            // The playlist, as its page passes a YouTube browse id.
            assertEquals(2, TurtleBridge.dontLearnFromPlaylist("VLPLkids", "Kids", null))
            assertNull(taste.profile().tracks[kids.key], "taste still learns from the playlist")
            assertNull(taste.profile().artists[kids.artistKey])
            assertNotNull(taste.profile().tracks[other.key])
            // A song, from Now Playing.
            assertEquals(1, TurtleBridge.dontLearnFromSong(song("mine1", "My Song", "My Band")))
            assertNull(taste.profile().tracks[mine.key])
            assertEquals(listOf(NotLearnedKind.SONG, NotLearnedKind.PLAYLIST), TurtleBridge.notLearned.value.map { it.kind })

            // The listening page still counts every play.
            val summary = assertNotNull(koin.get<TurtleListening>().summarize(ListeningWindow.ALL, force = true).data)
            assertEquals(2, summary.songs.single { it.entry.track.title == "Baby Song" }.entry.listens)
            assertEquals(1, summary.songs.single { it.entry.track.title == "My Song" }.entry.listens)

            // Learn again: taste reads them at once.
            assertTrue(TurtleBridge.learnAgain(TurtleBridge.notLearned.value.first { it.kind == NotLearnedKind.PLAYLIST }))
            assertNotNull(taste.profile().tracks[kids.key])
            assertTrue(runtime.learnAgain(NotLearnedKind.SONG, TurtleBridge.learnSongKey(song("mine1", "My Song", "My Band"))))
            assertNotNull(taste.profile().tracks[mine.key])
            assertTrue(TurtleBridge.notLearned.value.isEmpty())
        }

    /** A play in upstream's own history, [daysAgo] days ago (upstream stores UTC wall time). */
    @OptIn(ExperimentalTime::class)
    private suspend fun upstreamPlay(
        koin: Koin,
        id: String,
        title: String,
        artist: String,
        daysAgo: Double,
    ) {
        val dao = koin.get<MusicDatabase>().dao()
        dao.insert(SongEntity(id = id, title = title, customArtist = artist, duration = 200))
        val at = Instant.fromEpochMilliseconds(System.currentTimeMillis() - (daysAgo * 86_400_000L).toLong()).toLocalDateTime(TimeZone.UTC)
        dao.insert(Event(songId = id, timestamp = at, playTime = 180_000, playTimeKnown = true, source = "LOCAL"))
    }

    /** An app restart that waits for startup's Metrolist import, as the first fresh shelves do. */
    private suspend fun restartAfterImport(): Koin {
        GlobalContext.getOrNull()?.getOrNull<TurtleScope>()?.scope?.cancel()
        stopKoin()
        return bootTurtle().also { koin ->
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            runtime.awaitStartupImport()
        }
    }

    @Test
    fun clearListeningHistoryDeletesEveryPlayAndTheMetrolistImportDoesNotBringItBack() =
        runBlocking {
            val koin = bootTurtle()
            val store = koin.get<SqlitePlayEventStore>()
            val local = TrackMeta(TrackKey.youtube("local1"), "Mine", listOf("Some Artist"), durationMs = 200_000, youtubeId = "local1")
            val imported = TrackMeta(TrackKey.fromMeta("Other Artist", "Theirs"), "Theirs", listOf("Other Artist"))
            store.appendAll(listOf(finishedPlay(local, 2), finishedPlay(local, 1)))
            store.replaceSource(EventSource.SPOTIFY_IMPORT, listOf(finishedPlay(imported, 3, EventSource.SPOTIFY_IMPORT)))
            // Upstream's history: a play from before Turtle, and its own copy of a play made in Turtle.
            upstreamPlay(koin, "old1", "Before", "Old Artist", daysAgo = 20.0)
            upstreamPlay(koin, "local1", "Mine", "Some Artist", daysAgo = 1.0)
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            runtime.awaitStartupImport()
            assertEquals(1L, store.sourceRange(EventSource.METROLIST_IMPORT)?.count, "the play from before Turtle came in")
            val taste = koin.get<TasteEngine>()
            taste.refresh()
            assertNotNull(taste.profile().tracks[local.key])

            assertEquals(4, runtime.clearListeningHistory())

            assertEquals(0L, store.count())
            assertNull(taste.profile().tracks[local.key])
            assertNull(taste.profile().tracks[imported.key])
            // The next start runs the import again; none of the cleared history comes back.
            val again = restartAfterImport()
            assertEquals(0L, again.get<SqlitePlayEventStore>().count())
        }

    /** "Recommendations start over from your next play": nothing learned from the deleted plays may survive, in memory or after two restarts. */
    @Test
    fun clearListeningHistoryForgetsWhatWasLearnedFromIt() =
        runBlocking {
            val koin = bootTurtle()
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            runtime.awaitStartupImport()
            val store = koin.get<SqlitePlayEventStore>()
            val taste = koin.get<TasteEngine>()
            val graph = koin.get<CoListeningGraph>()
            val sync = koin.get<CoListeningSync>()
            val mine = TrackMeta(TrackKey.youtube("mine1"), "Mine", listOf("Some Artist"), durationMs = 200_000, youtubeId = "mine1")
            store.appendAll(List(4) { finishedPlay(mine, it + 1) })
            graph.observeRadio(mine, List(5) { TrackMeta(TrackKey.youtube("r$it"), "Radio $it", listOf("Radio Artist $it"), durationMs = 200_000, youtubeId = "r$it") })
            withTimeout(30_000) { sync.rebuildNow() }
            // Hidden, so the clear is also seen to keep what the listener chose.
            val hidden = song("no1", "Never", "Hidden Artist")
            runtime.lessLikeThis(hidden)
            runtime.setDiscoveryDial(0.8)
            runtime.resetTaste()
            taste.setExploration(app.turtleplayer.taste.ExplorationState(40.0, 10.0))
            assertTrue(store.loadCoListening().first.isNotEmpty())

            assertEquals(4, runtime.clearListeningHistory())

            suspend fun assertForgotten(koin: Koin) {
                assertEquals(0L, koin.get<SqlitePlayEventStore>().count())
                val data = koin.get<CoListeningGraph>().export()
                assertTrue(data.edges.isEmpty() && data.tracks.isEmpty(), "the co-listening graph")
                assertEquals(app.turtleplayer.taste.ExplorationState(), koin.get<TasteEngine>().explorationState)
                assertTrue(koin.get<TasteEngine>().recentlyRecommended().isEmpty(), "recent recommendations")
                assertTrue(koin.get<SqlitePlayEventStore>().loadCoListening().first.isEmpty(), "the saved graph")
                assertTrue(hidden.toTrackMeta().key in koin.get<TasteEngine>().controls.lessLikeThisTracks, "a hidden song stays hidden")
            }
            assertForgotten(koin)
            assertFalse(tasteRepairState.value.reset, "no plays are left for a reset to hide")
            withTimeout(30_000) { sync.rebuildNow() }
            assertForgotten(koin)
            repeat(2) { assertForgotten(restartAfterImport()) }
        }

    @Test
    fun removingTheSongOfTurtlesFirstPlayIsNotUndoneAtTheNextStart() =
        runBlocking {
            val koin = bootTurtle()
            val store = koin.get<SqlitePlayEventStore>()
            val first = TrackMeta(TrackKey.youtube("first1"), "Forget Me", listOf("Some Artist"), durationMs = 200_000, youtubeId = "first1")
            val kept = TrackMeta(TrackKey.youtube("kept1"), "Keep Me", listOf("Other Artist"), durationMs = 200_000, youtubeId = "kept1")
            store.appendAll(listOf(finishedPlay(first, 3), finishedPlay(kept, 1)))
            upstreamPlay(koin, "first1", "Forget Me", "Some Artist", daysAgo = 30.0)
            upstreamPlay(koin, "old1", "Before", "Old Artist", daysAgo = 20.0)
            // Upstream's copy of a play made in Turtle, after its first play and before the next one.
            upstreamPlay(koin, "first1", "Forget Me", "Some Artist", daysAgo = 2.0)
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            runtime.awaitStartupImport()
            assertEquals(2, store.forTrack(first.key).size, "Turtle's play and the one from before Turtle")

            assertEquals(2, runtime.forgetSong(listeningIdentity(first), setOf(first.key.value)))

            val again = restartAfterImport()
            val after = again.get<SqlitePlayEventStore>()
            assertTrue(after.forTrack(first.key).isEmpty())
            assertEquals(1, after.forTrack(kept.key).size)
            assertEquals(1L, after.sourceRange(EventSource.METROLIST_IMPORT)?.count, "the other song from before Turtle stays")
        }

    /** The shelves' upstream radio without the network: never-heard songs for each seed, each seed recorded, held until [gate]. */
    private class SeedRadio(
        private val gate: CompletableDeferred<Unit> = CompletableDeferred(Unit),
    ) : RecommendationSource {
        val seeds: MutableSet<TrackKey> = ConcurrentHashMap.newKeySet<TrackKey>()
        val called = CompletableDeferred<Unit>()

        override suspend fun related(
            seed: TrackMeta,
            limit: Int,
        ): List<TrackMeta> {
            seeds += seed.key
            called.complete(Unit)
            gate.await()
            return (0 until 20).map { i ->
                val id = "radio-${seed.youtubeId}-$i"
                TrackMeta(TrackKey.youtube(id), "Radio $i", listOf("Radio Artist $i"), durationMs = 200_000, youtubeId = id)
            }.take(limit)
        }
    }

    /**
     * Turtle on [db] with startup's Metrolist import held inside its read of upstream until [release],
     * as a large first import is; shelves radio from [radio], and fresh shelves waiting [historyImportWaitMs] for the import.
     */
    private fun bootWithHeldImport(
        db: SqlitePlayEventStore,
        release: CountDownLatch,
        radio: RecommendationSource,
        historyImportWaitMs: Long,
    ): Koin {
        val slowImport =
            module {
                single {
                    MetrolistHistoryImport(
                        {
                            release.await()
                            get<MusicDatabase>()
                        },
                        db,
                        PlayerHistoryImporter(db, deviceTime),
                    )
                }
            }
        // A held radio call outlasts the default radio timeout.
        val taste =
            module {
                single {
                    TasteEngine(
                        events = get(), store = get(), catalog = CatalogWithObserved(get<LibrarySync>(), get()),
                        upstream = radio, config = TasteConfig(generatorTimeoutMs = 30_000), localDay = deviceDay,
                    )
                }
            }
        return startKoin { modules(listOf(upstreamDb(), turtleModule, testStore(db), runtimeWith(30_000, historyImportWaitMs = historyImportWaitMs), slowImport, taste)) }.koin
    }

    /** Whether [taste] keeps a Daily Mix for the day that is built from [track] or its [artist]. */
    private suspend fun keepsMixOf(
        taste: TasteEngine,
        track: TrackKey,
        artist: ArtistKey,
    ) = taste.keptShelves().any { shelf ->
        val reason = shelf.reason as? Reason.DailyMix
        shelf.kind == ShelfKind.DAILY_MIX && (reason?.seedArtist == artist || reason?.topArtists?.contains(artist) == true || shelf.items.any { it.key == track })
    }

    @Test
    fun theFirstFreshShelvesWaitForStartupsHistoryImport() =
        runBlocking {
            val release = CountDownLatch(1)
            try {
                val radio = SeedRadio()
                val koin = bootWithHeldImport(turtleDb(), release, radio, historyImportWaitMs = 30_000)
                // Only upstream has history: a listener coming from Metrolist.
                upstreamPlay(koin, "before1", "Before Turtle", "Imported Artist", daysAgo = 3.0)
                upstreamPlay(koin, "before1", "Before Turtle", "Imported Artist", daysAgo = 4.0)
                val runtime = koin.get<TurtleRuntime>()
                runtime.start()
                withTimeout(30_000) { while (!koin.get<TurtleHomeShelves>().ready) delay(20) }
                val gate = async(Dispatchers.Default) { runtime.awaitStartupImport() }
                delay(500)
                assertFalse(gate.isCompleted, "fresh shelves are held while the import runs")
                val taste = koin.get<TasteEngine>()
                assertTrue(taste.keptShelves().none { it.kind == ShelfKind.DAILY_MIX || it.kind == ShelfKind.WEEKLY_DISCOVERY }, "nothing kept for the day yet")

                release.countDown()
                // Well inside the wait's bound, so it returned because the import finished.
                withTimeout(9_000) { gate.await() }
                // The first fresh build reads the imported plays: the day's mixes start from them.
                val key = TrackKey.youtube("before1")
                val artist = assertNotNull(taste.profile().tracks[key], "the import reached taste").meta.artistKey
                withTimeout(30_000) { while (!keepsMixOf(taste, key, artist)) delay(50) }
                assertTrue(key in radio.seeds)
            } finally {
                release.countDown()
            }
        }

    @Test
    fun shelvesBuiltBeforeASlowImportAreRebuiltWithItEvenMidBuild() =
        runBlocking {
            val release = CountDownLatch(1)
            val radioGate = CompletableDeferred<Unit>()
            try {
                val radio = SeedRadio(radioGate)
                val db = turtleDb()
                val played = TrackMeta(TrackKey.youtube("turtle1"), "Played In Turtle", listOf("Turtle Artist"), durationMs = 200_000, youtubeId = "turtle1")
                db.appendAll(listOf(finishedPlay(played, 2), finishedPlay(played, 1)))
                val koin = bootWithHeldImport(db, release, radio, historyImportWaitMs = 200)
                // From before Turtle's first play, so the import takes it.
                upstreamPlay(koin, "before1", "Before Turtle", "Imported Artist", daysAgo = 3.0)
                upstreamPlay(koin, "before1", "Before Turtle", "Imported Artist", daysAgo = 4.0)
                val key = TrackKey.youtube("before1")
                koin.get<TurtleRuntime>().start()

                // The wait gave up: a fresh build starts from Turtle's own plays, and waits on the radio.
                withTimeout(30_000) { radio.called.await() }
                assertFalse(key in radio.seeds)
                // The import finishes during that build.
                release.countDown()
                withTimeout(30_000) { while (db.sourceRange(EventSource.METROLIST_IMPORT) == null) delay(20) }
                delay(500)
                radioGate.complete(Unit)

                // The shelves that build keeps are replaced by ones built with the import.
                val taste = koin.get<TasteEngine>()
                withTimeout(30_000) { while (taste.profile().tracks[key] == null) delay(20) }
                val artist = assertNotNull(taste.profile().tracks[key]).meta.artistKey
                withTimeout(30_000) { while (!keepsMixOf(taste, key, artist)) delay(50) }
            } finally {
                release.countDown()
                radioGate.complete(Unit)
            }
        }

    @Test
    fun offlineLocalSearchKeepsPlayableSongsAndTypingSharesTheOfflineRead() =
        runBlocking {
            var online = false
            var now = 0L
            var available: Set<String>? = null
            var hold: CompletableDeferred<Unit>? = null
            val reads = AtomicInteger()
            val db = turtleDb()
            val runtime =
                module {
                    single {
                        TurtleRuntime(
                            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
                            nowMs = { now },
                            listening = get(),
                            isOnline = { online },
                            offlineSongIds = {
                                reads.incrementAndGet()
                                hold?.await()
                                available
                            },
                            localFileReadable = { it == "file:///here.mp3" },
                        )
                    }
                }
            val koin = startKoin { modules(listOf(upstreamDb(), turtleModule, testStore(db), runtime)) }.koin
            val added = LocalDateTime(2026, 11, 1, 12, 0)
            val dao = koin.get<MusicDatabase>().dao()
            dao.insert(SongEntity(id = "studio", title = "Under Pressure", customArtist = "Queen", duration = 248, inLibrary = added))
            dao.insert(SongEntity(id = "live", title = "Under Pressure (Live)", customArtist = "Queen", duration = 250, inLibrary = added, isDownloaded = true))
            val sync = koin.get<LibrarySync>()
            sync.start(scope)
            withTimeout(30_000) { sync.awaitReady() }
            val turtle = koin.get<TurtleRuntime>()

            suspend fun ids(offline: Boolean = false, fresh: Boolean = true): Set<String> =
                turtle.searchLocal("under pressure", offline, fresh)?.summaries.orEmpty().flatMap { it.items }.map { it.id }.toSet()

            // Offline with no availability ids (Android): the song table's flags decide.
            assertEquals(setOf("live"), ids())
            // Online: nothing is filtered.
            online = true
            assertEquals(setOf("studio", "live"), ids())
            // Connected, but YouTube could not be reached: filtered as offline.
            assertEquals(setOf("live"), ids(offline = true))

            // Desktop's ids: read for every submitted search, shared by typing for a few seconds.
            online = false
            available = setOf("studio")
            reads.set(0)
            assertEquals(setOf("studio"), ids())
            assertEquals(setOf("studio"), ids(fresh = false))
            assertEquals(setOf("studio"), ids(fresh = false))
            assertEquals(1, reads.get())
            available = setOf("live")
            now += 4_000
            assertEquals(setOf("studio"), ids(fresh = false), "typing reuses a recent read")
            now += 2_000
            assertEquals(setOf("live"), ids(fresh = false), "an older read is read again")
            assertEquals(2, reads.get())
            assertEquals(setOf("live"), ids())
            assertEquals(3, reads.get(), "a submitted search always reads again")

            // Back online, then offline again: the new offline period does not reuse the old read.
            online = true
            ids()
            online = false
            available = setOf("studio")
            assertEquals(setOf("studio"), ids(fresh = false))
            assertEquals(4, reads.get())

            // Keystrokes that overlap wait on one read instead of each starting their own.
            now += 10_000
            val gate = CompletableDeferred<Unit>()
            hold = gate
            val typed = List(3) { async(Dispatchers.Default) { ids(fresh = false) } }
            withTimeout(10_000) { while (reads.get() < 5) delay(10) }
            delay(200)
            gate.complete(Unit)
            assertEquals(List(3) { setOf("studio") }, typed.awaitAll())
            assertEquals(5, reads.get())

            // A keystroke cancels the one before it mid-read: that read still fills the cache for the next.
            now += 10_000
            val slow = CompletableDeferred<Unit>()
            hold = slow
            val cancelled = async(Dispatchers.Default) { ids(fresh = false) }
            withTimeout(10_000) { while (reads.get() < 6) delay(10) }
            cancelled.cancel()
            val next = async(Dispatchers.Default) { ids(fresh = false) }
            delay(200)
            slow.complete(Unit)
            assertEquals(setOf("studio"), withTimeout(10_000) { next.await() })
            assertEquals(6, reads.get(), "the next keystroke reuses the cancelled read")

            // The queue's offline line: stored files only, never the song table's flags ("live" is flagged
            // downloaded, but its file is gone), and one of the listener's own files only while it is there.
            fun song(id: String, file: String? = null) =
                SongItem(id = id, title = id, thumbnail = null, artists = emptyList(), album = null, isLocal = file != null, endpointParams = file)
            val queued = listOf(song("studio"), song("live"), song("mine", "file:///here.mp3"), song("moved", "file:///gone.mp3"))
            assertEquals(setOf("studio", "mine"), turtle.playsOffline(queued))
            available = setOf("live")
            assertEquals(setOf("live", "mine"), turtle.playsOffline(queued), "a finished download counts at once")
            // No way to check files here (iOS): nothing is claimed, whatever the flags say.
            available = null
            assertEquals(null, turtle.playsOffline(queued))
        }

    /** YouTube for the Infinity Mix, holding every search until [open] completes; [entered] once one is waiting. */
    private class GatedInfinitySource : InfinitySource {
        val entered = CompletableDeferred<Unit>()
        val open = CompletableDeferred<Unit>()

        override suspend fun search(query: String): List<SongItem> {
            entered.complete(Unit)
            open.await()
            return emptyList()
        }

        override suspend fun radio(seedId: String): List<SongItem> = emptyList()

        override suspend fun category(browseId: String, params: String?): List<SongItem> = emptyList()
    }

    @Test
    fun lessLikeThisDoesNotWaitForAnInfinityRefillAndUndoWaitsForThePass() =
        runBlocking {
            hiddenEntriesState.value = emptyList()
            val source = GatedInfinitySource()
            val gated = module { single { InfinityMix(get(), get(), get(), get(), source) } }
            val db = turtleDb()
            val koin = startKoin { modules(listOf(upstreamDb(), turtleModule, testStore(db), runtimeWith(30_000), gated)) }.koin
            val infinity = koin.get<InfinityMix>()
            val taste = koin.get<TasteEngine>()
            val s = song("q1", "Quiet One", "Artist Q")
            val meta = s.toTrackMeta()

            // A refill holds the mix's lock across its network calls.
            infinity.setGenres(listOf("metal"))
            val refill = scope.async { infinity.start() }
            withTimeout(30_000) { source.entered.await() }

            // "Less like this" lands at once: Shell skips after it returns, so it must not wait for the refill.
            val receipt = withTimeout(5_000) { TurtleBridge.lessLikeThis(s) }
            assertTrue(meta.key in taste.controls.lessLikeThisTracks)

            // Another song's mark and Undo do not wait for this one's pass either.
            val other = song("q2", "Other One", "Artist R")
            withTimeout(5_000) { TurtleBridge.lessLikeThis(other) }
            assertTrue(other.toTrackMeta().key in taste.controls.lessLikeThisTracks)

            // Undo waits for the mix's pass, so it can never take back a pass that has not landed yet.
            val undo = scope.async { TurtleBridge.undoLessLikeThis(receipt) }
            delay(300)
            assertFalse(undo.isCompleted, "Undo overtook the pass still waiting for the mix")
            source.open.complete(Unit)
            withTimeout(30_000) { undo.await() }
            refill.await()
            assertFalse(meta.key in taste.controls.lessLikeThisTracks)
            assertFalse(meta.artistKey in taste.controls.lessLikeThisArtists)
        }
}
