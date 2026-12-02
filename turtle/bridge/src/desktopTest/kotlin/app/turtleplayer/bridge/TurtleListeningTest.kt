package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val DAY = ListeningWindow.DAY_MS
private const val NOW = 1_700_000_000_000L

private class TestClock(
    var now: Long = NOW,
) : Clock {
    override fun nowMs() = now
}

class TurtleListeningTest {
    private fun store(): SqlitePlayEventStore =
        SqlitePlayEventStore(
            JdbcSQLiteDriver(),
            File
                .createTempFile("turtle-listening", ".db")
                .apply {
                    delete()
                    deleteOnExit()
                }.absolutePath,
        )

    private fun play(
        id: String?,
        title: String,
        artist: String,
        atMs: Long,
        msPlayed: Long = 180_000,
        source: EventSource = EventSource.LOCAL,
    ) = PlayEvent(
        track =
            TrackMeta(
                key = id?.let { TrackKey.youtube(it) } ?: TrackKey.fromMeta(artist, title),
                title = title,
                artists = listOf(artist),
                durationMs = 200_000,
                youtubeId = id,
            ),
        sessionId = "s1",
        position = 0,
        surface = Surface.SHELF,
        startReason = StartReason.TAPPED,
        endReason = EndReason.COMPLETED,
        startedAtMs = atMs,
        msPlayed = msPlayed,
        durationMs = 200_000,
        source = source,
        labelVersion = if (source == EventSource.LOCAL) PlayEvent.LABEL_VERSION else null,
    )

    private fun listening(
        db: SqlitePlayEventStore,
        clock: TestClock = TestClock(),
        resolve: suspend (String) -> SongItem? = { null },
        pageSize: Int = 2,
    ) = TurtleListening(
        store = { db },
        resolve = resolve,
        dayOf = { it.floorDiv(DAY) },
        time = LocalTimeResolver.fixedOffset(),
        clock = clock,
        pageSize = pageSize,
    )

    @Test
    fun summarizesTheWindowAskedForAndPagesTheWholeHistory() =
        runTest {
            val db = store()
            // More plays than one page, inside and outside the window.
            db.appendAll((1..7).map { play("hit", "Hit", "Artist", NOW - it * DAY) })
            db.appendAll(listOf(play("old", "Old", "Artist", NOW - 200 * DAY)))

            val week = listening(db).summarize(ListeningWindow.WEEK)
            val stats = assertNotNull(week.data).stats
            assertEquals(ListeningWindow.WEEK, week.window)
            assertEquals(7, stats.plays)
            assertEquals(1, stats.tracks)
            assertEquals(7, stats.daysListened)

            val all = listening(db).summarize(ListeningWindow.ALL)
            assertEquals(8, assertNotNull(all.data).stats.plays)
            db.close()
        }

    @Test
    fun newArtistsCountsOnlyThoseFirstHeardInsideTheWindowAndNotForAllTime() =
        runTest {
            val db = store()
            db.append(play("a", "A", "Known Artist", NOW - 100 * DAY))
            db.append(play("b", "B", "Known Artist", NOW - 2 * DAY))
            db.append(play("c", "C", "Fresh Artist", NOW - 2 * DAY))

            val loader = listening(db)
            assertEquals(1, assertNotNull(loader.summarize(ListeningWindow.WEEK).data).stats.newArtists)
            // Over all time there is no "before", so claiming every artist is new would be wrong.
            assertNull(assertNotNull(loader.summarize(ListeningWindow.ALL).data).stats.newArtists)
            db.close()
        }

    @Test
    fun topSongsResolveToWhatCanPlayThemAndImportOnlySongsStayUnplayable() =
        runTest {
            val db = store()
            val known =
                SongItem(
                    id = "known",
                    title = "Known",
                    thumbnail = "art",
                    artists = listOf(ArtistTiny(null, "Artist")),
                    album = null,
                    duration = 200,
                )
            db.append(play("known", "Known", "Artist", NOW - DAY))
            db.append(play("unseen", "Unseen", "Artist", NOW - DAY))
            db.append(play(null, "Imported Only", "Other", NOW - DAY, source = EventSource.SPOTIFY_IMPORT))

            val songs =
                assertNotNull(
                    listening(db, resolve = { id -> known.takeIf { id == "known" } }).summarize(ListeningWindow.WEEK).data,
                ).songs
            val byTitle = songs.associateBy { it.entry.track.title }

            // Seen before: the app's own item, with artwork.
            assertEquals("art", assertNotNull(byTitle.getValue("Known").song).thumbnail)
            // Never seen but it has a YouTube id: playable from the play's own metadata, without artwork.
            val unseen = assertNotNull(byTitle.getValue("Unseen").song)
            assertEquals("unseen", unseen.id)
            assertNull(unseen.thumbnail)
            assertEquals(200L, unseen.duration?.toLong())
            // Imported with no id: counted and named, but nothing can play it.
            assertNull(byTitle.getValue("Imported Only").song)
            db.close()
        }

    @Test
    fun aWindowIsKeptUntilItGoesStaleAndRetryRecomputesItAtOnce() =
        runTest {
            val db = store()
            db.append(play("a", "A", "Artist", NOW - DAY))
            val clock = TestClock()
            val loader = listening(db, clock)
            assertEquals(1, assertNotNull(loader.summarize(ListeningWindow.WEEK).data).stats.plays)

            db.append(play("b", "B", "Artist", NOW - DAY))
            // Still fresh: the kept snapshot answers, so the page does not re-read the log on every open.
            assertEquals(1, assertNotNull(loader.summarize(ListeningWindow.WEEK).data).stats.plays)
            // Retry ignores what is kept.
            assertEquals(2, assertNotNull(loader.summarize(ListeningWindow.WEEK, force = true).data).stats.plays)

            db.append(play("c", "C", "Artist", NOW - DAY))
            clock.now += TurtleListening.MAX_AGE_MS + 1
            assertEquals(3, assertNotNull(loader.summarize(ListeningWindow.WEEK).data).stats.plays)
            db.close()
        }

    @Test
    fun aClosedDatabaseLeavesThePageAbleToRetryRatherThanThrowing() =
        runTest {
            val db = store()
            db.append(play("a", "A", "Artist", NOW - DAY))
            db.close()

            val state = listening(db).summarize(ListeningWindow.WEEK)
            assertTrue(state.failed)
            assertNull(state.data)
            assertTrue(!state.loading)
        }

    @Test
    fun anEmptyHistorySummarizesToNothingInsteadOfFailing() =
        runTest {
            val db = store()
            val state = listening(db).summarize(ListeningWindow.FOUR_WEEKS)
            val stats = assertNotNull(state.data).stats
            assertTrue(stats.isEmpty)
            assertTrue(!state.failed)
            assertEquals(0, stats.newArtists)
            db.close()
        }

    @Test
    fun aHiddenSongIsStillCountedButNothingOffersToPlayIt() =
        runTest {
            val db = store()
            db.append(play("fine", "Fine", "Artist", NOW - DAY))
            db.append(play("hidden", "Hidden", "Artist", NOW - DAY))
            db.append(play("hidden", "Hidden", "Artist", NOW - 2 * DAY))

            val loader =
                TurtleListening(
                    store = { db },
                    resolve = { null },
                    blocked = { songs -> songs },
                    hidden = { it.id == "hidden" },
                    dayOf = { it.floorDiv(DAY) },
                    time = LocalTimeResolver.fixedOffset(),
                    clock = TestClock(),
                    pageSize = 2,
                )
            val data = assertNotNull(loader.summarize(ListeningWindow.WEEK).data)

            // It was played, so it is counted and listed; it just cannot be played from here.
            assertEquals(2, data.stats.tracks)
            val byTitle = data.songs.associateBy { it.entry.track.title }
            assertEquals(2, byTitle.getValue("Hidden").entry.listens)
            assertNull(byTitle.getValue("Hidden").song)
            assertNotNull(byTitle.getValue("Fine").song)
        }

    @Test
    fun blockedContentThatCannotBeReadLeavesTheTopSongsPlayable() =
        runTest {
            val db = store()
            db.append(play("a", "A", "Artist", NOW - DAY))

            val loader =
                TurtleListening(
                    store = { db },
                    resolve = { null },
                    blocked = { error("block lists unavailable") },
                    hidden = { false },
                    dayOf = { it.floorDiv(DAY) },
                    time = LocalTimeResolver.fixedOffset(),
                    clock = TestClock(),
                )
            val data = assertNotNull(loader.summarize(ListeningWindow.WEEK).data)
            assertNotNull(data.songs.single().song, "a failure to read the blocks must not cost the page its songs")
        }

    // Real time, not runTest's: the recompute runs on the loader's own scope.
    @Test
    fun invalidateRecomputesThePeriodOnScreenWithoutTheDeletedPlays() =
        runBlocking {
            val db = store()
            db.appendAll((1..3).map { play("hit", "Hit", "Artist", NOW - it * DAY) })
            db.append(play("other", "Other", "Artist", NOW - DAY))
            val loader = listening(db)
            val before = assertNotNull(loader.summarize(ListeningWindow.ALL).data).stats
            assertEquals("Hit", before.topTracks.first().track.title)
            assertEquals(3, before.topTracks.first().listens)

            db.deleteTracks { it.title == "Hit" }
            loader.invalidate()

            val after =
                withTimeout(10_000) {
                    loader.state.first { s -> !s.loading && s.data?.stats?.let { it.plays != before.plays } == true }
                }
            val stats = assertNotNull(after.data).stats
            assertTrue(stats.topTracks.none { it.track.title == "Hit" })
            assertEquals(before.plays - 3, stats.plays)
            db.close()
        }

    @Test
    fun invalidateNeverTakesThePageBackFromAPeriodChosenAfterIt() =
        runTest {
            val db = store()
            db.appendAll((1..3).map { play("hit", "Hit", "Artist", NOW - it * DAY) })
            // On the test's scheduler, so invalidate's recompute waits its turn behind the ask below.
            val loader =
                TurtleListening(
                    store = { db },
                    resolve = { null },
                    dayOf = { it.floorDiv(DAY) },
                    time = LocalTimeResolver.fixedOffset(),
                    clock = TestClock(),
                    scope = backgroundScope,
                    pageSize = 2,
                )
            loader.summarize(ListeningWindow.WEEK)

            loader.invalidate()
            loader.summarize(ListeningWindow.ALL)
            testScheduler.advanceUntilIdle()

            val shown = loader.state.value
            assertEquals(ListeningWindow.ALL, shown.window)
            assertFalse(shown.loading)
            assertEquals(3, assertNotNull(shown.data).stats.plays)
            db.close()
        }

    @Test
    fun aSummaryComputedBeforeInvalidateIsNotKeptOrShown() =
        runBlocking {
            val db = store()
            db.appendAll((1..3).map { play("hit", "Hit", "Artist", NOW - it * DAY) })
            db.append(play("other", "Other", "Artist", NOW - DAY))
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            // Resolving the top songs comes after the fold, so a held computation already has the old counts.
            val loader =
                TurtleListening(
                    store = { db },
                    resolve = {
                        reached.complete(Unit)
                        release.await()
                        null
                    },
                    dayOf = { it.floorDiv(DAY) },
                    time = LocalTimeResolver.fixedOffset(),
                    clock = TestClock(),
                    pageSize = 2,
                )
            val stale = async { loader.summarize(ListeningWindow.ALL) }
            withTimeout(10_000) { reached.await() }

            db.deleteTracks { it.title == "Hit" }
            loader.invalidate()
            release.complete(Unit)

            val staleAnswer = withTimeout(10_000) { stale.await() }
            assertTrue(staleAnswer.data?.stats?.topTracks.orEmpty().none { it.track.title == "Hit" })
            val shown = withTimeout(10_000) { loader.state.first { !it.loading && it.data != null } }
            assertEquals(1, assertNotNull(shown.data).stats.plays)
            // Nor kept: a later ask without Retry gets the history as it is now.
            val kept = assertNotNull(loader.summarize(ListeningWindow.ALL).data).stats
            assertEquals(1, kept.plays)
            assertTrue(kept.topTracks.none { it.track.title == "Hit" })
            db.close()
        }
}
