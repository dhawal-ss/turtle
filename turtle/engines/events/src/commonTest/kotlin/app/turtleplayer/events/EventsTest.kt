package app.turtleplayer.events

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.imports.ExportFile
import app.turtleplayer.events.imports.ListenBrainzHistoryImporter
import app.turtleplayer.events.imports.PastPlay
import app.turtleplayer.events.imports.PlayerHistoryImporter
import app.turtleplayer.events.imports.SpotifyHistoryImporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeClock(var now: Long = 1_700_000_000_000L) : Clock {
    override fun nowMs() = now
    fun advance(ms: Long) {
        now += ms
    }
}

private fun track(id: String, durationMs: Long = 200_000) =
    TrackMeta(TrackKey.youtube(id), "Song $id", listOf("Artist $id"), durationMs = durationMs)

class ListeningSessionTrackerTest {
    @Test
    fun infersEndReasonsAndExcludesPausedTime() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.SEARCH))
        clock.advance(10_000)
        tracker.onSignal(PlaybackSignal.PlayingChanged(false))
        clock.advance(60_000) // paused: must not count
        tracker.onSignal(PlaybackSignal.PlayingChanged(true))
        clock.advance(5_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.USER_NEXT, Surface.AUTOPLAY))
        clock.advance(200_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("c"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(1_000)
        tracker.flush()

        val events = store.since(0)
        assertEquals(listOf("yt:a", "yt:b", "yt:c"), events.map { it.trackKey.value })
        val a = events[0]
        assertEquals(15_000, a.msPlayed)
        assertEquals(EndReason.SKIPPED, a.endReason)
        assertTrue(a.isQuickSkip)
        assertEquals(EndReason.COMPLETED, events[1].endReason)
        assertTrue(events[1].isFinished)
        assertEquals(listOf(0, 1, 2), events.map { it.position })
        assertEquals(1, events.map { it.sessionId }.distinct().size)
    }

    @Test
    fun longGapStartsNewSessionAndRestartIsReplay() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.SEARCH))
        clock.advance(150_000)
        tracker.onSignal(PlaybackSignal.Seeked(150_000, 0))
        tracker.onSignal(PlaybackSignal.Feedback(FeedbackKind.LIKED))
        clock.advance(30_000)
        tracker.onSignal(PlaybackSignal.TrackEnded(EndReason.STOPPED))
        clock.advance(2 * 60 * 60_000L)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.TAPPED, Surface.SHELF))
        tracker.flush()

        val (a, b) = store.since(0)
        assertTrue(a.replayed)
        assertTrue(a.liked)
        assertEquals(1, a.seeks)
        assertTrue(a.sessionId != b.sessionId)
        assertEquals(0, b.position)
    }

    @Test
    fun trackRestoredPausedCountsOnlyListeningTime() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        // Restored paused at launch, then left alone for an hour before playing 40 s.
        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.RESUMED, Surface.QUEUE, playing = false))
        clock.advance(60 * 60_000L)
        tracker.onSignal(PlaybackSignal.PlayingChanged(true))
        clock.advance(40_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.USER_NEXT, Surface.QUEUE))
        tracker.flush()

        val a = store.since(0).first()
        assertEquals(40_000, a.msPlayed)
        assertEquals(EndReason.SKIPPED, a.endReason)
        assertFalse(a.isFinished)
    }

    @Test
    fun trackThatNeverPlayedIsNotRecorded() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("restored"), StartReason.RESUMED, Surface.QUEUE, playing = false))
        clock.advance(20 * 60_000L)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.TAPPED, Surface.SEARCH))
        clock.advance(10_000)
        tracker.flush()

        assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
    }

    @Test
    fun choosingSomethingElseIsNotASkip() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(15_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("album"), StartReason.TAPPED, Surface.ALBUM))
        clock.advance(195_000)
        // Next pressed in the outro: a finish, not a skip.
        tracker.onSignal(PlaybackSignal.TrackStarted(track("c"), StartReason.USER_NEXT, Surface.QUEUE))
        tracker.flush()

        val (a, album) = store.since(0)
        assertEquals(EndReason.STOPPED, a.endReason)
        assertFalse(a.isQuickSkip)
        assertEquals(EndReason.COMPLETED, album.endReason)
    }

    @Test
    fun unclassifiedChangeIsNotASkip() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(10_000)
        // Changed from Android Auto with no queue to tell a jump from the next button.
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.UNKNOWN, Surface.QUEUE))
        clock.advance(190_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("c"), StartReason.UNKNOWN, Surface.QUEUE))
        tracker.flush()

        val (a, b) = store.since(0)
        assertEquals(EndReason.UNKNOWN, a.endReason)
        assertFalse(a.isQuickSkip)
        assertEquals(EndReason.COMPLETED, b.endReason)
    }

    @Test
    fun longPauseMidTrackStartsNewSession() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val tracker = ListeningSessionTracker(store, clock)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(30_000)
        tracker.onSignal(PlaybackSignal.PlayingChanged(false))
        clock.advance(3 * 60 * 60_000L)
        tracker.onSignal(PlaybackSignal.PlayingChanged(true))
        clock.advance(170_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        tracker.flush()

        val (a, b) = store.since(0)
        assertEquals(200_000, a.msPlayed)
        assertTrue(a.sessionId != b.sessionId)
    }

    @Test
    fun playInProgressSurvivesARestart() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        val before = ListeningSessionTracker(store, clock, checkpoint = saved)

        before.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(200_000)
        before.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(60_000)
        before.checkpoint()
        // The app is killed here; "b" was never closed.

        val after = ListeningSessionTracker(store, clock, checkpoint = saved)
        val recovered = after.recover()
        assertEquals("yt:b", recovered?.trackKey?.value)
        assertEquals(60_000, recovered?.msPlayed)
        assertEquals(EndReason.STOPPED, recovered?.endReason)
        assertEquals(listOf("yt:a", "yt:b"), store.since(0).map { it.trackKey.value })
        // Recovered once only.
        assertEquals(null, after.recover())
    }

    @Test
    fun closedPlayIsNeverRecoveredTwice() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(100_000)
        tracker.checkpoint()
        clock.advance(100_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        // Killed before "b" was checkpointed: nothing may be recovered, since "a" is already stored.

        assertEquals(null, ListeningSessionTracker(store, clock, checkpoint = saved).recover())
        assertEquals(listOf("yt:a"), store.since(0).map { it.trackKey.value })
    }

    @Test
    fun pausedHistoryRecordsNoPlays() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved, recording = { false })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.SEARCH))
        clock.advance(60_000)
        tracker.checkpoint()
        assertEquals(null, saved.take())
        clock.advance(140_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(10_000)
        tracker.flush()

        assertEquals(0L, store.count())
    }

    @Test
    fun pauseToggledMidPlayDropsThatPlay() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(30_000)
        paused = true // turned on while "a" plays
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.USER_NEXT, Surface.QUEUE))
        clock.advance(30_000)
        paused = false // turned off while "b" plays
        // Played again with history on: stored, but not a replay, since the paused play was never recorded.
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(200_000)
        tracker.flush()

        val events = store.since(0)
        assertEquals(listOf("yt:b"), events.map { it.trackKey.value })
        assertFalse(events.single().replayed)
    }

    @Test
    fun droppedPlayIsNotRecoveredAfterARestart() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved, recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        tracker.checkpoint() // "a" saved while recording
        paused = true
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.USER_NEXT, Surface.QUEUE))
        // Killed before the next periodic checkpoint, then reopened with history on again.
        paused = false

        assertEquals(null, ListeningSessionTracker(store, clock, checkpoint = saved, recording = { !paused }).recover())
        assertEquals(0L, store.count())
    }

    @Test
    fun playSavedBeforePausingIsDiscardedIfTheAppRestartsPaused() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        val before = ListeningSessionTracker(store, clock, checkpoint = saved)

        before.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        before.checkpoint()
        // Killed; the listener paused history before the app came back.

        val after = ListeningSessionTracker(store, clock, checkpoint = saved, recording = { false })
        assertEquals(null, after.recover())
        assertEquals(0L, store.count())
        assertEquals(null, saved.take()) // discarded, not kept for a later launch
    }

    @Test
    fun pauseAndResumeWithinOnePlayDropsIt() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(30_000)
        paused = true
        tracker.onHistoryPaused()
        clock.advance(20_000) // a private stretch
        paused = false
        clock.advance(150_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(200_000)
        tracker.flush()

        assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
    }

    @Test
    fun pauseSeenOnlyByACheckpointDropsThePlay() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, checkpoint = MemoryCheckpoint(), recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(30_000)
        paused = true
        tracker.checkpoint()
        paused = false
        clock.advance(170_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(200_000)
        tracker.flush()

        assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
    }

    @Test
    fun pauseSeenOnlyByASignalDropsThePlay() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(30_000)
        paused = true
        tracker.onSignal(PlaybackSignal.PlayingChanged(false))
        clock.advance(5_000)
        tracker.onSignal(PlaybackSignal.PlayingChanged(true))
        paused = false
        clock.advance(170_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(200_000)
        tracker.flush()

        assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
    }

    @Test
    fun pausingClearsTheCheckpointAndResumeDoesNotRestoreIt() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        var paused = false
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved, recording = { !paused })

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        tracker.checkpoint() // "a" saved while recording
        paused = true
        tracker.onHistoryPaused()
        paused = false
        clock.advance(10_000)
        tracker.checkpoint() // history is back on, but "a" stays dropped
        // Killed here, then reopened with history on.

        assertEquals(null, ListeningSessionTracker(store, clock, checkpoint = saved, recording = { !paused }).recover())
        assertEquals(0L, store.count())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun clearWaitsForInflightCheckpointAndSuppressesActivePlay() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = GatedCheckpoint()
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        val periodic = launch { tracker.checkpoint() }
        runCurrent()
        val clear = launch { tracker.clearHistory() }
        runCurrent()
        saved.gate.complete(Unit)
        periodic.join()
        clear.join()
        tracker.checkpoint()
        tracker.flush()
        assertEquals(null, saved.play)
        assertEquals(0L, store.count())
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        tracker.flush()
        assertEquals(1L, store.count())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun staleCheckpointCannotOverwriteANewerSave() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = GatedCheckpoint()
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(60_000)
        // A periodic checkpoint snapshots "a", then its write is slow...
        val periodic = launch { tracker.checkpoint() }
        runCurrent()
        // ...while "a" ends, is stored, and its checkpoint is replaced.
        val ended = launch { tracker.onSignal(PlaybackSignal.TrackEnded(EndReason.COMPLETED)) }
        runCurrent()
        saved.gate.complete(Unit)
        periodic.join()
        ended.join()

        assertEquals(null, saved.play)
        assertEquals(1L, store.count())
        // Killed now: nothing is recovered, so "a" is never stored twice.
        assertEquals(null, ListeningSessionTracker(store, clock, checkpoint = saved).recover())
        assertEquals(1L, store.count())
    }

    @Test
    fun trackerLabelsNewPlaysAndRecoveryKeepsTheLabel() = runTest {
        val clock = FakeClock()
        val store = InMemoryPlayEventStore()
        val saved = MemoryCheckpoint()
        val tracker = ListeningSessionTracker(store, clock, checkpoint = saved)

        tracker.onSignal(PlaybackSignal.TrackStarted(track("a"), StartReason.TAPPED, Surface.QUEUE))
        clock.advance(200_000)
        tracker.onSignal(PlaybackSignal.TrackStarted(track("b"), StartReason.AUTOPLAY, Surface.AUTOPLAY))
        clock.advance(60_000)
        tracker.checkpoint()

        val recovered = ListeningSessionTracker(store, clock, checkpoint = saved).recover()
        assertEquals(PlayEvent.LABEL_VERSION, recovered?.labelVersion)
        assertEquals(listOf(PlayEvent.LABEL_VERSION, PlayEvent.LABEL_VERSION), store.since(0).map { it.labelVersion })
    }
}

/** A checkpoint whose first save waits for [gate]: a slow write that a newer save could overtake. */
private class GatedCheckpoint : OpenPlayCheckpoint {
    val gate = CompletableDeferred<Unit>()
    var play: PlayEvent? = null
    private var first = true

    override suspend fun save(play: PlayEvent?) {
        if (first) {
            first = false
            gate.await()
        }
        this.play = play
    }

    override suspend fun take(): PlayEvent? = play.also { play = null }
}

private class MemoryCheckpoint : OpenPlayCheckpoint {
    private var play: PlayEvent? = null

    override suspend fun save(play: PlayEvent?) {
        this.play = play
    }

    override suspend fun take(): PlayEvent? = play.also { play = null }
}

class HistoryImportTest {
    // Reduced from a real Extended Streaming History export (identifying fields removed).
    private val extended = """
        [
          {"ts":"2024-03-01T20:03:30Z","platform":"android","ms_played":210000,"conn_country":"DE",
           "master_metadata_track_name":"Blinding Lights","master_metadata_album_artist_name":"The Weeknd",
           "master_metadata_album_album_name":"After Hours","spotify_track_uri":"spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
           "episode_name":null,"reason_start":"clickrow","reason_end":"trackdone","shuffle":false,"skipped":false},
          {"ts":"2024-03-01T20:03:42Z","platform":"android","ms_played":12000,
           "master_metadata_track_name":"Save Your Tears","master_metadata_album_artist_name":"The Weeknd",
           "master_metadata_album_album_name":"After Hours","spotify_track_uri":"spotify:track:5QO79kh1waicV47BqGRL3g",
           "reason_start":"trackdone","reason_end":"fwdbtn","shuffle":false,"skipped":true},
          {"ts":"2024-03-01T20:40:00Z","ms_played":1800000,"master_metadata_track_name":null,
           "master_metadata_album_artist_name":null,"episode_name":"Some Podcast Episode",
           "reason_start":"clickrow","reason_end":"endplay"},
          {"ts":"2024-03-02T09:00:00Z","ms_played":180000,"master_metadata_track_name":"Blinding Lights (Official Audio)",
           "master_metadata_album_artist_name":"The Weeknd","reason_start":"clickrow","reason_end":"trackdone","unknown_new_field":1}
        ]
    """.trimIndent()

    @Test
    fun importsExtendedHistoryWithReasonsAndSessions() = runTest {
        val store = InMemoryPlayEventStore()
        val report = SpotifyHistoryImporter(store).import(
            listOf(
                ExportFile("Spotify Extended Streaming History/Streaming_History_Audio_2024.json", extended),
                ExportFile("Spotify Extended Streaming History/ReadMeFirst_ExtendedStreamingHistory.pdf", ""),
            ),
        )
        assertEquals(3, report.plays)
        assertEquals(1, report.rowsIgnored)
        assertEquals(1, report.filesSkipped.size)
        assertEquals(2, report.distinctTracks) // both "Blinding Lights" uploads share one key

        val events = store.since(0)
        assertEquals(EndReason.COMPLETED, events[0].endReason)
        assertEquals(StartReason.TAPPED, events[0].startReason)
        assertTrue(events[1].isQuickSkip)
        assertEquals(events[0].sessionId, events[1].sessionId)
        assertTrue(events[2].sessionId != events[1].sessionId)
        assertEquals(20, events[0].context?.hour)
        assertEquals(5, events[0].context?.weekday) // 1 March 2024 was a Friday
        // ts is the end of the play, so the start is ts - ms_played.
        assertEquals(1709323410000L - 210_000, events[0].startedAtMs)
    }

    @Test
    fun reimportReplacesInsteadOfDuplicating() = runTest {
        val store = InMemoryPlayEventStore()
        val importer = SpotifyHistoryImporter(store)
        val file = ExportFile("Streaming_History_Audio_2024.json", extended)
        importer.import(listOf(file))
        importer.import(listOf(file))
        assertEquals(3, store.count())
    }

    @Test
    fun importsAccountDataFormat() = runTest {
        val store = InMemoryPlayEventStore()
        val text = """[{"endTime":"2024-05-01 21:14","artistName":"Kino","trackName":"Группа крови","msPlayed":250000},
            {"endTime":"2024-05-01 21:20","artistName":"Unknown Artist","trackName":"Unknown Track","msPlayed":1000}]"""
        val report = SpotifyHistoryImporter(store).import(listOf(ExportFile("StreamingHistory_music_0.json", text)))
        assertEquals(1, report.plays)
        assertEquals(TrackKey.fromMeta("Kino", "Gruppa krovi"), store.since(0).single().trackKey)
    }

    @Test
    fun importsListenBrainzJsonLines() = runTest {
        val store = InMemoryPlayEventStore()
        val text = """
            {"listened_at":1700000000,"track_metadata":{"artist_name":"Radiohead","track_name":"Reckoner","release_name":"In Rainbows","additional_info":{"duration_ms":290000},"mbid_mapping":{"recording_mbid":"ABC-123"}}}
            {"listened_at":1700000400,"track_metadata":{"artist_name":"Radiohead","track_name":"Nude"}}
            {"listened_at":1700000800,"track_metadata":{}}
        """.trimIndent()
        val report = ListenBrainzHistoryImporter(store).import(listOf(ExportFile("listens.jsonl", text)))
        assertEquals(2, report.plays)
        assertEquals(1, report.rowsIgnored)
        val first = store.since(0).first()
        assertEquals(TrackKey.mbid("abc-123"), first.trackKey)
        assertTrue(first.isFinished)
        assertFalse(first.isQuickSkip)
    }
}

class PlayerHistoryImportTest {
    @Test
    fun importsOnlyPlaysBeforeTurtleStartedAndOnce() = runTest {
        val store = InMemoryPlayEventStore()
        val t0 = 1_700_000_000_000L
        val importer = PlayerHistoryImporter(store, LocalTimeResolver.fixedOffset())
        val plays = listOf(
            PastPlay(track("finished"), t0, playedMs = 190_000),
            PastPlay(track("stopped"), t0 + 200_000, playedMs = 20_000),
            PastPlay(track("synced"), t0 + 3 * 60 * 60_000L, playedMs = null),
            // Recorded by Metrolist after Turtle's first play: Turtle has it already.
            PastPlay(track("afterTurtle"), t0 + 10 * 60 * 60_000L, playedMs = 200_000),
        )
        val report = importer.import(plays, before = t0 + 5 * 60 * 60_000L)
        val events = store.since(0)
        assertEquals(listOf("yt:finished", "yt:stopped", "yt:synced"), events.map { it.trackKey.value })
        assertEquals(1, report.rowsIgnored)
        assertTrue(events[0].isFinished)
        assertEquals(EndReason.STOPPED, events[1].endReason)
        assertFalse(events[1].endReason.isSkip)
        assertTrue(events[2].isListen && !events[2].isFinished)
        assertEquals(events[0].sessionId, events[1].sessionId)
        assertTrue(events[1].sessionId != events[2].sessionId)
        assertTrue(events.all { it.source == EventSource.METROLIST_IMPORT })

        importer.import(plays, before = t0 + 5 * 60 * 60_000L)
        assertEquals(3, store.count())
    }
}

class PlayDeletionTest {
    private fun play(meta: TrackMeta, atMs: Long, source: EventSource = EventSource.LOCAL) =
        PlayEvent(
            track = meta,
            sessionId = "s",
            position = 0,
            surface = Surface.SEARCH,
            startReason = StartReason.TAPPED,
            endReason = EndReason.COMPLETED,
            startedAtMs = atMs,
            msPlayed = 200_000,
            durationMs = 200_000,
            source = source,
        )

    @Test
    fun deleteTracksRemovesEveryPlayOfMatchingKeysFromEverySourceAndKeepsTheRestAndFeedback() = runTest {
        val store = InMemoryPlayEventStore()
        val a = track("a")
        // The same song as an import keys it: by name, not by YouTube id.
        val importedA = TrackMeta(TrackKey.fromMeta(a.primaryArtist, a.title), a.title, a.artists)
        store.append(play(a, 1_000))
        store.append(play(a, 2_000))
        store.append(play(track("b"), 3_000))
        store.replaceSource(EventSource.SPOTIFY_IMPORT, listOf(play(importedA, 500, EventSource.SPOTIFY_IMPORT)))
        store.appendFeedback(TrackFeedback(track = a, kind = TrackFeedbackKind.NOT_INTERESTED, atMs = 4_000))

        val deleted = store.deleteTracks { listeningIdentity(it) == listeningIdentity(a) }

        assertEquals(3, deleted)
        assertEquals(listOf("yt:b"), store.since(0).map { it.trackKey.value })
        assertEquals(1, store.feedbackSince(0).size)
    }

    @Test
    fun deleteTracksKeepsAKeyAlsoStoredUnderAnotherSongsName() = runTest {
        val store = InMemoryPlayEventStore()
        val songA = TrackMeta(TrackKey.youtube("abc"), "Song A", listOf("Artist"))
        val songB = TrackMeta(TrackKey.youtube("xyz"), "Song B", listOf("Artist"))
        store.append(play(songA, 1_000))
        // The same upload under a later name, which is another song's.
        store.append(play(songA.copy(title = "Song B"), 2_000))
        store.append(play(songB, 3_000))

        assertEquals(1, store.deleteTracks { listeningIdentity(it) == listeningIdentity(songB) })
        assertEquals(listOf("yt:abc", "yt:abc"), store.since(0).map { it.trackKey.value })
        // Named by its key, as the listening page grouped it, the upload goes whole.
        assertEquals(2, store.deleteTracks { it.key == songA.key || listeningIdentity(it) == listeningIdentity(songA) })
        assertEquals(0L, store.count())
    }

    @Test
    fun deleteAllPlaysEmptiesPlaysButKeepsFeedback() = runTest {
        val store = InMemoryPlayEventStore()
        store.append(play(track("a"), 1_000))
        store.replaceSource(EventSource.SPOTIFY_IMPORT, listOf(play(track("b"), 500, EventSource.SPOTIFY_IMPORT)))
        store.appendFeedback(TrackFeedback(track = track("a"), kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = 2_000))
        val before = store.count()

        assertEquals(before.toInt(), store.deleteAllPlays())
        assertEquals(0L, store.count())
        assertEquals(1, store.feedbackSince(0).size)
    }
}

class TrackFeedbackStoreTest {
    @Test
    fun feedbackIsKeptApartFromPlaysOldestFirst() = runTest {
        val store = InMemoryPlayEventStore()
        store.appendFeedback(TrackFeedback(track = track("b"), kind = TrackFeedbackKind.NOT_INTERESTED, atMs = 2_000))
        val id = store.appendFeedback(TrackFeedback(track = track("a"), kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = 1_000, detail = "PL1"))
        assertTrue(id > 0)
        assertEquals(listOf("yt:a", "yt:b"), store.feedbackSince(0).map { it.track.key.value })
        assertEquals("PL1", store.feedbackSince(0).first().detail)
        assertEquals(listOf("yt:b"), store.feedbackSince(1_500).map { it.track.key.value })
        assertEquals(0L, store.count())
    }

    @Test
    fun aSaveRoundTripsWithItsDetail() = runTest {
        val store = InMemoryPlayEventStore()
        val saved = TrackFeedback(track = track("a"), kind = TrackFeedbackKind.SAVED, atMs = 1_000, detail = TrackFeedback.SAVED_LIKED)
        val id = store.appendFeedback(saved)
        assertEquals(listOf(saved.copy(id = id)), store.feedbackSince(0))
        assertEquals("liked", store.feedbackSince(0).single().detail)
    }
}
