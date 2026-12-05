package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.LensedPlayEventStore
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.events.listeningIdentity
import app.turtleplayer.taste.ExplorationState
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.db.JdbcSQLiteDriver
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TasteHistoryLensTest {
    private val t0 = 1_793_577_600_000L

    private fun play(
        id: String,
        at: Long,
        session: String,
        position: Int,
        start: StartReason = StartReason.AUTOPLAY,
        end: EndReason = EndReason.COMPLETED,
        msPlayed: Long = 200_000,
        source: EventSource = EventSource.LOCAL,
        detail: String? = null,
    ) = PlayEvent(
        track = TrackMeta(TrackKey.youtube(id), "t$id", listOf("Artist $id"), durationMs = 200_000, youtubeId = id),
        sessionId = session,
        position = position,
        surface = Surface.QUEUE,
        startReason = start,
        endReason = end,
        startedAtMs = at,
        msPlayed = msPlayed,
        durationMs = 200_000,
        source = source,
        surfaceDetail = detail,
    )

    private fun tempDb() =
        File.createTempFile("turtle", ".db").apply {
            delete()
            deleteOnExit()
        }

    @Test
    fun repairAndResetChangeOnlyHowTasteReadsHistoryAndBothUndo() =
        runTest {
            val file = tempDb()
            val db = SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath)
            // An older build: a replaced queue read as a quick skip of "x", three times.
            db.appendAll(
                (1..3).flatMap { d ->
                    val at = t0 - d * DAY_MS
                    listOf(
                        play("x", at, "s$d", 0, start = StartReason.TAPPED, end = EndReason.SKIPPED, msPlayed = 5_000),
                        play("y", at + 5_000, "s$d", 1, start = StartReason.UNKNOWN),
                    )
                },
            )
            val stored = db.since(0)
            val taste =
                TasteEngine(
                    LensedPlayEventStore(db) { HistoryLens.decode(db.pref(PREF_HISTORY_LENS)) },
                    InMemoryEmbeddingStore(),
                    InMemoryTrackCatalog(emptyList()),
                    clock = Clock { t0 },
                )
            val lens = TasteHistoryLens(db, taste)
            val x = TrackKey.youtube("x")

            assertEquals(TasteRepairState(repairOlderSkips = false, olderSkips = 3, reset = false), lens.load())
            assertTrue(taste.profile().tracks.getValue(x).affinity < 0)

            assertTrue(lens.setRepairOlderSkips(true))
            assertFalse(lens.setRepairOlderSkips(true))
            taste.refresh()
            assertEquals(0.0, taste.profile().tracks.getValue(x).affinity)
            assertTrue(lens.state.value.repairOlderSkips)

            // Reset: everything stored so far stops counting, exploration starts fresh; later plays count.
            val learned = ExplorationState(alpha = 6.0, beta = 2.0)
            taste.setExploration(learned)
            assertTrue(lens.reset())
            assertFalse(lens.reset())
            assertEquals(ExplorationState(), taste.explorationState)
            db.append(play("z", t0 - 1_000, "s9", 0))
            taste.refresh()
            assertEquals(setOf(TrackKey.youtube("z")), taste.profile().tracks.keys)
            assertTrue(lens.state.value.reset)

            // Saved: a new run reads the same options.
            assertEquals(TasteRepairState(repairOlderSkips = true, olderSkips = 3, reset = true), TasteHistoryLens(db, taste).load())

            assertTrue(lens.undoReset())
            assertFalse(lens.undoReset())
            assertEquals(learned, taste.explorationState)
            taste.refresh()
            assertEquals(setOf("x", "y", "z").map(TrackKey::youtube).toSet(), taste.profile().tracks.keys)
            assertEquals(0.0, taste.profile().tracks.getValue(x).affinity) // the repair stays on

            assertTrue(lens.setRepairOlderSkips(false))
            taste.refresh()
            assertTrue(taste.profile().tracks.getValue(x).affinity < 0)

            // Stored history was never changed.
            assertEquals(stored, db.since(0).filter { it.trackKey != TrackKey.youtube("z") })
            assertEquals(TasteRepairState(olderSkips = 3), lens.state.value)
            db.close()
        }

    @Test
    fun importsAddedAfterAResetStillCount() =
        runTest {
            val db = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDb().absolutePath)
            db.append(play("before", t0 - 2 * DAY_MS, "s1", 0))
            val taste =
                TasteEngine(
                    LensedPlayEventStore(db) { HistoryLens.decode(db.pref(PREF_HISTORY_LENS)) },
                    InMemoryEmbeddingStore(),
                    InMemoryTrackCatalog(emptyList()),
                    clock = Clock { t0 },
                )
            val lens = TasteHistoryLens(db, taste)
            assertTrue(lens.reset())
            // Imported after the reset, with plays older than it.
            db.appendAll(listOf(play("imported", t0 - 3 * DAY_MS, "i1", 0, source = EventSource.SPOTIFY_IMPORT)))
            taste.refresh()
            assertEquals(setOf(TrackKey.youtube("imported")), taste.profile().tracks.keys)
            assertNull(taste.profile().tracks[TrackKey.youtube("before")])
            db.close()
        }

    @Test
    fun dontLearnFromThisIsSavedCountedUndoneAndOutlivesAReset() =
        runTest {
            val db = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDb().absolutePath)
            db.appendAll(
                listOf(
                    play("a", t0 - 3 * DAY_MS, "s1", 0),
                    play("a", t0 - 2 * DAY_MS, "s2", 0),
                    play("b", t0 - 2 * DAY_MS + 5_000, "s2", 1, detail = "playlist/-/-/pl:P1"),
                    play("c", t0 - DAY_MS, "s3", 0),
                ),
            )
            val taste =
                TasteEngine(
                    LensedPlayEventStore(db) { readHistoryLens(db) },
                    InMemoryEmbeddingStore(),
                    InMemoryTrackCatalog(emptyList()),
                    clock = Clock { t0 },
                )
            val lens = TasteHistoryLens(db, taste)
            val keyA = listeningIdentity(play("a", 0, "x", 0).track)
            val songA = NotLearnedEntry(NotLearnedKind.SONG, keyA, "ta", "Artist a")

            assertEquals(2, lens.stopLearning(songA))
            assertNull(lens.stopLearning(songA), "already left out")
            assertEquals(setOf(keyA), lens.lens().excludedSongs)
            assertEquals(1, lens.stopLearning(NotLearnedEntry(NotLearnedKind.PLAYLIST, "P1", "Kids")))
            // Newest first, each with the plays it leaves out.
            assertEquals(listOf("P1", keyA), lens.notLearned.value.map { it.key })
            assertEquals(listOf<Int?>(1, 2), lens.notLearned.value.map { it.leftOut })
            taste.refresh()
            assertEquals(setOf(TrackKey.youtube("c")), taste.profile().tracks.keys)
            assertEquals(4, db.since(0).size, "stored history is unchanged")

            // A reset and its undo keep the choices.
            assertTrue(lens.reset())
            assertTrue(lens.undoReset())
            assertEquals(setOf(keyA), lens.lens().excludedSongs)
            assertEquals(setOf("P1"), lens.lens().excludedPlaylists)

            // A new run reads them back; startup's read does not count, the settings' does.
            val again = TasteHistoryLens(db, taste)
            again.loadNotLearned()
            assertEquals(listOf<Int?>(null, null), again.notLearned.value.map { it.leftOut })
            again.load()
            assertEquals(listOf<Int?>(1, 2), again.notLearned.value.map { it.leftOut })

            assertTrue(again.learnAgain(NotLearnedKind.SONG, keyA))
            assertFalse(again.learnAgain(NotLearnedKind.SONG, keyA))
            assertEquals(listOf("P1"), again.notLearned.value.map { it.key })
            taste.refresh()
            assertEquals(setOf("a", "c").map(TrackKey::youtube).toSet(), taste.profile().tracks.keys)
            db.close()
        }

    @Test
    fun aDamagedRecordLeavesNothingOut() =
        runTest {
            val db = SqlitePlayEventStore(JdbcSQLiteDriver(), tempDb().absolutePath)
            db.setPref(PREF_NOT_LEARNED, "garbage\nSONG\tk\tt\t\t")
            assertEquals(HistoryLens(), readHistoryLens(db))
            // Unknown kinds and empty keys are skipped; the rest still applies.
            db.setPref(PREF_NOT_LEARNED, "turtle-not-learned 1\nWHAT\tk\tt\t\t\nSONG\t\tt\t\t\nPLAYLIST\tP1\tt\t\t\ntorn")
            assertEquals(HistoryLens(excludedPlaylists = setOf("P1")), readHistoryLens(db))
            db.close()
        }
}
