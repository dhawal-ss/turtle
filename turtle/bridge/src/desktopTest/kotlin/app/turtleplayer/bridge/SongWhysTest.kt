package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.ListeningSessionTracker
import app.turtleplayer.taste.CandidateSource
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.QueueItem
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.Shelf
import app.turtleplayer.taste.ShelfKind
import app.turtleplayer.taste.SlotKind
import app.turtleplayer.taste.TasteEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A song's reason lasts exactly as long as the queue it was given for, and says only what the engine said. */
class SongWhysTest {
    private val observer =
        PlayerObserver(
            ListeningSessionTracker(InMemoryPlayEventStore()),
            controller = { null },
            isBookChapter = { false },
            spokenReady = {},
        )
    private val flow = MutableStateFlow(SongWhyMap())
    private val whys = SongWhys(observer, flow)

    private fun why(n: Int = 0) = SongWhy(PlayPlace.RADIO, null, "Seed $n", canDismiss = false)

    @Test
    fun aReasonForAQueueThatEndedIsDropped() =
        runBlocking {
            val gen = observer.occurrence()
            observer.beginOccurrence()
            whys.put(gen, mapOf("a" to why()))
            assertNull(flow.value["a"])
        }

    @Test
    fun aNewQueueClearsTheReasons(): Unit =
        runBlocking {
            val gen = observer.attribute(emptyMap())
            whys.put(gen, mapOf("a" to why()))
            assertNotNull(flow.value["a"])
            val next = observer.beginOccurrence()
            whys.onOccurrence(next)
            assertNull(flow.value["a"])
            // A late word about the queue that ended changes nothing.
            whys.put(next, mapOf("b" to why()))
            whys.onOccurrence(gen)
            assertNotNull(flow.value["b"])
        }

    @Test
    fun reasonsForOneQueueAddUp() =
        runBlocking {
            val gen = observer.attribute(emptyMap())
            whys.put(gen, mapOf("a" to why(1)))
            whys.put(gen, mapOf("b" to why(2), "a" to why(3)))
            assertEquals("Seed 3", flow.value["a"]?.subject)
            assertEquals("Seed 2", flow.value["b"]?.subject)
        }

    @Test
    fun theOldestReasonsGoPastTheCap(): Unit =
        runBlocking {
            val gen = observer.attribute(emptyMap())
            whys.put(gen, (0 until 1_500).associate { "s$it" to why(it) })
            // s0 again: the newest word on it, so it is kept over s1.
            whys.put(gen, mapOf("s0" to why(0)) + (1_500 until 2_100).associate { "s$it" to why(it) })
            val map = flow.value.byId
            assertEquals(2_000, map.size)
            assertNotNull(map["s0"])
            assertNull(map["s1"])
            assertNotNull(map["s2099"])
        }

    private val t0 = 1_793_577_600_000L

    private fun track(id: String, title: String) = TrackMeta(TrackKey.youtube(id), title, listOf("Artist $id"), youtubeId = id)

    private fun item(track: TrackMeta, reason: Reason) = QueueItem(track, CandidateSource.SESSION, reason, SlotKind.DISCOVERY, 1f)

    /** A Turtle mix song says the reason the engine gave it, with the name it needs, and nothing stronger. */
    @Test
    fun homeSongsCarryTheirShelfItemReason() =
        runBlocking {
            val replayed = track("r1", "Replayed Song")
            val taste =
                TasteEngine(
                    events = InMemoryPlayEventStore(),
                    store = InMemoryEmbeddingStore(),
                    catalog = InMemoryTrackCatalog(listOf(replayed)),
                    clock = Clock { t0 },
                    random = Random(7),
                )
            val a = track("a1", "One")
            val unnamed = track("u1", "Two")
            val shelfWide = track("o1", "Three")
            val old = track("d1", "Four")
            val shelf =
                Shelf(
                    "more_like:0", ShelfKind.MORE_LIKE, Reason.BecauseYouReplayed(replayed.key),
                    listOf(
                        item(a, Reason.BecauseYouReplayed(replayed.key)),
                        // A reason about a song nobody can name is not said.
                        item(unnamed, Reason.BecauseYouReplayed(TrackKey.youtube("nobody"))),
                        item(shelfWide, Reason.OnRepeat),
                        item(old, Reason.Rediscover(replayed.key, t0 - 40 * DAY_MS)),
                    ),
                )
            val found = homeWhys(shelf, listOf("a1", "u1", "o1", "d1", "x1"), taste, t0)

            val why = assertNotNull(found["a1"])
            assertEquals(PlayPlace.HOME_TURTLE, why.place)
            assertEquals(Reason.BecauseYouReplayed(replayed.key), why.reason)
            assertEquals("Replayed Song", why.subject)
            assertTrue(why.canDismiss)
            assertTrue(found.values.none { it.reason is Reason.BecauseYouLiked }, "a like that never happened: $found")
            assertNull(found["u1"])
            assertNull(found["o1"])
            assertNull(found["x1"])
            assertEquals(40, found["d1"]?.sinceDays)
        }
}
