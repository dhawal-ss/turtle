package app.turtleplayer.bridge

import androidx.sqlite.execSQL
import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.PlayContext
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.SourceRange
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind
import app.turtleplayer.events.listeningIdentity
import com.metrolist.shared.db.JdbcSQLiteDriver
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlitePlayEventStoreTest {
    @Test
    fun clearForgetAndAtomicRecoveryAcrossRestarts() = runTest {
        val file = tempDbFile()
        fun reopen() = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
        val play = event("saved", 100L)
        var store = reopen()
        try {
            store.save(play)
            store.append(play)
            assertEquals(1, store.deleteAllPlays())
            store.close()
            store = reopen()
            assertNull(store.recoverPlay { it })
            store.save(play)
            store.deleteTracks { it.key == play.trackKey }
            assertNull(store.take())
            store.save(play)
            assertFailsWith<IllegalStateException> { store.recoverPlay { error("interrupted") } }
            store.close()
            store = reopen()
            assertEquals(play.trackKey, store.recoverPlay { it }?.trackKey)
            assertNull(store.recoverPlay { it })
            assertEquals(1L, store.count())
            store.save(play)
            store.finishPlay(play)
            assertNull(store.take())
            assertEquals(2L, store.count())
        } finally {
            store.close()
        }
    }

    /** What the co-listening graph learned goes in the same write as the plays it came from. */
    @Test
    fun clearDeletesTheLearnedGraphWithThePlays() = runTest {
        val file = tempDbFile()
        var store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
        try {
            store.append(event("a", 100L))
            store.saveCoListening(listOf(Triple("a", "b", 1f)), listOf("s" to "{}"))
            store.deleteAllPlays()
            store.close()
            store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val (links, songs) = store.loadCoListening()
            assertTrue(links.isEmpty() && songs.isEmpty())
        } finally {
            store.close()
        }
    }

    @Test
    fun aggregateMatchesReferenceAtListenAndSkipBoundaries() = runTest {
        val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
        try {
            val plays = EndReason.entries.flatMap { reason ->
                listOf(null, 0L, 20_000L, 20_001L, 180_000L).flatMap { duration ->
                    listOf(9_999L, 10_000L, 29_999L, 30_000L).map { heard ->
                        event(reason.name, heard).copy(endReason = reason, durationMs = duration, msPlayed = heard)
                    }
                }
            }
            store.appendAll(plays)
            val expected = store.since(10_000L).filter { it.isListen && !it.isQuickSkip }
            val counts = store.listenCounts(10_000L)
            assertEquals(expected.groupingBy { it.artistKey }.eachCount(), counts.first)
            assertEquals(expected.groupingBy { it.trackKey }.eachCount(), counts.second)
            val lens = app.turtleplayer.events.LensedPlayEventStore(store) {
                app.turtleplayer.events.HistoryLens(ignoreThroughId = 1L)
            }
            assertNull(lens.listenCounts(0L))
        } finally {
            store.close()
        }
    }

    private fun event(
        id: String,
        at: Long,
        source: EventSource = EventSource.LOCAL,
    ) = PlayEvent(
        track = TrackMeta(TrackKey.youtube(id), "Title $id", listOf("Artist A", "Artist B"), album = "Album", durationMs = 200_000),
        sessionId = "s1",
        position = 0,
        surface = Surface.AUTOPLAY,
        startReason = StartReason.AUTOPLAY,
        endReason = EndReason.SKIPPED,
        startedAtMs = at,
        msPlayed = 12_000,
        durationMs = 200_000,
        shuffle = null,
        liked = true,
        context = PlayContext(21, 5),
        source = source,
        surfaceDetail = "taste/session/discovery",
    )

    @Test
    fun roundTripsEventsAcrossReopenAndReplacesImports() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val original = event("a", 1_000)
            store.append(original)
            store.appendAll(listOf(event("b", 2_000, EventSource.SPOTIFY_IMPORT), event("c", 3_000, EventSource.SPOTIFY_IMPORT)))
            store.close()

            val reopened = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val all = reopened.since(0)
            assertEquals(listOf("yt:a", "yt:b", "yt:c"), all.map { it.trackKey.value })
            assertEquals(original.copy(id = all[0].id), all[0])
            assertEquals(3, reopened.forArtist(ArtistKey.of("Artist A")).size)

            reopened.deleteSource(EventSource.SPOTIFY_IMPORT)
            assertEquals(1, reopened.count())
            reopened.close()
        }

    @Test
    fun upgradedDatabaseKeepsThePlayInProgressAcrossARestart() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).apply {
                append(event("old", 500))
                close()
            }
            // Turn it back into a version 2 database, as installed before the play-in-progress table.
            JdbcSQLiteDriver().open(file.absolutePath).apply {
                execSQL("DROP TABLE open_play")
                execSQL("PRAGMA user_version = 2")
                close()
            }

            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val inProgress = event("playing", 4_000).copy(endReason = EndReason.STOPPED)
            store.save(inProgress)
            store.save(inProgress.copy(msPlayed = 30_000)) // replaces, never accumulates
            store.close()

            val restarted = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertEquals(inProgress.copy(msPlayed = 30_000), restarted.take())
            assertNull(restarted.take())
            assertEquals(listOf("yt:old"), restarted.since(0).map { it.trackKey.value })
            restarted.close()
        }

    @Test
    fun shelfSongsSurviveAReopenAndAnUpgradeFromVersionFour() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).apply {
                append(event("old", 500))
                close()
            }
            // Back to a version 4 database, as installed before shelf songs were kept.
            JdbcSQLiteDriver().open(file.absolutePath).apply {
                execSQL("DROP TABLE shelf_song")
                execSQL("PRAGMA user_version = 4")
                close()
            }

            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            store.saveShelfSongs(listOf("a" to """{"id":"a"}""", "b" to """{"id":"b"}"""))
            store.saveShelfSongs(listOf("b" to """{"id":"b2"}""", "c" to """{"id":"c"}""")) // replaces, never accumulates
            store.close()

            val reopened = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertEquals(listOf("""{"id":"b2"}""", """{"id":"c"}"""), reopened.loadShelfSongs())
            assertEquals(listOf("yt:old"), reopened.since(0).map { it.trackKey.value })
            reopened.close()
        }

    @Test
    fun feedbackSurvivesAReopenAndAnUpgradeFromVersionFive() =
        runTest {
            val file = File.createTempFile("turtle", ".db")
            file.delete()
            file.deleteOnExit()
            val first = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            first.append(event("old", 500))
            first.close()
            val downgrade = JdbcSQLiteDriver().open(file.absolutePath)
            downgrade.execSQL("DROP TABLE track_feedback")
            downgrade.execSQL("PRAGMA user_version = 5")
            downgrade.close()
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val added =
                TrackFeedback(
                    track =
                        TrackMeta(
                            TrackKey.youtube("a"),
                            "Title a",
                            listOf("Artist A", "Artist B"),
                            album = "Album",
                            durationMs = 200_000,
                        ),
                    kind = TrackFeedbackKind.ADDED_TO_PLAYLIST,
                    atMs = 1_000,
                    detail = "PLx",
                )
            store.appendFeedback(added)
            store.appendFeedback(added.copy(kind = TrackFeedbackKind.NOT_INTERESTED, atMs = 2_000, detail = null))
            store.close()

            val reopened = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val all = reopened.feedbackSince(0)
            assertEquals(added.copy(id = all[0].id), all[0])
            assertEquals(listOf(TrackFeedbackKind.ADDED_TO_PLAYLIST, TrackFeedbackKind.NOT_INTERESTED), all.map { it.kind })
            assertEquals(1, reopened.feedbackSince(1_500).size)
            assertEquals(1L, reopened.count())
            reopened.close()
        }

    @Test
    fun aSaveRoundTripsAndAKindFromANewerBuildIsSkipped() =
        runTest {
            val file = File.createTempFile("turtle", ".db")
            file.delete()
            file.deleteOnExit()
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val save =
                TrackFeedback(
                    track = TrackMeta(TrackKey.youtube("s"), "Title s", listOf("Artist A"), durationMs = 200_000, youtubeId = "s"),
                    kind = TrackFeedbackKind.SAVED,
                    atMs = 1_000,
                    detail = TrackFeedback.SAVED_LIBRARY,
                )
            store.appendFeedback(save)
            store.appendFeedback(save.copy(atMs = 2_000))
            store.close()
            val raw = JdbcSQLiteDriver().open(file.absolutePath)
            raw.execSQL("UPDATE track_feedback SET kind = 'FUTURE' WHERE at_ms = 2000")
            raw.close()

            val reopened = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val all = reopened.feedbackSince(0)
            assertEquals(listOf(save.copy(id = all.single().id)), all)
            reopened.close()
        }

    @Test
    fun versionSixDatabaseGainsLabelVersionsWithoutChangingStoredPlays() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).apply {
                append(event("old", 500))
                close()
            }
            // Back to a version 6 database, as installed before plays carried a label version.
            JdbcSQLiteDriver().open(file.absolutePath).apply {
                execSQL("ALTER TABLE play_event DROP COLUMN label_version")
                execSQL("ALTER TABLE open_play DROP COLUMN label_version")
                execSQL("PRAGMA user_version = 6")
                close()
            }

            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val old = store.since(0).single()
            assertEquals(event("old", 500).copy(id = old.id), old) // the stored play reads back unchanged
            assertNull(old.labelVersion)
            store.append(event("new", 1_000).copy(labelVersion = PlayEvent.LABEL_VERSION))
            val inProgress = event("playing", 2_000).copy(endReason = EndReason.STOPPED, labelVersion = PlayEvent.LABEL_VERSION)
            store.save(inProgress)
            store.close()

            val reopened = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertEquals(listOf(null, PlayEvent.LABEL_VERSION), reopened.since(0).map { it.labelVersion })
            assertEquals(inProgress, reopened.take())
            assertEquals(2L, reopened.lastPlayId())
            assertEquals(listOf("yt:old", "yt:new"), reopened.localPlays().map { it.trackKey.value })
            reopened.close()
        }

    @Test
    fun aFreshDatabaseOpensAgainAfterEveryMigration() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            val fresh = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertNull(fresh.lastPlayId())
            fresh.append(event("a", 1_000).copy(labelVersion = PlayEvent.LABEL_VERSION))
            fresh.close()
            val again = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertEquals(PlayEvent.LABEL_VERSION, again.since(0).single().labelVersion)
            again.close()
            val version =
                JdbcSQLiteDriver().open(file.absolutePath).let { c ->
                    c
                        .prepare("PRAGMA user_version")
                        .use {
                            it.step()
                            it.getLong(0)
                        }.also { c.close() }
                }
            assertEquals(8L, version)
        }

    @Test
    fun constructingTheStoreTouchesNoDisk() =
        runTest {
            val file = tempDbFile()
            // Koin may resolve the store on the UI thread: the open and the migrations wait for first use.
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertFalse(file.exists())
            assertEquals(0L, store.count())
            assertTrue(file.exists())
            store.close()
            val version =
                JdbcSQLiteDriver().open(file.absolutePath).let { c ->
                    c
                        .prepare("PRAGMA user_version")
                        .use {
                            it.step()
                            it.getLong(0)
                        }.also { c.close() }
                }
            assertEquals(8L, version)
            // Closing a store that was never used is a no-op.
            SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath).close()
        }

    private fun tempDbFile() =
        File.createTempFile("turtle", ".db").apply {
            delete()
            deleteOnExit()
        }

    @Test
    fun replaceSourceRollsBackOnFailureWithoutHidingTheError() =
        runTest {
            val file = tempDbFile()
            SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).apply {
                appendAll(listOf(event("b", 2_000, EventSource.SPOTIFY_IMPORT), event("c", 3_000, EventSource.SPOTIFY_IMPORT)))
                close()
            }
            // A write that fails half-way through the replacement, as a full disk would.
            JdbcSQLiteDriver().open(file.absolutePath).apply {
                execSQL(
                    "CREATE TRIGGER boom BEFORE INSERT ON play_event WHEN NEW.track_key = 'yt:boom' " +
                        "BEGIN SELECT RAISE(ABORT, 'boom'); END",
                )
                close()
            }
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            val before = store.since(0)
            val error =
                assertFailsWith<Exception> {
                    store.replaceSource(
                        EventSource.SPOTIFY_IMPORT,
                        listOf(event("ok", 4_000, EventSource.SPOTIFY_IMPORT), event("boom", 5_000, EventSource.SPOTIFY_IMPORT)),
                    )
                }
            assertTrue(error.message.orEmpty().contains("boom"), "the original error surfaces: ${error.message}")
            assertEquals(before, store.since(0))
            assertEquals(listOf("yt:b", "yt:c"), store.since(0).map { it.trackKey.value })
            // The rollback ended the transaction: the store keeps working.
            store.append(event("after", 6_000))
            assertEquals(3L, store.count())
            store.close()
        }

    @Test
    fun replaceSourceLeavesOtherSourcesAndThePlayInProgress() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            val local = event("mine", 1_000)
            val localId = store.append(local)
            store.appendAll(listOf(event("old", 2_000, EventSource.SPOTIFY_IMPORT)))
            val inProgress = event("playing", 9_000).copy(endReason = EndReason.STOPPED)
            store.save(inProgress)

            store.replaceSource(
                EventSource.SPOTIFY_IMPORT,
                listOf(event("new1", 3_000, EventSource.SPOTIFY_IMPORT), event("new2", 500, EventSource.SPOTIFY_IMPORT)),
            )
            assertEquals(listOf("yt:new2", "yt:mine", "yt:new1"), store.since(0).map { it.trackKey.value })
            assertEquals(local.copy(id = localId), store.since(0).single { it.source == EventSource.LOCAL })
            assertEquals(inProgress, store.take())

            store.replaceSource(EventSource.SPOTIFY_IMPORT, emptyList())
            assertEquals(listOf("yt:mine"), store.since(0).map { it.trackKey.value })
            assertFailsWith<IllegalArgumentException> { store.replaceSource(EventSource.SPOTIFY_IMPORT, listOf(local)) }
            store.close()
        }

    @Test
    fun sourceRangeCountsOneSource() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            assertNull(store.firstStoredPlayMs())
            assertNull(store.sourceRange(EventSource.SPOTIFY_IMPORT))
            assertNull(store.firstStartedAt(EventSource.LOCAL))
            store.append(event("a", 1_000))
            store.appendAll(listOf(event("b", 7_000, EventSource.SPOTIFY_IMPORT), event("c", 3_000, EventSource.SPOTIFY_IMPORT)))
            assertEquals(SourceRange(2, 3_000, 7_000), store.sourceRange(EventSource.SPOTIFY_IMPORT))
            assertEquals(SourceRange(1, 1_000, 1_000), store.sourceRange(EventSource.LOCAL))
            assertEquals(1_000L, store.firstStartedAt(EventSource.LOCAL))
            assertNull(store.sourceRange(EventSource.LISTENBRAINZ_IMPORT))
            store.close()
        }

    /** Rolling forward after a bad release can run older code on a database a newer release already upgraded. */
    @Test
    fun olderCodeOpensANewerSchemaWithoutLosingHistory() =
        runTest {
            val file = tempDbFile()
            SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).apply {
                append(event("a", 1_000))
                close()
            }
            JdbcSQLiteDriver().open(file.absolutePath).apply {
                execSQL("CREATE TABLE from_a_newer_release (id INTEGER PRIMARY KEY)")
                execSQL("PRAGMA user_version = 99")
                close()
            }

            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            assertEquals(listOf("yt:a"), store.since(0).map { it.trackKey.value })
            store.append(event("b", 2_000))
            assertEquals(2, store.count())
            store.close()
            val version =
                JdbcSQLiteDriver().open(file.absolutePath).let { c ->
                    c
                        .prepare("PRAGMA user_version")
                        .use {
                            it.step()
                            it.getLong(0)
                        }.also { c.close() }
                }
            assertEquals(99L, version, "older code never sets a newer schema's version back")
        }

    /**
     * Imported history carries many plays with the same start time, so a page cursor has to be the
     * whole sort key: on `started_at_ms` alone a page boundary inside one timestamp either repeats
     * those plays forever or skips the rest of them.
     */
    @Test
    fun pagingCoversEveryPlayExactlyOnceAcrossTiedTimestamps() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            // Nine plays at the same instant, then one later, so a page of 2 splits the tie twice.
            store.appendAll((1..9).map { event("tied$it", 5_000, EventSource.SPOTIFY_IMPORT) })
            store.append(event("later", 9_000))

            val seen = ArrayList<String>()
            var at = Long.MIN_VALUE
            var id = Long.MIN_VALUE
            while (true) {
                val page = store.playsAfter(0, at, id, 2)
                if (page.isEmpty()) break
                page.mapTo(seen) { it.trackKey.value }
                at = page.last().startedAtMs
                id = page.last().id
            }

            assertEquals(10, seen.size)
            assertEquals(seen.size, seen.distinct().size, "no play is read twice")
            assertEquals("yt:later", seen.last())
            assertEquals(store.since(0).map { it.trackKey.value }.toSet(), seen.toSet())
            store.close()
        }

    @Test
    fun pagingStartsAtTheWindowAndReportsNewArtistsFromAllHistory() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)

            // Long enough to count as a listen; the base event is a 12-second start, which is not one.
            fun by(
                artist: String,
                id: String,
                at: Long,
            ) = event(id, at).let {
                it.copy(track = it.track.copy(key = TrackKey.youtube(id), artists = listOf(artist)), msPlayed = 180_000)
            }
            store.appendAll(
                listOf(
                    by("Old Favourite", "a", 1_000),
                    by("Old Favourite", "b", 8_000),
                    by("Just Found", "c", 8_000),
                ),
            )

            assertEquals(listOf("yt:b", "yt:c"), store.playsAfter(5_000, Long.MIN_VALUE, Long.MIN_VALUE, 10).map { it.trackKey.value })
            // The old favourite was played before the window, so only one artist is new in it.
            assertEquals(1, store.artistsFirstHeardSince(5_000))
            assertEquals(2, store.artistsFirstHeardSince(0))
            assertEquals(1_000L, store.firstStoredPlayMs())

            // Skipping past an unknown artist does not make them one the listener discovered.
            store.append(by("Barely Sampled", "d", 9_000).let { it.copy(msPlayed = 4_000) })
            assertEquals(1, store.artistsFirstHeardSince(5_000))
            store.close()
        }

    @Test
    fun deleteTracksDeletesMatchingKeysAtomicallyAcrossSources() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            val a = event("a", 1_000)
            // The same song as an import keys it: by name, not by YouTube id.
            val importedA = a.copy(track = a.track.copy(key = TrackKey.fromMeta(a.track.primaryArtist, a.track.title)), source = EventSource.SPOTIFY_IMPORT)
            store.append(a)
            store.append(event("a", 2_000))
            store.append(event("b", 3_000))
            store.replaceSource(EventSource.SPOTIFY_IMPORT, listOf(importedA.copy(startedAtMs = 500)))
            store.appendFeedback(TrackFeedback(track = a.track, kind = TrackFeedbackKind.NOT_INTERESTED, atMs = 4_000))

            val deleted = store.deleteTracks { listeningIdentity(it) == listeningIdentity(a.track) }

            assertEquals(3, deleted)
            assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
            assertNull(store.sourceRange(EventSource.SPOTIFY_IMPORT))
            assertEquals(1, store.feedbackSince(0).size)
            assertEquals(0, store.deleteTracks { false })
            store.close()
        }

    @Test
    fun deleteTracksKeepsAKeyAlsoStoredUnderAnotherSongsName() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            val a = event("abc", 1_000)
            store.append(a)
            // The same upload under a later name, which is another upload's.
            store.append(event("abc", 2_000).let { it.copy(track = it.track.copy(title = "Title xyz")) })
            val b = event("xyz", 3_000)
            store.append(b)

            assertEquals(1, store.deleteTracks { listeningIdentity(it) == listeningIdentity(b.track) })
            assertEquals(listOf("yt:abc", "yt:abc"), store.since(0).map { it.trackKey.value })
            // Named by its key, as the listening page grouped it, the upload goes whole.
            assertEquals(2, store.deleteTracks { it.key == a.track.key || listeningIdentity(it) == listeningIdentity(a.track) })
            assertEquals(0L, store.count())
            store.close()
        }

    @Test
    fun deleteAllPlaysKeepsFeedbackAndPrefsButDropsThePlayInProgress() =
        runTest {
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDbFile().absolutePath)
            store.append(event("a", 1_000))
            store.appendAll(listOf(event("b", 2_000, EventSource.SPOTIFY_IMPORT)))
            // The Metrolist import's state, which keeps a cleared history from coming back.
            store.setPref("metrolist_history_mark_v2", "3:9")
            store.setPref("metrolist_history_cutoff", "1")
            store.setPref("metrolist_history_cleared_at", "5")
            store.appendFeedback(TrackFeedback(track = event("a", 0).track, kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = 3_000))
            val open = event("playing", 4_000).copy(endReason = EndReason.STOPPED)
            store.save(open)

            assertEquals(2, store.deleteAllPlays())

            assertEquals(0L, store.count())
            assertEquals("3:9", store.pref("metrolist_history_mark_v2"))
            assertEquals("1", store.pref("metrolist_history_cutoff"))
            assertEquals("5", store.pref("metrolist_history_cleared_at"))
            assertEquals(1, store.feedbackSince(0).size)
            assertNull(store.take())
            store.close()
        }

    @Test
    fun legacySkipsAreCountedWithoutLoadingWholePlays() =
        runTest {
            val file =
                File.createTempFile("turtle", ".db").apply {
                    delete()
                    deleteOnExit()
                }
            val store = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            fun play(id: String, at: Long, session: String, position: Int, start: StartReason, end: EndReason, version: Int?, source: EventSource = EventSource.LOCAL) =
                event(id, at, source).copy(sessionId = session, position = position, startReason = start, endReason = end, labelVersion = version)

            // Only versioned plays: nothing to repair, answered without reading the plays.
            store.appendAll(listOf(play("v1", 1_000, "s0", 0, StartReason.TAPPED, EndReason.SKIPPED, PlayEvent.LABEL_VERSION)))
            assertEquals(0, store.legacySkipCount())

            store.appendAll(
                listOf(
                    // An old skip whose next song in the session started for an unknown reason: suspect.
                    play("a", 2_000, "s1", 0, StartReason.TAPPED, EndReason.SKIPPED, null),
                    play("b", 3_000, "s1", 1, StartReason.UNKNOWN, EndReason.COMPLETED, null),
                    // An old skip followed by a play that says why it started: a real skip.
                    play("c", 4_000, "s2", 0, StartReason.TAPPED, EndReason.SKIPPED, null),
                    play("d", 5_000, "s2", 1, StartReason.USER_NEXT, EndReason.COMPLETED, null),
                    // The last old skip, with a new session's first play after it: suspect when that one's reason is unknown.
                    play("e", 6_000, "s3", 3, StartReason.TAPPED, EndReason.SKIPPED, null),
                    play("f", 7_000, "s4", 0, StartReason.UNKNOWN, EndReason.COMPLETED, PlayEvent.LABEL_VERSION),
                    // Imports are not this device's plays.
                    play("g", 8_000, "s5", 0, StartReason.TAPPED, EndReason.SKIPPED, null, EventSource.SPOTIFY_IMPORT),
                ),
            )
            val expected = app.turtleplayer.events.HistoryLens.legacySkipCount(store.localPlays())
            assertEquals(2, expected)
            assertEquals(expected, store.legacySkipCount())
            store.close()
        }
}
