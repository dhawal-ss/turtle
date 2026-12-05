package app.turtleplayer.taste

import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.HOUR_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YourFindsTest {
    private val t0 = 1_793_577_600_000L
    private var position = 0
    private var nextId = 1L

    private fun song(id: String, artist: String = "artist $id", title: String = "song $id", key: TrackKey = TrackKey.youtube(id)) =
        TrackMeta(key, title, listOf(artist), durationMs = 200_000, youtubeId = if (key.scheme == TrackKey.YOUTUBE) id else null)

    private fun play(
        track: TrackMeta,
        at: Long,
        origin: PlayOrigin?,
        start: StartReason = StartReason.AUTOPLAY,
        msPlayed: Long = 200_000,
        liked: Boolean = false,
        replayed: Boolean = false,
        source: EventSource = EventSource.LOCAL,
    ) = PlayEvent(
        id = nextId++,
        track = track,
        sessionId = "s",
        position = position++,
        surface = origin?.surface ?: Surface.UNKNOWN,
        startReason = start,
        endReason = EndReason.COMPLETED,
        startedAtMs = at,
        msPlayed = msPlayed,
        durationMs = 200_000,
        liked = liked,
        replayed = replayed,
        source = source,
        surfaceDetail = origin?.let(SurfaceTag::format),
    )

    private fun saved(track: TrackMeta, at: Long, kind: TrackFeedbackKind = TrackFeedbackKind.SAVED) =
        TrackFeedback(track = track, kind = kind, atMs = at, detail = if (kind == TrackFeedbackKind.SAVED) TrackFeedback.SAVED_LIKED else "PL1")

    private val infinity = PlayOrigin(PlayPlace.INFINITY, CandidateSource.COLLABORATIVE, SlotKind.DISCOVERY)
    private val search = PlayOrigin(PlayPlace.SEARCH)

    private fun home(row: String?) = PlayOrigin(PlayPlace.HOME_TURTLE, CandidateSource.TASTE_CLUSTER, SlotKind.DISCOVERY, row = row)

    private fun report(
        events: List<PlayEvent>,
        feedback: List<TrackFeedback> = emptyList(),
        library: List<SavedTrack> = emptyList(),
        fromMs: Long = 0,
    ) = YourFinds.report(events, feedback, library, fromMs)

    /** The source a song becomes a find under when first heard from [origin] and liked; null when it is no find. */
    private fun sourceOf(origin: PlayOrigin?): FindSource? = report(listOf(play(song("o"), t0, origin, liked = true))).kept.singleOrNull()?.source

    @Test
    fun aSongFirstHeardFromInfinityAndTappedAgainIsOneFind() {
        val a = song("a")
        val r = report(listOf(play(a, t0, infinity), play(a, t0 + HOUR_MS, null, start = StartReason.TAPPED)))

        val find = r.kept.single()
        assertEquals(FindSource.INFINITY, find.source)
        assertTrue(find.replayed)
        assertFalse(find.saved)
        assertEquals(2, find.heardPlays)
        assertEquals(t0, find.firstHeardAtMs)
        assertEquals(1, r.tried)
    }

    @Test
    fun aLikeDuringTheFirstPlayIsASave() {
        val find = report(listOf(play(song("a"), t0, infinity, liked = true))).kept.single()
        assertTrue(find.saved)
        assertFalse(find.replayed)
    }

    @Test
    fun aSaveAfterTheFirstPlayKeepsItAndOneBeforeMeansTheSongWasKnown() {
        val after = song("after")
        val before = song("before")
        val added = song("added")
        val events = listOf(play(after, t0, infinity), play(before, t0, infinity), play(added, t0, infinity))
        val feedback =
            listOf(
                saved(after, t0 + DAY_MS),
                saved(before, t0 - DAY_MS),
                saved(added, t0 + 2 * DAY_MS, TrackFeedbackKind.ADDED_TO_PLAYLIST),
                // Not a keep.
                TrackFeedback(track = after, kind = TrackFeedbackKind.NOT_INTERESTED, atMs = t0 + HOUR_MS),
            )
        val r = report(events, feedback)

        assertEquals(setOf("song after", "song added"), r.kept.map { it.track.title }.toSet())
        assertTrue(r.kept.all { it.saved })
        assertEquals(2, r.tried)
    }

    @Test
    fun aSongHeardInAnImportFirstIsNotAFind() {
        val imported = song("x", artist = "Band", title = "Hit", key = TrackKey.fromMeta("Band", "Hit"))
        val events =
            listOf(
                play(imported, t0 - DAY_MS, null, source = EventSource.SPOTIFY_IMPORT),
                play(song("x", artist = "Band", title = "Hit"), t0, infinity),
                play(song("x", artist = "Band", title = "Hit"), t0 + HOUR_MS, null, start = StartReason.TAPPED),
            )
        val r = report(events)
        assertTrue(r.kept.isEmpty())
        assertEquals(0, r.tried)
    }

    @Test
    fun aSongInTheLibraryBeforeItsFirstPlayOrWithNoSaveDateIsNotNew() {
        val early = song("early")
        val undated = song("undated")
        val later = song("later")
        val events =
            listOf(
                play(early, t0, infinity, liked = true),
                play(undated, t0, infinity, liked = true),
                play(later, t0, infinity, liked = true),
            )
        val library =
            listOf(
                SavedTrack(early, SavedKind.LIKED, t0 - DAY_MS),
                SavedTrack(undated, SavedKind.LIBRARY, 0L),
                // Saved after Turtle played it: the song was still new then.
                SavedTrack(later, SavedKind.LIBRARY, t0 + DAY_MS),
            )
        val r = report(events, library = library)
        assertEquals(listOf("song later"), r.kept.map { it.track.title })
        assertEquals(1, r.tried)
    }

    @Test
    fun aFirstPlayTheListenerOrYouTubeChoseIsNeverAFind() {
        val firsts =
            listOf(
                search,
                PlayOrigin(PlayPlace.HOME_YOUTUBE, row = "yt-row"),
                PlayOrigin(PlayPlace.HOME_RECENT, row = "recent"),
                PlayOrigin(PlayPlace.HOME_GRID),
                null,
            )
        val events =
            firsts.flatMapIndexed { i, origin ->
                val s = song("s$i")
                listOf(
                    play(s, t0 + i, origin),
                    // A later Turtle play, liked and tapped, does not make it one.
                    play(s, t0 + DAY_MS + i, infinity, liked = true),
                    play(s, t0 + 2 * DAY_MS + i, null, start = StartReason.TAPPED),
                )
            }
        val r = report(events)
        assertTrue(r.kept.isEmpty())
        assertEquals(0, r.tried)
    }

    @Test
    fun onlyTurtlesOwnPicksCount() {
        // Smart Shuffle's playlist songs carry no generator; its additions do.
        assertEquals(null, sourceOf(PlayOrigin(PlayPlace.SMART_SHUFFLE)))
        assertEquals(FindSource.SMART_SHUFFLE, sourceOf(PlayOrigin(PlayPlace.SMART_SHUFFLE, CandidateSource.COLLABORATIVE, SlotKind.DISCOVERY)))
        // Radio in YouTube's order is YouTube's pick.
        assertEquals(null, sourceOf(PlayOrigin(PlayPlace.RADIO, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, served = Served.PROVIDER)))
        assertEquals(FindSource.RADIO, sourceOf(PlayOrigin(PlayPlace.RADIO, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, served = Served.RANKED)))
        // The listener's own songs, as Infinity's familiar picks.
        assertEquals(null, sourceOf(PlayOrigin(PlayPlace.INFINITY, CandidateSource.LIBRARY, SlotKind.FAMILIAR)))
        assertEquals(FindSource.UP_NEXT, sourceOf(PlayOrigin(PlayPlace.ENGINE, CandidateSource.SESSION, SlotKind.DISCOVERY)))
        assertEquals(FindSource.INFINITY, sourceOf(infinity))
    }

    @Test
    fun homeMixesAreGroupedByShelfKind() {
        assertEquals(FindSource.WEEKLY_DISCOVERY, sourceOf(home("weekly_discovery:x")))
        assertEquals(FindSource.DAILY_MIX, sourceOf(home("daily_mix:0")))
        assertEquals(FindSource.MORE_LIKE, sourceOf(home("more_like:yt:abc")))
        assertEquals(FindSource.FRESH_FOR_YOU, sourceOf(home("fresh_for_you:fresh")))
        assertEquals(FindSource.HOME_MIX, sourceOf(home("on_repeat:on_repeat")))
        assertEquals(FindSource.HOME_MIX, sourceOf(home(null)))
    }

    @Test
    fun servingItAgainOrATapThatNeverPlayedIsNoKeep() {
        val served = song("served")
        val failed = song("failed")
        val events =
            listOf(
                play(served, t0, infinity),
                play(served, t0 + HOUR_MS, infinity, start = StartReason.AUTOPLAY),
                play(failed, t0, infinity),
                play(failed, t0 + HOUR_MS, null, start = StartReason.TAPPED, msPlayed = 0, replayed = true, liked = true),
            )
        val r = report(events)
        assertTrue(r.kept.isEmpty())
        assertEquals(2, r.tried)
        assertEquals(mapOf(FindSource.INFINITY to FindTally(tried = 2, kept = 0)), r.bySource)
    }

    @Test
    fun aFirstPlayNeverHeardLeavesTheSongNew() {
        val a = song("a")
        val r = report(listOf(play(a, t0, search, msPlayed = 0), play(a, t0 + HOUR_MS, infinity, liked = true)))
        val find = r.kept.single()
        assertEquals(FindSource.INFINITY, find.source)
        assertEquals(t0 + HOUR_MS, find.firstHeardAtMs)
    }

    @Test
    fun aSongFirstHeardBeforeThePeriodIsNotCounted() {
        val a = song("a")
        val events = listOf(play(a, t0 - DAY_MS, infinity), play(a, t0 + HOUR_MS, null, start = StartReason.TAPPED, liked = true))
        val r = report(events, fromMs = t0)
        assertTrue(r.kept.isEmpty())
        assertEquals(0, r.tried)
        assertEquals(t0, r.fromMs)
    }

    @Test
    fun pagingGivesTheSameReportAsOneBatch() {
        val songs = (0 until 6).map { song("p$it") }
        // Many plays share one start time, as imported history does.
        val events =
            songs.map { play(it, t0, infinity) } +
                songs.take(3).map { play(it, t0 + HOUR_MS, null, start = StartReason.TAPPED) } +
                listOf(play(songs[4], t0 + HOUR_MS, infinity, liked = true))
        val feedback = listOf(saved(songs[5], t0 + HOUR_MS))

        val whole = YourFindsBuilder(0, feedback).add(events).build()
        // Split in the middle of the run at t0.
        val paged = YourFindsBuilder(0, feedback).add(events.take(3)).add(events.drop(3).take(5)).add(events.drop(8)).build()
        assertEquals(whole, paged)
        assertEquals(5, whole.kept.size)
        assertEquals(whole, report(events.reversed(), feedback))
    }

    @Test
    fun keptIsMostPlayedFirstThenNewest() {
        val once = song("once")
        val newer = song("newer")
        val most = song("most")
        val events =
            listOf(
                play(once, t0, infinity, liked = true),
                play(newer, t0 + DAY_MS, infinity, liked = true),
                play(most, t0, infinity),
                play(most, t0 + HOUR_MS, null, start = StartReason.TAPPED),
                play(most, t0 + 2 * HOUR_MS, null, start = StartReason.TAPPED),
            )
        assertEquals(listOf("song most", "song newer", "song once"), report(events).kept.map { it.track.title })
    }

    @Test
    fun perSourceTalliesAddUpToTheTotals() {
        val events =
            listOf(
                play(song("i1"), t0, infinity, liked = true),
                play(song("i2"), t0, infinity),
                play(song("w1"), t0, home("weekly_discovery:x"), liked = true),
                play(song("w2"), t0, home("weekly_discovery:x"), replayed = true),
                play(song("d1"), t0, home("daily_mix:1")),
            )
        val r = report(events)
        assertEquals(
            mapOf(
                FindSource.INFINITY to FindTally(2, 1),
                FindSource.WEEKLY_DISCOVERY to FindTally(2, 2),
                FindSource.DAILY_MIX to FindTally(1, 0),
            ),
            r.bySource,
        )
        assertEquals(r.tried, r.bySource.values.sumOf { it.tried })
        assertEquals(r.kept.size, r.bySource.values.sumOf { it.kept })
        assertEquals(5, r.tried)
        assertEquals(3, r.kept.size)
    }
}
