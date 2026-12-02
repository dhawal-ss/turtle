package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.events.imports.PastPlay
import app.turtleplayer.events.imports.PlayerHistoryImporter
import app.turtleplayer.events.listeningIdentity
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDatabaseBuilder
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Upstream's history comes across on a real (temporary) upstream database and our own store. */
@OptIn(ExperimentalTime::class)
class MetrolistHistoryImportTest {
    private val dir = Files.createTempDirectory("metrolist-history-test").toFile()
    private val upstream: MusicDatabase = getDatabaseBuilder(File(dir, "metrolist.db")).build()
    private val store = SqlitePlayEventStore(JdbcSQLiteDriver(), File(dir, "turtle.db").absolutePath)
    private val importer = PlayerHistoryImporter(store, deviceTime)
    private val now = Instant.parse("2026-06-15T12:00:00Z").toEpochMilliseconds()
    // UTC, so history sync's bucket starts are plain midnights here.
    private val history = MetrolistHistoryImport({ upstream }, store, importer, clock = Clock { now }, zone = { TimeZone.UTC })

    @AfterTest
    fun tearDown() {
        upstream.close()
        store.close()
        dir.deleteRecursively()
    }

    private suspend fun upstreamPlay(
        id: String,
        at: LocalDateTime,
        source: String = "LOCAL",
    ): Long {
        upstream.dao().insert(SongEntity(id = id, title = "Title $id", customArtist = "Artist $id", duration = 200))
        return upstream.dao().insert(
            Event(songId = id, timestamp = at, playTime = 120_000, playTimeKnown = source != "YOUTUBE", source = source),
        )
    }

    private fun utc(at: String) = Instant.parse(at).toEpochMilliseconds()

    /** A play Turtle recorded itself. */
    private suspend fun turtlePlay(
        id: String,
        atMs: Long,
    ) = store.append(
        PlayEvent(
            track = TrackMeta(TrackKey.youtube(id), "Title $id", listOf("Artist $id"), durationMs = 200_000, youtubeId = id),
            sessionId = "s-$atMs",
            position = 0,
            surface = Surface.SHELF,
            startReason = StartReason.TAPPED,
            endReason = EndReason.COMPLETED,
            startedAtMs = atMs,
            msPlayed = 200_000,
            durationMs = 200_000,
        ),
    )

    private suspend fun imported(id: String) = store.forTrack(TrackKey.youtube(id)).filter { it.source == EventSource.METROLIST_IMPORT }

    @Test
    fun removingTheSongOfTurtlesFirstPlayDoesNotMoveTheCutoffOrBringItBack() =
        runBlocking {
            val first = utc("2026-01-01T00:00:00Z")
            turtlePlay("s", first)
            turtlePlay("t", utc("2026-01-05T00:00:00Z"))
            upstreamPlay("s", LocalDateTime(2025, 12, 1, 12, 0))
            upstreamPlay("a", LocalDateTime(2025, 12, 2, 12, 0))
            // Upstream's own copies of Turtle's plays.
            upstreamPlay("s", LocalDateTime(2026, 1, 1, 0, 0))
            upstreamPlay("t", LocalDateTime(2026, 1, 5, 0, 0))
            assertTrue(history.runOnce())
            val identity = listeningIdentity(imported("s").single().track)

            // As "Remove from your listening" does it.
            history.forget(identity)
            store.deleteTracks { it.key == TrackKey.youtube("s") }

            assertFalse(history.runOnce(), "the cutoff stays at the first play, so upstream is unchanged")
            assertTrue(imported("s").isEmpty())
            // A Metrolist backup restored later imports again, without the removed song.
            upstreamPlay("b", LocalDateTime(2025, 11, 1, 12, 0))
            assertTrue(history.runOnce())
            assertTrue(imported("s").isEmpty())
            assertEquals(2L, store.sourceRange(EventSource.METROLIST_IMPORT)?.count)
        }

    @Test
    fun aRemovedSongRenamedUpstreamStaysOutOfLaterImports() =
        runBlocking {
            turtlePlay("t", utc("2026-01-05T00:00:00Z"))
            upstreamPlay("s", LocalDateTime(2025, 12, 1, 12, 0))
            upstreamPlay("a", LocalDateTime(2025, 12, 2, 12, 0))
            assertTrue(history.runOnce())
            val identity = listeningIdentity(imported("s").single().track)
            // Upstream's name for the song changes after the import (an edited title).
            upstream.dao().update(SongEntity(id = "s", title = "Title s", customTitle = "Title s (Remastered)", customArtist = "Artist s", duration = 200))

            // As "Remove from your listening" does it, with the stored keys the page grouped.
            history.forget(identity, setOf(TrackKey.youtube("s").value))
            store.deleteTracks { it.key == TrackKey.youtube("s") }

            // A Metrolist backup restored later imports again, without the removed song under its new name.
            upstreamPlay("b", LocalDateTime(2025, 11, 1, 12, 0))
            assertTrue(history.runOnce())
            assertTrue(imported("s").isEmpty())
            assertEquals(2L, store.sourceRange(EventSource.METROLIST_IMPORT)?.count)
        }

    @Test
    fun clearedHistoryIsNotImportedAgainEvenAfterABackupIsRestored() =
        runBlocking {
            turtlePlay("s", utc("2026-01-01T00:00:00Z"))
            upstreamPlay("a", LocalDateTime(2025, 12, 2, 12, 0))
            upstreamPlay("s", LocalDateTime(2026, 1, 1, 0, 0))
            upstreamPlay("t", LocalDateTime(2026, 2, 1, 12, 0))
            assertTrue(history.runOnce())

            // As "Clear listening history" does it.
            history.clear()
            store.deleteAllPlays()

            assertFalse(history.runOnce())
            assertEquals(0L, store.count())
            upstreamPlay("b", LocalDateTime(2025, 11, 1, 12, 0))
            assertFalse(history.runOnce())
            assertEquals(0L, store.count())
        }

    @Test
    fun clearingBeforeTurtleHasPlayedAnythingAlsoStaysCleared() =
        runBlocking {
            upstreamPlay("a", LocalDateTime(2025, 12, 2, 12, 0))
            assertTrue(history.runOnce())
            history.clear()
            store.deleteAllPlays()
            upstreamPlay("b", LocalDateTime(2025, 11, 1, 12, 0))
            assertFalse(history.runOnce())
            assertEquals(0L, store.count())
        }

    @Test
    fun syncedRowsDatedAtABucketThatHoldsTurtlesFirstPlayAreLeftOut() =
        runBlocking {
            turtlePlay("t", utc("2026-05-10T15:00:00Z"))
            upstreamPlay("april", LocalDateTime(2026, 4, 1, 12, 0))
            upstreamPlay("march", LocalDateTime(2026, 3, 1, 0, 0), source = "YOUTUBE")
            // History sync's "This month", "This week" (a Monday) and "This year" rows, which can be
            // Turtle's own plays from after the 10th.
            upstreamPlay("month", LocalDateTime(2026, 5, 1, 0, 0), source = "YOUTUBE")
            upstreamPlay("week", LocalDateTime(2026, 5, 4, 0, 0), source = "YOUTUBE")
            upstreamPlay("year", LocalDateTime(2026, 1, 1, 0, 0), source = "YOUTUBE")

            assertTrue(history.runOnce())
            assertEquals(1, imported("april").size)
            assertEquals(1, imported("march").size)
            assertTrue(imported("month").isEmpty())
            assertTrue(imported("week").isEmpty())
            assertTrue(imported("year").isEmpty())
        }

    @Test
    fun aSecondBackupThatEndsEarlierStillReplacesTheImport() =
        runBlocking {
            upstreamPlay("a", LocalDateTime(2025, 3, 1, 12, 0))
            val latest = upstreamPlay("b", LocalDateTime(2025, 3, 10, 12, 0))
            assertTrue(history.runOnce())
            // Backup B: years of plays, ending a week before the first one did.
            upstream.dao().deleteHistoryIds(listOf(latest))
            upstreamPlay("c", LocalDateTime(2022, 3, 1, 12, 0))
            upstreamPlay("d", LocalDateTime(2025, 3, 3, 12, 0))

            assertTrue(history.runOnce())
            val range = assertNotNull(store.sourceRange(EventSource.METROLIST_IMPORT))
            assertEquals(utc("2022-03-01T12:00:00Z"), range.firstMs)
            assertEquals(utc("2025-03-03T12:00:00Z"), range.lastMs)
            assertEquals(3L, range.count)
            assertFalse(history.runOnce())
        }

    @Test
    fun restoredBackupAfterEmptyFirstLaunchIsImported() =
        runBlocking {
            assertFalse(history.runOnce(), "an empty upstream has nothing to import")
            // A Metrolist backup restored later.
            upstreamPlay("a", LocalDateTime(2025, 3, 1, 12, 0))
            upstreamPlay("b", LocalDateTime(2025, 3, 2, 12, 0))
            upstreamPlay("c", LocalDateTime(2025, 3, 3, 12, 0))
            assertTrue(history.runOnce())
            assertNotNull(store.sourceRange(EventSource.METROLIST_IMPORT))
            assertEquals(3L, store.count())
        }

    @Test
    fun unchangedUpstreamDoesNotReimport() =
        runBlocking {
            upstreamPlay("a", LocalDateTime(2025, 3, 1, 12, 0))
            upstreamPlay("b", LocalDateTime(2025, 3, 2, 12, 0))
            upstreamPlay("c", LocalDateTime(2025, 3, 3, 12, 0))
            assertTrue(history.runOnce())
            assertFalse(history.runOnce(), "the mark matches, so nothing is read again")
            upstreamPlay("d", LocalDateTime(2025, 2, 1, 12, 0))
            assertTrue(history.runOnce())
            assertEquals(4L, store.count(), "the re-run replaces the import, without duplicates")
        }

    @Test
    fun youTubeResyncAloneDoesNotTriggerARun() =
        runBlocking {
            upstreamPlay("a", LocalDateTime(2025, 3, 1, 12, 0))
            upstreamPlay("b", LocalDateTime(2025, 3, 2, 12, 0))
            assertTrue(history.runOnce())
            upstreamPlay("y", LocalDateTime(2025, 3, 1, 0, 0), source = "YOUTUBE")
            assertFalse(history.runOnce())
            assertEquals(2L, store.count())
        }

    @Test
    fun upstreamPlaysAfterTurtlesFirstPlayAreIgnored() =
        runBlocking {
            val first = utc("2026-01-01T00:00:00Z")
            store.append(
                PlayEvent(
                    track = TrackMeta(TrackKey.youtube("t"), "Turtle", listOf("Artist t"), durationMs = 200_000, youtubeId = "t"),
                    sessionId = "s1",
                    position = 0,
                    surface = Surface.SHELF,
                    startReason = StartReason.TAPPED,
                    endReason = EndReason.COMPLETED,
                    startedAtMs = first,
                    msPlayed = 200_000,
                    durationMs = 200_000,
                ),
            )
            upstreamPlay("a", LocalDateTime(2026, 1, 2, 12, 0))
            upstreamPlay("b", LocalDateTime(2026, 2, 2, 12, 0))
            assertFalse(history.runOnce())
            assertNull(store.sourceRange(EventSource.METROLIST_IMPORT))
        }

    @Test
    fun timestampsDecodeAsUtc() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
            runBlocking {
                upstreamPlay("a", LocalDateTime(2025, 3, 1, 12, 0))
                assertTrue(history.runOnce())
                assertEquals(utc("2025-03-01T12:00:00Z"), store.sourceRange(EventSource.METROLIST_IMPORT)?.firstMs)
            }
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun legacyShiftedImportIsCorrectedOnce() =
        runBlocking {
            // What the old decoder stored in IST: upstream's UTC wall time read as local, 5h30m early.
            val shift = (5 * 60 + 30) * 60_000L
            val times = listOf("2025-03-01T12:00:00Z", "2025-03-02T12:00:00Z", "2025-03-03T12:00:00Z").map(::utc)
            val legacy = times.mapIndexed { i, at ->
                PastPlay(TrackMeta(TrackKey.youtube("s$i"), "Title s$i", listOf("Artist s$i"), durationMs = 200_000, youtubeId = "s$i"), at - shift, 120_000)
            }
            assertTrue(importer.import(legacy, now).committed)
            store.setPref("metrolist_history_imported_before", now.toString())
            upstreamPlay("s0", LocalDateTime(2025, 3, 1, 12, 0))
            upstreamPlay("s1", LocalDateTime(2025, 3, 2, 12, 0))
            upstreamPlay("s2", LocalDateTime(2025, 3, 3, 12, 0))

            assertTrue(history.runOnce(), "the corrected range shrinks, but the first run may replace it")
            assertEquals(times.first(), store.sourceRange(EventSource.METROLIST_IMPORT)?.firstMs)
            assertEquals(3L, store.count())
            assertFalse(history.runOnce())
        }
}
