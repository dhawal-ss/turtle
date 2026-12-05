package app.turtleplayer.events

import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HistoryLensTest {
    private var nextId = 1L
    private var nextStart = 1_700_000_000_000L

    private fun play(
        session: String,
        position: Int,
        start: StartReason = StartReason.AUTOPLAY,
        end: EndReason = EndReason.COMPLETED,
        msPlayed: Long = if (end == EndReason.SKIPPED) 10_000 else 200_000,
        label: Int? = null,
        source: EventSource = EventSource.LOCAL,
        id: Long = nextId++,
        startedAtMs: Long = nextStart.also { nextStart += 60_000 },
    ) = PlayEvent(
        id = id,
        track = TrackMeta(TrackKey.youtube("t$id"), "Song $id", listOf("Artist $id"), durationMs = 200_000),
        sessionId = session,
        position = position,
        surface = Surface.QUEUE,
        startReason = start,
        endReason = end,
        startedAtMs = startedAtMs,
        msPlayed = msPlayed,
        durationMs = 200_000,
        source = source,
        labelVersion = label,
    )

    private val repair = HistoryLens(repairLegacySkips = true)

    @Test
    fun legacySkipsBeforeAnUnclassifiedChangeReadAsNeutral() {
        // The test phone: 128 quick skips from older builds, 80 of them followed by an unclassified start.
        val events = (0 until 128).flatMap { i ->
            listOf(
                play("s$i", 0, start = StartReason.TAPPED, end = EndReason.SKIPPED),
                play("s$i", 1, start = if (i < 80) StartReason.UNKNOWN else StartReason.USER_NEXT),
            )
        }
        assertEquals(128, events.count { it.isQuickSkip })
        assertEquals(80, HistoryLens.legacySkipCount(events))
        assertEquals(80, repair.repairedCount(events))

        val read = repair.read(events)
        assertEquals(48, read.count { it.isQuickSkip })
        assertEquals(events.size, read.size)
        assertEquals(80, read.count { it.endReason == EndReason.UNKNOWN })
        // Same rows, only the reading changes.
        assertEquals(events.map { it.id }, read.map { it.id })
    }

    @Test
    fun labelledSkipsBackSkipsAndImportsAreUntouched() {
        val events = listOf(
            play("a", 0, end = EndReason.SKIPPED, label = PlayEvent.LABEL_VERSION),
            play("a", 1, start = StartReason.UNKNOWN),
            play("b", 0, end = EndReason.SKIPPED_BACK),
            play("b", 1, start = StartReason.UNKNOWN),
            play("c", 0, end = EndReason.SKIPPED, source = EventSource.SPOTIFY_IMPORT),
            play("c", 1, start = StartReason.UNKNOWN, source = EventSource.SPOTIFY_IMPORT),
        )
        assertEquals(events, repair.read(events))
        assertEquals(0, HistoryLens.legacySkipCount(events))
    }

    @Test
    fun aSkipWithNoNextPlayIsNeutralized() {
        val events = listOf(
            play("a", 0, start = StartReason.TAPPED),
            play("a", 1, end = EndReason.SKIPPED),
        )
        assertEquals(EndReason.UNKNOWN, repair.read(events)[1].endReason)
    }

    @Test
    fun aNextPlayInANewSessionIsFound() {
        val heard = listOf(
            play("a", 3, end = EndReason.SKIPPED),
            play("b", 0, start = StartReason.USER_NEXT),
        )
        assertEquals(EndReason.SKIPPED, repair.read(heard)[0].endReason)

        val unclassified = listOf(
            play("c", 3, end = EndReason.SKIPPED),
            play("d", 0, start = StartReason.UNKNOWN),
        )
        assertEquals(EndReason.UNKNOWN, repair.read(unclassified)[0].endReason)

        // The next row is not the start of a session: its predecessor was never stored.
        val gap = listOf(
            play("e", 3, end = EndReason.SKIPPED),
            play("f", 2, start = StartReason.USER_NEXT),
        )
        assertEquals(EndReason.UNKNOWN, repair.read(gap)[0].endReason)
    }

    @Test
    fun repairOffKeepsEveryLabel() {
        val events = listOf(play("a", 0, end = EndReason.SKIPPED), play("a", 1, start = StartReason.UNKNOWN))
        assertSame(events, HistoryLens().read(events))
        assertEquals(0, HistoryLens().repairedCount(events))
        assertEquals(1, HistoryLens.legacySkipCount(events))
    }

    @Test
    fun resetHidesEverySourceUpToTheWatermarkAndKeepsLaterRows() = runTest {
        val store = InMemoryPlayEventStore()
        store.appendAll(
            listOf(
                play("a", 0, id = 0),
                play("a", 1, id = 0),
                play("x", 0, source = EventSource.SPOTIFY_IMPORT, id = 0),
            ),
        )
        val watermark = store.since(0).maxOf { it.id }
        // After the reset: a new play, and an import whose plays are older than everything else.
        store.append(play("b", 0, id = 0))
        store.appendAll(listOf(play("y", 0, source = EventSource.LASTFM_IMPORT, id = 0, startedAtMs = 1_000L)))

        val lens = HistoryLens(ignoreThroughId = watermark)
        val read = LensedPlayEventStore(store) { lens }.since(0)
        assertEquals(listOf(EventSource.LASTFM_IMPORT, EventSource.LOCAL), read.map { it.source })
        assertEquals(5L, store.count()) // stored history is unchanged
        assertEquals(5, LensedPlayEventStore(store) { HistoryLens() }.since(0).size)
    }

    @Test
    fun aLimitedReadStillSeesTheLastPlaysSuccessor() = runTest {
        val store = InMemoryPlayEventStore()
        store.appendAll(
            listOf(
                play("a", 0, end = EndReason.SKIPPED, id = 0),
                play("a", 1, start = StartReason.USER_NEXT, id = 0),
            ),
        )
        val read = LensedPlayEventStore(store) { repair }.since(0, limit = 1)
        assertEquals(1, read.size)
        assertEquals(EndReason.SKIPPED, read.single().endReason)
    }

    @Test
    fun aLimitedReadAfterAResetStillReturnsLaterPlays() = runTest {
        val store = InMemoryPlayEventStore()
        store.appendAll((0 until 3).map { play("a", it, id = 0) })
        val watermark = store.since(0).maxOf { it.id }
        store.append(play("b", 0, id = 0))
        store.append(play("b", 1, id = 0))

        val read = LensedPlayEventStore(store) { HistoryLens(ignoreThroughId = watermark) }.since(0, limit = 1)
        assertEquals(listOf("b"), read.map { it.sessionId })
    }

    @Test
    fun encodesAndDecodes() {
        for (lens in listOf(HistoryLens(), repair, HistoryLens(ignoreThroughId = 42), HistoryLens(true, 7))) {
            assertEquals(lens, HistoryLens.decode(lens.encode()))
        }
        assertEquals(HistoryLens(), HistoryLens.decode(null))
        assertEquals(HistoryLens(), HistoryLens.decode("garbage"))
    }

    private val songA = TrackMeta(TrackKey.youtube("a1"), "Lullaby", listOf("Sleepy Band - Topic"), durationMs = 200_000, youtubeId = "a1")
    private val songAImported = TrackMeta(TrackKey.fromMeta("Sleepy Band", "Lullaby"), "Lullaby", listOf("Sleepy Band"))
    private val songB = TrackMeta(TrackKey.youtube("b1"), "Anthem", listOf("Loud Band"), durationMs = 200_000, youtubeId = "b1")

    /** A finished play of [track], tagged [detail]. */
    private fun heard(
        track: TrackMeta,
        detail: String? = null,
        source: EventSource = EventSource.LOCAL,
        end: EndReason = EndReason.COMPLETED,
        session: String = "x",
        position: Int = 0,
        start: StartReason = StartReason.TAPPED,
        id: Long = nextId++,
    ) = PlayEvent(
        id = id,
        track = track,
        sessionId = session,
        position = position,
        surface = Surface.QUEUE,
        startReason = start,
        endReason = end,
        startedAtMs = nextStart.also { nextStart += 60_000 },
        msPlayed = if (end == EndReason.SKIPPED) 10_000 else 200_000,
        durationMs = 200_000,
        source = source,
        surfaceDetail = detail,
    )

    @Test
    fun anExcludedSongIsLeftOutAcrossUploadsAndImports() {
        val events = listOf(
            heard(songA),
            heard(songAImported, source = EventSource.SPOTIFY_IMPORT),
            heard(songB),
            heard(songA),
        )
        val lens = HistoryLens(excludedSongs = setOf(listeningIdentity(songA)))
        assertEquals(listOf(songB.key), lens.read(events).map { it.trackKey })
        assertEquals(mapOf(listeningIdentity(songA) to 3), lens.excludedCounts(events))
        assertTrue(lens.dropsRows)
    }

    @Test
    fun anExcludedPlaylistLeavesOutOnlyPlaysTaggedWithIt() {
        val events = listOf(
            heard(songA, "playlist/-/-/pl:P1"),
            heard(songA, "shuffle/cluster/d/pl:P1"),
            heard(songA, "playlist/-/-/pl:P2"),
            heard(songA, "search/-/-"),
            heard(songA, "infinity/familiar"),
            heard(songA, null),
        )
        val lens = HistoryLens(excludedPlaylists = setOf("P1"))
        assertEquals(
            listOf("playlist/-/-/pl:P2", "search/-/-", "infinity/familiar", null),
            lens.read(events).map { it.surfaceDetail },
        )
        assertEquals(mapOf("P1" to 2), lens.excludedCounts(events))
    }

    @Test
    fun playlistOfReadsOnlyAPlaylistRow() {
        assertEquals("P1", HistoryLens.playlistOf("playlist/-/-/pl:P1"))
        assertEquals("P1", HistoryLens.playlistOf("shuffle+ranked@2/cluster/d/pl:P1"))
        assertEquals("pl:P1", HistoryLens.playlistRow("P1"))
        assertNull(HistoryLens.playlistOf(null))
        assertNull(HistoryLens.playlistOf(""))
        assertNull(HistoryLens.playlistOf("playlist/-/-"))
        assertNull(HistoryLens.playlistOf("playlist/-/-/pl:"))
        assertNull(HistoryLens.playlistOf("home-yt/-/-/row1"))
        assertNull(HistoryLens.playlistOf("infinity/familiar"))
        assertNull(HistoryLens.playlistOf("pl:P1"))
    }

    @Test
    fun exclusionsCombineWithTheRepairAndTheReset() {
        val events = listOf(
            heard(songB, session = "s1", position = 0), // before the reset
            // A legacy skip of an excluded song, before an unclassified start: left out, not repaired.
            heard(songA, end = EndReason.SKIPPED, session = "s2", position = 0),
            // A legacy skip with no next play: repaired.
            heard(songB, end = EndReason.SKIPPED, session = "s3", position = 0, start = StartReason.UNKNOWN),
        )
        val lens = HistoryLens(
            repairLegacySkips = true,
            ignoreThroughId = events[0].id,
            excludedSongs = setOf(listeningIdentity(songA)),
        )
        val read = lens.read(events)
        assertEquals(listOf(events[2].id), read.map { it.id })
        assertEquals(EndReason.UNKNOWN, read.single().endReason)
        assertEquals(1, lens.repairedCount(events))
        // The count of what an exclusion covers ignores the reset.
        assertEquals(mapOf(listeningIdentity(songA) to 1), HistoryLens(ignoreThroughId = 99, excludedSongs = setOf(listeningIdentity(songA))).excludedCounts(events))
        assertFalse(HistoryLens(excludedPlaylists = setOf("P1")).isDefault)
        assertFalse(HistoryLens(excludedSongs = setOf("meta:x|y")).isDefault)
        assertEquals(emptyMap(), HistoryLens().excludedCounts(events))
    }

    @Test
    fun aLimitedReadSkipsExcludedRowsAndNewPlaysOfAnExcludedSongAreNotEmitted() = runTest {
        val store = InMemoryPlayEventStore()
        store.appendAll(listOf(heard(songA, id = 0), heard(songA, id = 0), heard(songB, id = 0), heard(songB, id = 0)))
        val lens = HistoryLens(excludedSongs = setOf(listeningIdentity(songA)))
        val lensed = LensedPlayEventStore(store) { lens }
        assertEquals(listOf(songB.key, songB.key), lensed.since(0, limit = 2).map { it.trackKey })

        val next = async(start = CoroutineStart.UNDISPATCHED) { lensed.newEvents.first() }
        store.append(heard(songAImported, source = EventSource.LOCAL, id = 0))
        store.append(heard(songB, id = 0))
        assertEquals(songB.key, next.await().trackKey)
    }
}
