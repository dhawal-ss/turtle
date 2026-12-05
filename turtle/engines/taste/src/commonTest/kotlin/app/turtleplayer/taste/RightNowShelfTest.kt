package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.HOUR_MS
import app.turtleplayer.core.MINUTE_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.PlayContext
import app.turtleplayer.events.PlayEvent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Right now: a Home mix from what the listener plays at this time of day, hidden rather than faked. */
class RightNowShelfTest {
    private val start = SyntheticWorld.T0 // a Monday

    /** Wednesday of the fourth week, 08:00 (UTC, the engine's default day). */
    private val wednesdayAt8 = start + 23 * DAY_MS + 8 * HOUR_MS

    /** Six songs per artist: five to play, the sixth never heard. */
    private fun artist(name: String) = List(6) { TrackMeta(TrackKey("test:$name-$it"), "$name song $it", listOf(name), durationMs = 200_000) }

    private val List<TrackMeta>.key: ArtistKey get() = first().artistKey
    private val List<TrackMeta>.unheard: TrackMeta get() = last()

    private val morning = listOf("Dawn", "Sunrise", "Coffee", "Commute").map(::artist)
    private val evening = listOf("Dusk", "Neon", "Moon").map(::artist)
    private val morningKeys = morning.map { it.key }.toSet()
    private val eveningKeys = evening.map { it.key }.toSet()

    /** The hour and ISO weekday at [ms] in UTC (1970-01-01 was a Thursday). */
    private fun contextOf(ms: Long) = PlayContext(hour = (ms.mod(DAY_MS) / HOUR_MS).toInt(), weekday = 1 + (ms.floorDiv(DAY_MS) + 3).mod(7L).toInt())

    /** [days] finished plays of each of [artists], one a day at [hour], recorded on weekdays. */
    private fun plays(artists: List<List<TrackMeta>>, days: Int, hour: Int): List<PlayEvent> =
        (0 until days).flatMap { d ->
            artists.mapIndexed { i, a ->
                play(a[d % 5], start + d * DAY_MS + hour * HOUR_MS + i * 5 * MINUTE_MS).copy(context = PlayContext(hour, 1 + d % 5))
            }
        }

    /** Mornings for [morning], evenings for [evening], twenty days each. */
    private val habits get() = plays(morning, 20, hour = 8) + plays(evening, 20, hour = 21)

    private suspend fun engine(
        history: List<PlayEvent> = habits,
        clock: MutableClock = MutableClock(wednesdayAt8),
        contextAt: ((Long) -> PlayContext)? = this::contextOf,
        events: InMemoryPlayEventStore = InMemoryPlayEventStore(),
    ) = TasteEngine(
        events = events.also { it.appendAll(history) }, store = InMemoryEmbeddingStore(),
        catalog = InMemoryTrackCatalog((morning + evening).flatten()), clock = clock, random = Random(7), contextAt = contextAt,
    )

    private val Shelf.rightNow: Reason.RightNow get() = assertIs<Reason.RightNow>(reason)

    @Test
    fun aWeekdayMorningMixHoldsTheMorningArtistsAndSomeOfTheirUnheardSongs() = runTest {
        val shelf = assertNotNull(engine().rightNow())
        assertEquals(ShelfKind.RIGHT_NOW, shelf.kind)
        assertEquals("right_now:weekday_1", shelf.id)
        assertEquals(DayPart(hourBucket = 1, weekend = false), shelf.rightNow.part)
        assertEquals(morningKeys, shelf.rightNow.artists.toSet())
        assertTrue(shelf.items.size >= 10, "size ${shelf.items.size}")
        assertTrue(shelf.items.all { it.track.artistKey in morningKeys }, "only morning artists: ${shelf.items.map { it.track.primaryArtist }}")
        assertTrue(shelf.items.any { it.slot == SlotKind.FAMILIAR })
        val unheard = morning.map { it.unheard.key }.toSet()
        assertTrue(shelf.items.any { it.key in unheard }, "some songs they have not heard")
        assertTrue(shelf.items.all { it.reason == shelf.reason })
    }

    @Test
    fun theMixChangesThroughTheDay() = runTest {
        val clock = MutableClock(wednesdayAt8)
        val engine = engine(clock = clock)
        assertEquals(morningKeys, assertNotNull(engine.rightNow()).rightNow.artists.toSet())
        clock.now = wednesdayAt8 + 13 * HOUR_MS // 21:00
        val evenings = assertNotNull(engine.rightNow())
        assertEquals("right_now:weekday_3", evenings.id)
        assertEquals(DayPart(hourBucket = 3, weekend = false), evenings.rightNow.part)
        assertEquals(eveningKeys, evenings.rightNow.artists.toSet())
        assertTrue(evenings.items.all { it.track.artistKey in eveningKeys })
    }

    @Test
    fun rightNowLeadsHome() = runTest {
        val engine = engine()
        val home = engine.homeShelves()
        assertEquals(ShelfKind.RIGHT_NOW, home.first().kind, "kinds: ${home.map { it.kind }}")
        assertEquals(ShelfKind.RIGHT_NOW, engine.keptShelves().first().kind)
        assertEquals(1, home.count { it.kind == ShelfKind.RIGHT_NOW })
    }

    @Test
    fun thinHistoryShowsNoCard() = runTest {
        val engine = engine(plays(morning, 1, hour = 8) + plays(evening.take(1), 1, hour = 21))
        assertNull(engine.rightNow())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.RIGHT_NOW })
    }

    @Test
    fun historySpreadEvenlyOverTheDayShowsNoCard() = runTest {
        val even = listOf(2, 8, 14, 20).flatMap { h -> plays(morning + evening, 20, hour = h) }
        val engine = engine(even)
        assertNull(engine.rightNow())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.RIGHT_NOW })
    }

    @Test
    fun anUnknownTimeShowsNoCard() = runTest {
        val engine = engine(contextAt = null)
        assertNull(engine.rightNow())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.RIGHT_NOW })
    }

    @Test
    fun theMixStaysAsBuiltWithinItsDayPart() = runTest {
        val events = InMemoryPlayEventStore()
        val engine = engine(plays(morning.take(3), 20, hour = 8) + plays(evening, 20, hour = 21), events = events)
        val first = assertNotNull(engine.rightNow())
        assertFalse(morning[3].key in first.rightNow.artists)

        engine.onPlayEvent(play(evening[0][0], wednesdayAt8 - 5 * MINUTE_MS).copy(context = contextOf(wednesdayAt8 - 5 * MINUTE_MS)))
        assertEquals(first.items, assertNotNull(engine.rightNow()).items)

        // A fourth morning habit arrives (an import) and the profile is rebuilt: still the same mix until it is rebuilt.
        events.appendAll(plays(morning.drop(3), 20, hour = 8))
        engine.refresh()
        assertEquals(first, engine.rightNow())
        engine.refreshShelves()
        assertTrue(morning[3].key in assertNotNull(engine.rightNow()).rightNow.artists)
    }

    @Test
    fun notInterestedHidesItInEveryDayPart() = runTest {
        val clock = MutableClock(wednesdayAt8)
        val engine = engine(clock = clock)
        val shelf = assertNotNull(engine.rightNow())
        engine.lessLikeThis(shelf.lessLikeThis)
        assertNull(engine.rightNow())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.RIGHT_NOW })
        clock.now = wednesdayAt8 + 13 * HOUR_MS
        assertNull(engine.rightNow())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.RIGHT_NOW })
    }

    @Test
    fun aMutedArtistLeavesTheMixAndTooFewArtistsHideIt() = runTest {
        val engine = engine()
        val muted = morning[0].key
        assertTrue(muted in assertNotNull(engine.rightNow()).rightNow.artists)

        engine.updateControls { it.copy(mutedArtists = it.mutedArtists + muted) }
        for (rebuilt in listOf(false, true)) {
            if (rebuilt) engine.refreshShelves()
            val shelf = assertNotNull(engine.rightNow(), "rebuilt=$rebuilt")
            assertFalse(muted in shelf.rightNow.artists, "rebuilt=$rebuilt")
            assertTrue(shelf.items.none { it.track.artistKey == muted }, "rebuilt=$rebuilt")
        }

        // Two morning artists left: too few to call it a habit.
        engine.updateControls { it.copy(mutedArtists = it.mutedArtists + morning[1].key) }
        assertNull(engine.rightNow())
        engine.refreshShelves()
        assertNull(engine.rightNow())
    }

    @Test
    fun savedStateLeavesRightNowOutAndRoundTrips() = runTest {
        val engine = engine()
        assertEquals(ShelfKind.RIGHT_NOW, engine.homeShelves().first().kind)
        val state = engine.exportState()
        assertFalse("right_now" in state, "Right now is rebuilt, never saved")

        val restarted = engine()
        assertTrue(restarted.importState(state))
        assertEquals(
            engine.keptShelves().filter { it.kind != ShelfKind.RIGHT_NOW },
            restarted.keptShelves().filter { it.kind != ShelfKind.RIGHT_NOW },
        )
        // Rebuilt from the same history after the restart, with the same artists.
        assertEquals(assertNotNull(engine.rightNow()).rightNow.artists, assertNotNull(restarted.rightNow()).rightNow.artists)
    }
}
