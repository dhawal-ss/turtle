package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.ListeningSessionTracker
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.LessLikeThis
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.RecommendationSource
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
        /** The songs whose radio was asked for. */
        val seeds = ConcurrentLinkedQueue<String>()

        override suspend fun related(
            seed: TrackMeta,
            limit: Int,
        ): List<TrackMeta> {
            seed.youtubeId?.let(seeds::add)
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
        val taste: TasteEngine,
        val radio: FakeRadio,
        val whys: MutableStateFlow<SongWhyMap>,
    )

    private fun harness(
        failingRadio: Boolean = false,
        seed: Int = 7,
    ): Harness {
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
        val radio = FakeRadio(cache, failingRadio)
        // Its own map, not the app's: tests never share reasons.
        val whys = MutableStateFlow(SongWhyMap())
        val bridge = SmartShuffleBridge(taste, cache, observer, radio, Random(seed), SongWhys(observer, whys))
        return Harness(bridge, observer, taste, radio, whys)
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

    /** Each recommendation names the playlist song whose radio actually produced it, never another seed. */
    @Test
    fun recommendationsNameTheRadioTheyCameFrom() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist)
            val rest = h.bridge.rest(run, null)
            val whys = h.whys.value
            val recs = rest.filter { s -> playlist.none { it.id == s.id } }
            assertTrue(recs.isNotEmpty(), "no recommendation in ${rest.map { it.id }}")
            for (rec in recs) {
                val why = assertNotNull(whys[rec.id], "no reason for ${rec.id}")
                val seed = playlist.single { it.id == rec.id.substringBefore("-rec") }
                assertEquals(PlayPlace.SMART_SHUFFLE, why.place)
                assertEquals(Reason.UpstreamRadio(seed.toTrackMeta().key), why.reason)
                assertEquals(seed.title, why.subject)
                assertTrue(why.canDismiss)
            }
            assertTrue(playlist.none { whys[it.id] != null }, "a playlist song claims Turtle added it")
        }

    /** A song whose radio the listener turned down never seeds a Smart Shuffle again. */
    @Test
    fun aSuppressedSeedIsNeverUsed() =
        runBlocking {
            val p0 = playlist[0]
            repeat(8) { seed ->
                val h = harness(seed = seed)
                h.taste.lessLikeThis(LessLikeThis.ForReason(Reason.UpstreamRadio(p0.toTrackMeta().key)))
                val run = h.bridge.open(playlist)
                val rest = h.bridge.rest(run, null)
                assertTrue(p0.id !in h.radio.seeds, "seed $seed asked p0's radio: ${h.radio.seeds}")
                assertTrue(h.radio.seeds.isNotEmpty(), "seed $seed asked no radio")
                assertTrue(rest.none { it.id.startsWith("${p0.id}-rec") }, "seed $seed queued from p0's radio")
            }
        }

    @Test
    fun whysOnlyForQueuedRest() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist)
            h.observer.beginOccurrence()
            assertEquals(emptyList(), h.bridge.rest(run, null))
            assertTrue(h.whys.value.byId.isEmpty(), "reasons kept for a queue that was never queued: ${h.whys.value.byId.keys}")
        }

    /** Plays [songs] in turn through [observer] and returns where each play is attributed to. */
    private suspend fun origins(
        observer: PlayerObserver,
        songs: List<SongItem>,
    ): List<PlayOrigin?> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val current = MutableStateFlow<SongItem?>(null)
            observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
            return songs.map { s ->
                current.value = s
                withTimeout(5_000) { while (observer.currentSong()?.id != s.id) delay(10) }
                observer.currentOrigin()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aPlaylistsShuffleTagsEverySongWithThePlaylist() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist, playlistId = "VLPL1")
            val rest = h.bridge.rest(run, null)
            assertTrue(rest.any { it !in playlist }, "no recommendation in ${rest.map { it.id }}")
            val origins = origins(h.observer, run.head + rest)
            assertTrue(origins.all { it != null && it.place == PlayPlace.SMART_SHUFFLE && it.row == "pl:PL1" }, "$origins")
        }

    @Test
    fun aShuffleFromElsewhereCarriesNoRow() =
        runBlocking {
            val h = harness()
            val run = h.bridge.open(playlist)
            val origin = origins(h.observer, run.head.take(1)).single()
            assertEquals(PlayPlace.SMART_SHUFFLE, origin?.place)
            assertNull(origin?.row)
        }

    @Test
    fun aShortListIsAllHead() =
        runBlocking {
            val h = harness()
            val two = playlist.take(2)
            val run = h.bridge.open(two)
            assertEquals(two.map { it.id }.toSet(), run.head.map { it.id }.toSet())
        }

    @Test
    fun aFailingPlaylistLoadKeepsTheRecommendations() =
        runBlocking {
            // The rest of the playlist fails to load: the loaded songs are shuffled, and the radio
            // lookups that ran beside the load still bring their recommendations.
            val h = harness()
            val run = h.bridge.open(playlist)
            val rest = h.bridge.rest(run) { error("playlist page refused") }
            val headIds = run.head.map { it.id }.toSet()
            val own = rest.filter { it in playlist }
            assertEquals(playlist.map { it.id }.toSet() - headIds, own.map { it.id }.toSet())
            assertTrue(rest.size > own.size, "the failed load cancelled the radio: ${rest.map { it.id }}")
        }
}
