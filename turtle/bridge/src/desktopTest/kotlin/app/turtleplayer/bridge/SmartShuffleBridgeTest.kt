package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.ListeningSessionTracker
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.RecommendationSource
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Smart Shuffle plays a short head at once and appends the rest, recommendations included, behind it. */
class SmartShuffleBridgeTest {
    private val t0 = 1_793_577_600_000L

    private fun song(
        id: String,
        artist: String = "Artist $id",
    ) = SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 200)

    /** YouTube's radio: a few songs per seed, by artists of their own, known to the song cache as upstream's are. */
    private class FakeRadio(
        private val cache: SongCache,
        private val fails: Boolean = false,
    ) : RecommendationSource {
        override suspend fun related(
            seed: TrackMeta,
            limit: Int,
        ): List<TrackMeta> {
            if (fails) error("radio unavailable")
            val songs =
                List(4) {
                    val id = "${seed.youtubeId}-rec$it"
                    SongItem(id = id, title = "Rec $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Rec artist $id")), album = null, duration = 200)
                }
            cache.putAll(songs)
            return songs.take(limit).map { it.toTrackMeta() }
        }
    }

    private class Harness(
        val bridge: SmartShuffleBridge,
        val observer: PlayerObserver,
    )

    private fun harness(failingRadio: Boolean = false): Harness {
        val taste =
            TasteEngine(
                events = InMemoryPlayEventStore(),
                store = InMemoryEmbeddingStore(),
                catalog = InMemoryTrackCatalog(emptyList()),
                clock = Clock { t0 },
                random = Random(7),
            )
        val cache = SongCache()
        val observer =
            PlayerObserver(
                ListeningSessionTracker(InMemoryPlayEventStore()),
                controller = { null },
                isBookChapter = { false },
                spokenReady = {},
            )
        return Harness(SmartShuffleBridge(taste, cache, observer, FakeRadio(cache, failingRadio), Random(7)), observer)
    }

    private val playlist = List(10) { song("p$it") }

    @Test
    fun theHeadPlaysAtOnceAndTheRestFollowsWithRecommendations() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist)
            assertEquals(2, run.head.size)
            assertTrue(run.head.all { it in playlist }, "head ${run.head.map { it.id }}")
            val rest = h.bridge.rest(run, null)
            val headIds = run.head.map { it.id }.toSet()
            assertTrue(rest.none { it.id in headIds }, "the rest repeats the head: ${rest.map { it.id }}")
            val own = rest.filter { it in playlist }
            assertEquals(playlist.map { it.id }.toSet() - headIds, own.map { it.id }.toSet())
            assertEquals(own.size, own.distinctBy { it.id }.size, "a playlist song came twice")
            assertTrue(rest.size > own.size, "no recommendation in ${rest.map { it.id }}")
        }

    @Test
    fun aFailingRadioLeavesAPlainRest() =
        runBlocking {
            val h = harness(failingRadio = true)
            val run = h.bridge.open(playlist)
            val rest = h.bridge.rest(run, null)
            val headIds = run.head.map { it.id }.toSet()
            assertEquals(8, rest.size)
            assertEquals(playlist.map { it.id }.toSet() - headIds, rest.map { it.id }.toSet())
        }

    @Test
    fun aListenerWhoMovedOnGetsNoRest() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist)
            h.observer.beginOccurrence()
            assertEquals(emptyList(), h.bridge.rest(run, null))
        }

    @Test
    fun aShortListIsAllHead() =
        runBlocking {
            val h = harness()
            val two = playlist.take(2)
            val run = h.bridge.open(two)
            assertEquals(two.map { it.id }.toSet(), run.head.map { it.id }.toSet())
        }
}
