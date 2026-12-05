package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.ListeningCalendar
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalDay
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.taste.CandidateSource
import app.turtleplayer.taste.FindSource
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.SlotKind
import app.turtleplayer.taste.SurfaceTag
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistItem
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
        album: String? = null,
    ) = PlayEvent(
        track =
            TrackMeta(
                key = id?.let { TrackKey.youtube(it) } ?: TrackKey.fromMeta(artist, title),
                title = title,
                artists = listOf(artist),
                album = album,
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
        songRows: suspend (List<String>) -> List<SongItem> = { emptyList() },
        searchArtist: suspend (String) -> List<ArtistItem> = { emptyList() },
    ) = TurtleListening(
        store = { db },
        resolve = resolve,
        dayOf = { it.floorDiv(DAY) },
        time = LocalTimeResolver.fixedOffset(),
        calendar = ListeningCalendar.fixedOffset(),
        songRows = songRows,
        searchArtist = searchArtist,
        clock = clock,
        pageSize = pageSize,
    )

    private val infinity = SurfaceTag.format(PlayOrigin(PlayPlace.INFINITY, CandidateSource.COLLABORATIVE, SlotKind.DISCOVERY))

    /** A play Infinity served: autoplayed unless [start] says otherwise. */
    private fun fromInfinity(
        id: String,
        title: String,
        atMs: Long,
        start: StartReason = StartReason.AUTOPLAY,
    ) = play(id, title, "Artist $title", atMs).copy(startReason = start, surfaceDetail = infinity)

    /**
     * "Found": first heard from Infinity three days ago, then tapped again. "Old": first heard from
     * Infinity 30 days ago and tapped this week. "Mine": the listener's own untagged pick.
     */
    private suspend fun findsHistory(db: SqlitePlayEventStore) {
        db.appendAll(
            listOf(
                fromInfinity("old", "Old", NOW - 30 * DAY),
                fromInfinity("found", "Found", NOW - 3 * DAY),
                play("found", "Found", "Artist Found", NOW - 2 * DAY),
                fromInfinity("old", "Old", NOW - 2 * DAY, start = StartReason.TAPPED),
                play("mine", "Mine", "Artist Mine", NOW - DAY),
            ),
        )
    }

    @Test
    fun findsAreTheSongsTurtlePlayedFirstInThePeriodThatTheListenerKept() =
        runTest {
            val db = store()
            db.setPref(PREF_MEASURE_SINCE, (NOW - 60 * DAY).toString())
            findsHistory(db)

            val week = assertNotNull(assertNotNull(listening(db).summarize(ListeningWindow.WEEK).data).finds)
            // "Old" was replayed this week, but it was first heard before the week, so it is no find of it.
            assertEquals(listOf("Found"), week.report.kept.map { it.track.title })
            assertEquals(1, week.report.tried)
            val found = week.songs.single()
            assertEquals(FindSource.INFINITY, found.find.source)
            assertTrue(found.find.replayed)
            assertEquals(2, found.find.heardPlays)
            assertEquals("found", assertNotNull(found.song).id)

            // A longer period reaches back to it.
            val half = assertNotNull(assertNotNull(listening(db).summarize(ListeningWindow.SIX_MONTHS).data).finds)
            assertEquals(setOf("Found", "Old"), half.report.kept.map { it.track.title }.toSet())
            db.close()
        }

    @Test
    fun readingTheWholeHistoryForFindsLeavesThePeriodsFiguresAsTheyWere() =
        runTest {
            val measured = store()
            measured.setPref(PREF_MEASURE_SINCE, (NOW - 60 * DAY).toString())
            findsHistory(measured)
            val plain = store()
            findsHistory(plain)

            val withFinds = assertNotNull(listening(measured).summarize(ListeningWindow.WEEK).data)
            val without = assertNotNull(listening(plain).summarize(ListeningWindow.WEEK).data)
            assertEquals(without.stats, withFinds.stats)
            assertEquals(without.songs, withFinds.songs)
            assertNotNull(withFinds.finds)
            // No measurement start: no saves were recorded, so nothing is claimed.
            assertNull(without.finds)
            measured.close()
            plain.close()
        }

    @Test
    fun aHiddenFindIsStillCountedButNothingOffersToPlayIt() =
        runTest {
            val db = store()
            db.setPref(PREF_MEASURE_SINCE, (NOW - 60 * DAY).toString())
            findsHistory(db)
            val loader =
                TurtleListening(
                    store = { db },
                    resolve = { null },
                    blocked = { songs -> songs },
                    hidden = { it.id == "found" },
                    dayOf = { it.floorDiv(DAY) },
                    time = LocalTimeResolver.fixedOffset(),
                    clock = TestClock(),
                    pageSize = 2,
                )
            val finds = assertNotNull(assertNotNull(loader.summarize(ListeningWindow.WEEK).data).finds)
            assertEquals(listOf("Found"), finds.report.kept.map { it.track.title })
            assertNull(finds.songs.single().song)
            db.close()
        }

    // Real time, not runTest's: the recompute runs on the loader's own scope.
    @Test
    fun aFindRemovedFromTheListeningLeavesTheFinds() =
        runBlocking {
            val db = store()
            db.setPref(PREF_MEASURE_SINCE, (NOW - 60 * DAY).toString())
            findsHistory(db)
            val loader = listening(db)
            val before = assertNotNull(assertNotNull(loader.summarize(ListeningWindow.WEEK).data).finds)
            assertEquals(listOf("Found"), before.report.kept.map { it.track.title })

            db.deleteTracks { it.title == "Found" }
            loader.invalidate()

            val after =
                withTimeout(10_000) {
                    loader.state.first { s -> !s.loading && s.data?.finds?.report?.kept?.none { it.track.title == "Found" } == true }
                }
            assertEquals(0, assertNotNull(assertNotNull(after.data).finds).report.tried)
            db.close()
        }

    private val utc = ListeningCalendar.fixedOffset()

    /** [hour] o'clock UTC on that day. NOW is 14 November 2023, 22:13 UTC. */
    private fun at(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 12,
    ) = utc.startOf(LocalDay(year, month, day)) + hour * 3_600_000L

    @Test
    fun summarizesTheWindowAskedForAndPagesTheWholeHistory() =
        runTest {
            val db = store()
            // More plays than one page, inside and outside the window.
            db.appendAll((1..7).map { play("hit", "Hit", "Artist", NOW - it * DAY) })
            db.appendAll(listOf(play("old", "Old", "Artist", NOW - 200 * DAY)))

            val week = listening(db).summarize(ListeningWindow.WEEK)
            val stats = assertNotNull(week.data).stats
            assertEquals(ListeningPeriod.Rolling(ListeningWindow.WEEK), week.period)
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
            assertEquals(ListeningPeriod.Rolling(ListeningWindow.ALL), shown.period)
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

    @Test
    fun aCalendarMonthCoversExactlyThatMonthImportsIncluded() =
        runTest {
            val db = store()
            db.append(play("sep", "September", "Artist", at(2023, 9, 30, hour = 23)))
            db.append(play("oct", "October", "Artist", at(2023, 10, 1, hour = 0)))
            db.append(play("oct", "October", "Artist", at(2023, 10, 31, hour = 23)))
            db.append(play(null, "Imported October", "Other", at(2023, 10, 15), source = EventSource.SPOTIFY_IMPORT))
            db.append(play("nov", "November", "Artist", at(2023, 11, 1, hour = 0)))

            val october = ListeningPeriod.Month(2023, 10)
            val state = listening(db).summarize(october)
            val stats = assertNotNull(state.data).stats
            assertEquals(october, state.period)
            assertEquals(october, stats.period)
            assertEquals(3, stats.plays)
            assertEquals(setOf("October", "Imported October"), stats.topTracks.map { it.track.title }.toSet())
            // A month that has ended has no streak running into today.
            assertEquals(0, stats.streakDays)
            db.close()
        }

    @Test
    fun playsAfterStopsPagingAtItsEnd() =
        runTest {
            val db = store()
            db.appendAll((1..6).map { play("s$it", "Song $it", "Artist", it * 1_000L) })

            val read = mutableListOf<Long>()
            var atMs = Long.MIN_VALUE
            var id = Long.MIN_VALUE
            while (true) {
                val page = db.playsAfter(2_000, atMs, id, 2, untilMs = 5_000)
                if (page.isEmpty()) break
                read += page.map { it.startedAtMs }
                atMs = page.last().startedAtMs
                id = page.last().id
            }
            assertEquals(listOf(2_000L, 3_000L, 4_000L), read)
            db.close()
        }

    @Test
    fun theCalendarListsOnlyMonthsWithListensNewestFirst() =
        runTest {
            val db = store()
            db.append(play("a", "A", "Artist", at(2023, 11, 2)))
            db.append(play("b", "B", "Artist", at(2023, 11, 3)))
            db.append(play("c", "C", "Artist", at(2023, 9, 10)))
            db.append(play("d", "D", "Artist", at(2023, 9, 11), msPlayed = 5_000))
            // August holds only five-second skips: time spent, but nothing heard.
            db.appendAll((1..4).map { play("skip$it", "Skip $it", "Artist", at(2023, 8, it), msPlayed = 5_000) })
            db.append(play(null, "Old Import", "Artist", at(2022, 1, 5), source = EventSource.LASTFM_IMPORT))

            val calendar = listening(db).summarizeCalendar()
            assertEquals(LocalDay(2023, 11, 14), calendar.today)
            assertEquals(
                listOf(
                    MonthTotal(2023, 11, 2, 360_000),
                    MonthTotal(2023, 9, 1, 185_000),
                    MonthTotal(2022, 1, 1, 180_000),
                ),
                calendar.months,
            )
            assertFalse(calendar.failed)
            db.close()
        }

    @Test
    fun onThisDayShowsEarlierYearsOnTodaysDateImportsIncluded() =
        runTest {
            val db = store()
            db.append(play("last", "Last Year", "Artist", at(2022, 11, 14)))
            db.append(play(null, "Imported", "Other", at(2021, 11, 14), source = EventSource.SPOTIFY_IMPORT))
            // Today, and another date: neither is "on this day" in an earlier year.
            db.append(play("today", "Today", "Artist", at(2023, 11, 14, hour = 1)))
            db.append(play("eve", "Day Before", "Artist", at(2022, 11, 13)))

            val years = listening(db).summarizeCalendar().onThisDay
            assertEquals(listOf(LocalDay(2022, 11, 14), LocalDay(2021, 11, 14)), years.map { it.date })
            assertEquals(listOf(1, 2), years.map { it.yearsAgo })
            assertEquals(listOf("Last Year"), years[0].songs.map { it.entry.track.title })
            assertNotNull(years[0].songs.single().song)
            // Imported history counts too; nothing on the device can play it.
            assertEquals("Imported", years[1].songs.single().entry.track.title)
            assertNull(years[1].songs.single().song)
            db.close()
        }

    @Test
    fun onThisDayKeepsFiveYearsOfThreeSongsAndIsEmptyWithoutAny() =
        runTest {
            val db = store()
            for (year in 2016..2022) {
                db.appendAll((1..4).map { play("y$year-$it", "Song $year $it", "Artist $it", at(year, 11, 14)) })
            }
            val years = listening(db).summarizeCalendar().onThisDay
            assertEquals((2022 downTo 2018).toList(), years.map { it.date.year })
            assertTrue(years.all { it.songs.size == 3 && it.listens == 4 })

            val other = store()
            other.append(play("a", "A", "Artist", at(2022, 3, 3)))
            assertTrue(listening(other).summarizeCalendar().onThisDay.isEmpty())
            db.close()
            other.close()
        }

    // Real time: the recompute runs on the loader's own scope.
    @Test
    fun invalidateRecomputesTheCalendarWithoutTheDeletedPlays() =
        runBlocking {
            val db = store()
            db.appendAll((1..3).map { play("hit", "Hit", "Artist", at(2023, 10, it)) })
            db.append(play("other", "Other", "Artist", at(2022, 11, 14)))
            val loader = listening(db)
            val before = loader.summarizeCalendar()
            assertEquals(3, before.months.first().listens)

            db.deleteTracks { it.title == "Hit" }
            loader.invalidate()

            val after =
                withTimeout(10_000) {
                    loader.calendarState.first { !it.loading && it.months != before.months }
                }
            assertEquals(listOf(MonthTotal(2022, 11, 1, 180_000)), after.months)
            assertEquals(1, after.onThisDay.size)
            db.close()
        }

    @Test
    fun topArtistsAndAlbumsFindTheirPagesFromTheCacheThenTheSongTable() =
        runTest {
            val db = store()
            db.appendAll(List(3) { play("a", "Song A", "Artist A", NOW - DAY, album = "Rec A") })
            db.appendAll(List(2) { play("b", "Song B", "Artist B", NOW - DAY, album = "Rec B") })
            db.append(play("c", "Song C", "Artist C", NOW - DAY, album = "Rec C"))
            fun song(
                id: String,
                artist: String,
            ) = SongItem(
                id = id,
                title = "Song $id",
                thumbnail = "art-$id",
                artists = listOf(ArtistTiny("UC$id", artist)),
                album = AlbumTiny("MP$id", "Rec $id"),
            )
            val asked = mutableListOf<List<String>>()
            val loader =
                listening(
                    db,
                    resolve = { id -> song("a", "Artist A").takeIf { id == "a" } },
                    songRows = { ids ->
                        asked += ids
                        listOf(song("b", "Artist B")).filter { it.id in ids }
                    },
                )
            val data = assertNotNull(loader.summarize(ListeningWindow.WEEK).data)

            // One read of the song table, for what the cache did not know.
            assertEquals(listOf(listOf("b", "c")), asked)
            assertEquals(
                listOf(
                    ListeningPageLink("Artist A", 3, "UCa", null),
                    ListeningPageLink("Artist B", 2, "UCb", null),
                    ListeningPageLink("Artist C", 1, null, null),
                ),
                data.artists,
            )
            assertEquals(
                listOf(
                    ListeningPageLink("Rec A", 3, "MPa", "art-a"),
                    ListeningPageLink("Rec B", 2, "MPb", "art-b"),
                    ListeningPageLink("Rec C", 1, null, null),
                ),
                data.albums,
            )
            db.close()
        }

    @Test
    fun findingAnArtistPageKeepsOnlyAnExactNameWithAChannel() =
        runTest {
            val db = store()
            val results =
                listOf(
                    ArtistItem(id = "MPLA-not-a-channel", title = "The Artist", thumbnail = null),
                    ArtistItem(id = "UCsomeoneelse", title = "The Artist Tribute", thumbnail = null),
                    ArtistItem(id = "UCreal", title = "The Artist", thumbnail = null),
                )
            assertEquals("UCreal", listening(db, searchArtist = { results }).findArtistPage("The Artist"))
            assertNull(listening(db, searchArtist = { results.take(2) }).findArtistPage("The Artist"))
            assertNull(listening(db, searchArtist = { error("offline") }).findArtistPage("The Artist"))
            db.close()
        }
}
