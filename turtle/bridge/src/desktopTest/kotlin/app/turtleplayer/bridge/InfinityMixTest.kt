package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.ListeningSessionTracker
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.taste.CandidateSource
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.EMBEDDING_DIM
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.LessLikeThis
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.SlotKind
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteEngine
import app.turtleplayer.taste.UserControls
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 4a: Infinity's genre picks pass the same checks as everything else it plays. */
class InfinityMixTest {
    private val t0 = 1_793_577_600_000L
    private val stores = ArrayList<SqlitePlayEventStore>()

    @BeforeTest
    fun reset() {
        // Both are process-wide: a mix shares its state flow, and the dial is the listener's setting.
        infinityStateFlow.value = InfinityState()
        discoveryDialState.value = 1.0
    }

    @AfterTest
    fun tearDown() {
        stores.forEach { it.close() }
        infinityStateFlow.value = InfinityState()
        discoveryDialState.value = 0.5
    }

    private fun song(
        id: String,
        artist: String = "Artist $id",
        title: String = "Song $id",
    ) = SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 200)

    /**
     * YouTube as the mix sees it; remembers every search, radio and category it was asked for, and how
     * many radios overlapped.
     */
    private class FakeSource(
        var hits: List<SongItem>,
        private val radioDelayMs: Long = 0,
        var radio: (String) -> List<SongItem> = { emptyList() },
    ) : InfinitySource {
        val seeds = ArrayList<String>()
        val queries = ArrayList<String>()
        val categories = ArrayList<Pair<String, String?>>()
        var categorySongs: (String, String?) -> List<SongItem> = { _, _ -> emptyList() }
        var searches = 0
        var maxInFlight = 0
        private var inFlight = 0

        override suspend fun search(query: String): List<SongItem> {
            searches++
            queries += query
            return hits
        }

        override suspend fun category(
            browseId: String,
            params: String?,
        ): List<SongItem> {
            categories += browseId to params
            return categorySongs(browseId, params)
        }

        override suspend fun radio(seedId: String): List<SongItem> {
            seeds += seedId
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            try {
                if (radioDelayMs > 0) delay(radioDelayMs)
                return radio.invoke(seedId)
            } finally {
                inFlight--
            }
        }
    }

    private class Votes(
        private val disliked: Set<String> = emptySet(),
        override val liked: Set<String> = emptySet(),
    ) : SongVotes {
        override fun isDisliked(id: String) = id in disliked
    }

    private class Mix(
        val mix: InfinityMix,
        val taste: TasteEngine,
        val observer: PlayerObserver,
        val store: SqlitePlayEventStore,
    )

    /** A mix on a new turtle.db, or on [store] to stand for the same app relaunched. */
    private suspend fun mix(
        source: InfinitySource,
        votes: SongVotes = Votes(),
        controls: UserControls = UserControls(),
        known: List<SongItem> = emptyList(),
        seed: Int = 7,
        store: SqlitePlayEventStore? = null,
        controller: () -> PlaybackController? = { null },
        plays: List<PlayEvent> = emptyList(),
        embeddings: InMemoryEmbeddingStore = InMemoryEmbeddingStore(),
        // Null leaves the picks as saved (a relaunch that must not pick anything itself).
        genres: List<String>? = listOf("metal"),
    ): Mix {
        val db =
            store ?: run {
                val file =
                    File.createTempFile("infinity", ".db").apply {
                        delete()
                        deleteOnExit()
                    }
                SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).also(stores::add)
            }
        val clock = Clock { t0 }
        val taste =
            TasteEngine(
                events = InMemoryPlayEventStore().also { it.appendAll(plays) },
                store = embeddings,
                catalog = InMemoryTrackCatalog(emptyList()),
                clock = clock,
                random = Random(seed),
                controls = controls,
            )
        val cache = SongCache().apply { putAll(known) }
        val observer =
            PlayerObserver(
                ListeningSessionTracker(InMemoryPlayEventStore()),
                controller = controller,
                isBookChapter = { false },
                spokenReady = {},
            )
        val mix = InfinityMix(db, taste, cache, observer, source, Random(seed), votes, clock)
        if (genres != null) mix.setGenres(genres) else mix.restore()
        return Mix(mix, taste, observer, db)
    }

    /** A new mix's whole first batch, as Shell builds it: the opening songs, then the rest behind them. */
    private suspend fun Mix.firstBatch(seed: InfinitySeed? = null): List<SongItem> {
        val head = mix.start(seed)
        return head + mix.next(INFINITY_FIRST_BATCH - head.size, head.mapTo(HashSet()) { it.id })
    }

    private val hits = List(8) { song("h$it") }

    private fun radioOf(seed: String) = List(8) { song("$seed-r$it") }

    @Test
    fun aSeedGivesTheSameBatch() =
        runBlocking {
            suspend fun batch(): List<String> {
                infinityStateFlow.value = InfinityState()
                return mix(FakeSource(hits) { radioOf(it) }).mix.start().map { it.id }
            }
            val first = batch()
            assertTrue(first.isNotEmpty())
            assertEquals(first, batch())
        }

    @Test
    fun aRuledOutHitNeverPlaysNorSeedsARadio() =
        runBlocking {
            val disliked = song("d1")
            val notInterested = song("n1", artist = "Band N", title = "Song N")
            // The same recording on the artist's "- Topic" channel: another upload, another id.
            val twin = song("n1t", artist = "Band N - Topic", title = "Song N")
            val muted = song("m1", artist = "Muted Band")
            val excluded = setOf(disliked.id, notInterested.id, twin.id, muted.id)
            // One eligible hit among four ruled out: any seed taken without the checks would be a ruled-out one.
            val good = listOf(song("o0"))
            val source = FakeSource(listOf(disliked, notInterested, twin, muted) + good) { listOf(disliked, twin, muted) + radioOf(it) }
            val controls =
                UserControls(
                    lessLikeThisTracks = setOf(TrackKey.youtube(notInterested.id)),
                    mutedArtists = setOf(ArtistKey.of("Muted Band")),
                )
            // The Not-interested song was never played and is not cached: its twin is caught from the same response.
            val m = mix(source, Votes(disliked = setOf(disliked.id)), controls)

            val played = m.mix.start().map { it.id } + m.mix.next(12, emptySet()).map { it.id }
            assertTrue(played.isNotEmpty())
            assertEquals(emptySet(), played.toSet() intersect excluded, "played $played")
            assertEquals(emptySet(), source.seeds.toSet() intersect excluded, "seeded ${source.seeds}")
        }

    @Test
    fun aPoolOfRuledOutSongsStillRefillsWithEligibleOnes() =
        runBlocking {
            val later = List(3) { song("q$it") }
            val source = FakeSource(hits) { radioOf(it) }
            val m = mix(source)
            val first = m.mix.next(1, emptySet())
            assertEquals(1, first.size)
            // Everything stocked so far is ruled out before the next song is needed.
            val stocked = hits + source.seeds.flatMap(::radioOf)
            for (s in stocked) m.taste.lessLikeThis(LessLikeThis.Track(TrackKey.youtube(s.id), ArtistKey.of(s.artists.first().name)))
            source.hits = later
            source.radio = { emptyList() }

            val next = m.mix.next(1, first.map { it.id }.toSet())
            assertEquals(1, next.size, "nothing eligible came back")
            assertTrue(next.single().id in later.map { it.id }, "${next.single().id} was ruled out")
        }

    @Test
    fun aGenreWhoseHitsAllPlayedKeepsSeedingRadios() =
        runBlocking {
            // Each radio call brings three songs not heard from it before, as YouTube's radios do.
            var calls = 0
            val source = FakeSource(hits.take(2)) { seed -> calls++.let { n -> List(3) { song("$seed-c$n-$it") } } }
            val m = mix(source)
            // Both hits are served, so neither can play again, but they may still seed a radio.
            val served =
                m.mix
                    .next(12, emptySet())
                    .map { it.id }
                    .toMutableSet()
            served += hits.take(2).map { it.id }
            val more = m.mix.next(4, served)
            assertTrue(more.isNotEmpty(), "the genre dried up")
            assertTrue(more.none { it.id in served })
        }

    @Test
    fun aLikedSongRuledOutLaterSeedsNothing() =
        runBlocking {
            val source = FakeSource(hits) { radioOf(it) }
            val m = mix(source)
            // Liked while the mix plays: a like only tunes the live mix.
            val opening = m.mix.start().map { it.id }.toSet()
            val liked = m.mix.next(1, opening).single()
            m.mix.feedback(liked, liked = true)
            assertEquals(1, m.mix.state.value.likes, "the like reached the live mix")
            m.taste.lessLikeThis(LessLikeThis.Track(TrackKey.youtube(liked.id), ArtistKey.of(liked.artists.first().name)))
            val seededBefore = source.seeds.size
            val played = mutableSetOf(liked.id)
            repeat(4) { played += m.mix.next(12, played).map { it.id } }
            assertTrue(source.seeds.size > seededBefore, "no refill happened")
            assertTrue(liked.id !in source.seeds.drop(seededBefore), "seeded ${source.seeds.drop(seededBefore)}")
        }

    // ---- Learning bound to the mix's own plays ---------------------------------------------------

    private val metalTag =
        SurfaceTag.format(PlayOrigin(PlayPlace.INFINITY, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, row = "genre:metal"))

    private fun finished(
        song: SongItem,
        tag: String?,
        reason: StartReason = StartReason.AUTOPLAY,
        replayed: Boolean = false,
    ) = PlayEvent(
        track = song.toTrackMeta(),
        sessionId = "s",
        position = 0,
        surface = Surface.AUTOPLAY,
        startReason = reason,
        endReason = EndReason.COMPLETED,
        startedAtMs = t0,
        msPlayed = 200_000,
        durationMs = 200_000,
        replayed = replayed,
        surfaceDetail = tag,
    )

    private fun Mix.metalWeight() = mix.state.value.weights["metal"] ?: 1.0

    /** A song the opening batch picked from the metal genre. */
    private fun Mix.metalPick(batch: List<SongItem>) = batch.first { mix.state.value.why[it.id] == InfinityWhy.Genre("metal") }

    @Test
    fun aMixSongPlayedFromElsewhereTunesNothing() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val pick = m.metalPick(m.mix.start())
            val start = m.metalWeight()
            // Played again later from a playlist: no Infinity tag on the play.
            m.mix.onPlayEvent(finished(pick, null, StartReason.TAPPED))
            assertEquals(start, m.metalWeight())
            // A replay or a step back to it, even with the mix's tag.
            m.mix.onPlayEvent(finished(pick, metalTag, replayed = true))
            m.mix.onPlayEvent(finished(pick, metalTag, StartReason.USER_PREVIOUS))
            assertEquals(start, m.metalWeight())
            // Control: the mix's own play, heard to the end, tunes its genre up.
            m.mix.onPlayEvent(finished(pick, metalTag))
            assertTrue(m.metalWeight() > start, "weight ${m.metalWeight()} after a finished mix play (was $start)")
        }

    @Test
    fun aLikeOutsideTheLiveMixTunesNothing() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val batch = m.mix.start()
            val pick = m.metalPick(batch)
            // The listener left the mix (Shell's Start radio, a Home mix): its songs are just songs now.
            m.observer.beginOccurrence()
            val before = m.mix.state.value
            m.mix.feedback(pick, liked = true)
            m.mix.feedback(batch.last { it.id != pick.id }, liked = false)
            val after = m.mix.state.value
            assertEquals(before.likes, after.likes)
            assertEquals(before.passes, after.passes)
            assertEquals(before.weights, after.weights)
            // Its own play's origin still counts (a like on the playing mix song).
            val origin = SurfaceTag.parse(metalTag)
            m.mix.feedback(pick, liked = true, origin = origin)
            assertEquals(before.likes + 1, m.mix.state.value.likes)
        }

    /** The Undo of "Never play" in the mix: the pass's genre cut, count and artist exclusion all go. */
    @Test
    fun undoingAPassPutsBackWhatItChanged() =
        runBlocking {
            // Each radio is the seed's own artist, so a passed artist has more songs the mix could serve.
            val m = mix(FakeSource(hits) { seed -> List(8) { song("$seed-r$it", artist = "Artist $seed") } })
            val opening = m.mix.start()
            val pick = m.metalPick(opening)
            val artist = pick.toTrackMeta().artistKey
            val start = m.metalWeight()
            m.mix.feedback(pick, liked = false, origin = SurfaceTag.parse(metalTag))
            assertTrue(m.metalWeight() < start, "the pass did not cut the genre")
            assertEquals(1, m.mix.state.value.passes)

            m.mix.undoPass(pick)
            assertEquals(start, m.metalWeight(), 1e-9)
            assertEquals(0, m.mix.state.value.passes)
            val played = opening.mapTo(mutableSetOf()) { it.id }
            val more = ArrayList<SongItem>()
            repeat(6) { more += m.mix.next(12, played).also { batch -> played += batch.map { it.id } } }
            assertTrue(more.any { it.toTrackMeta().artistKey == artist }, "$artist is still ruled out: ${more.map { it.id }}")

            // A second Undo, or one for a song never passed, changes nothing.
            m.mix.undoPass(pick)
            m.mix.undoPass(opening.last())
            assertEquals(0, m.mix.state.value.passes)
        }

    /** Control for the test above: without the Undo, the passed artist stays out for the session. */
    @Test
    fun aPassedArtistStaysOutWithoutUndo() =
        runBlocking {
            val m = mix(FakeSource(hits) { seed -> List(8) { song("$seed-r$it", artist = "Artist $seed") } })
            val opening = m.mix.start()
            val pick = m.metalPick(opening)
            val artist = pick.toTrackMeta().artistKey
            m.mix.feedback(pick, liked = false, origin = SurfaceTag.parse(metalTag))
            val played = opening.mapTo(mutableSetOf()) { it.id }
            val more = ArrayList<SongItem>()
            repeat(6) { more += m.mix.next(12, played).also { batch -> played += batch.map { it.id } } }
            assertTrue(more.isNotEmpty())
            assertTrue(more.none { it.toTrackMeta().artistKey == artist }, "$artist came back: ${more.map { it.id }}")
        }

    /** A radio of the seed's own artist, so passing that artist purges the candidates it pooled. */
    private fun artistRadio(seed: String) = List(8) { song("$seed-r$it", artist = "Artist $seed") }

    /** [batches] more batches after the songs [played], which they join. */
    private suspend fun Mix.serve(
        played: MutableSet<String>,
        batches: Int = 4,
    ): List<SongItem> {
        val out = ArrayList<SongItem>()
        repeat(batches) { out += mix.next(12, played).also { batch -> played += batch.map { it.id } } }
        return out
    }

    private fun SongItem.artistKey() = toTrackMeta().artistKey

    /** A pass on a song whose artist has candidates pooled from the first genre fill; YouTube brings nothing new after it. */
    private class Passed(
        val m: Mix,
        val passed: SongItem,
        val pooled: Set<String>,
        val played: MutableSet<String>,
    )

    private suspend fun passPooledArtist(): Passed {
        val source = FakeSource(hits) { artistRadio(it) }
        val m = mix(source)
        val played = m.mix.start().mapTo(mutableSetOf()) { it.id }
        // The first seed's radio is pooled; the seed hit is by the same artist.
        val seed = source.seeds.first()
        val pooled = artistRadio(seed).map { it.id }.filterTo(HashSet()) { it !in played }
        assertTrue(pooled.isNotEmpty())
        val passed = song(seed)
        m.mix.feedback(passed, liked = false, origin = SurfaceTag.parse(metalTag))
        // Nothing new from YouTube: only an Undo can bring the artist's songs back.
        source.radio = { emptyList() }
        source.hits = emptyList()
        return Passed(m, passed, pooled, played)
    }

    @Test
    fun undoingAPassPutsItsPurgedCandidatesBack() =
        runBlocking {
            val p = passPooledArtist()
            val artist = p.passed.artistKey()
            val during = p.m.serve(p.played)
            assertTrue(during.none { it.artistKey() == artist }, "$artist played while passed: ${during.map { it.id }}")

            p.m.mix.undoPass(p.passed)
            // A repeat Undo puts nothing back twice.
            p.m.mix.undoPass(p.passed)
            val after = p.m.serve(p.played)
            val back = after.filter { it.id in p.pooled }
            assertTrue(back.isNotEmpty(), "the purged candidates did not come back: ${after.map { it.id }}")
            assertEquals(after.size, after.distinctBy { it.id }.size, "served twice: ${after.map { it.id }}")
        }

    @Test
    fun aRestoredCandidateKeepsHowItWasOrdered() =
        runBlocking<Unit> {
            val p = passPooledArtist()
            // Batches between the pass and its Undo drop the pool bookkeeping of songs no longer pooled.
            p.m.serve(p.played)
            p.m.mix.undoPass(p.passed)
            val back = p.m.serve(p.played).first { it.id in p.pooled }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val current = MutableStateFlow<SongItem?>(null)
                p.m.observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
                current.value = back
                withTimeout(5_000) { while (p.m.observer.currentSong()?.id != back.id) delay(10) }
                val origin = assertNotNull(p.m.observer.currentOrigin(), "the restored song's play was not attributed")
                assertEquals("genre:metal", origin.row)
                assertNotNull(origin.served, "the restored song lost how it was ordered")
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun undoingOnePassKeepsTheArtistOutWhileAnotherHoldsIt() =
        runBlocking {
            val p = passPooledArtist()
            val artist = p.passed.artistKey()
            // A second pass on the same artist, another song.
            val second = song("${p.passed.id}-other", artist = p.passed.artists.first().name)
            p.m.mix.feedback(second, liked = false, origin = SurfaceTag.parse(metalTag))
            assertEquals(2, p.m.mix.state.value.passes)

            p.m.mix.undoPass(p.passed)
            val during = p.m.serve(p.played)
            assertTrue(during.none { it.artistKey() == artist }, "$artist came back while a pass holds it: ${during.map { it.id }}")

            // Undoing the last pass brings the artist back, with what the first pass purged.
            p.m.mix.undoPass(second)
            assertEquals(0, p.m.mix.state.value.passes)
            val after = p.m.serve(p.played)
            assertTrue(after.any { it.id in p.pooled }, "the first pass's candidates did not come back: ${after.map { it.id }}")
        }

    @Test
    fun undoingAPassPutsPurgedMoreLikeSongsBack() =
        runBlocking {
            val source = FakeSource(hits) { artistRadio(it) }
            val m = mix(source)
            val played = m.mix.start().mapTo(mutableSetOf()) { it.id }
            // A liked song seeds "more like"; its radio is by its own artist.
            val liked = song("L")
            m.mix.feedback(liked, liked = true, origin = SurfaceTag.parse(metalTag))
            val moreLike = artistRadio(liked.id).mapTo(HashSet()) { it.id }
            // "More like" is a random draw: ask one song at a time until its radio is pooled.
            var tries = 0
            while (liked.id !in source.seeds && tries++ < 60) played += m.mix.next(1, played).map { it.id }
            assertTrue(liked.id in source.seeds, "the liked song's radio never loaded")
            val pooled = moreLike - played
            assertTrue(pooled.isNotEmpty())

            // Undone before the next batch, which would drop the liked seed now that its artist is passed.
            val other = song("L-other", artist = liked.artists.first().name)
            m.mix.feedback(other, liked = false, origin = SurfaceTag.parse(metalTag))
            source.radio = { emptyList() }
            source.hits = emptyList()
            m.mix.undoPass(other)
            val back = m.serve(played, batches = 6).filter { it.id in pooled }
            assertTrue(back.isNotEmpty(), "the purged \"more like\" songs did not come back")
            assertTrue(back.all { m.mix.state.value.why[it.id] is InfinityWhy.MoreLike }, "${back.map { m.mix.state.value.why[it.id] }}")
        }

    /** A Never play that tunes nothing (the song played again outside the mix) leaves the mix's earlier pass in force. */
    @Test
    fun undoOfAPassThatTunedNothingKeepsAnEarlierOne() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val pick = m.metalPick(m.mix.start())
            m.mix.feedback(pick, liked = false, origin = SurfaceTag.parse(metalTag))
            val cut = m.metalWeight()
            // The listener left the mix, then played the song from a playlist and tapped Never play.
            m.observer.beginOccurrence()
            m.mix.feedback(pick, liked = false)
            m.mix.undoPass(pick)
            assertEquals(1, m.mix.state.value.passes, "the earlier pass was undone")
            assertEquals(cut, m.metalWeight(), 1e-9)
        }

    /** The "more like" reasons the mix has shown so far. */
    private suspend fun Mix.moreLikeWhys(opening: List<SongItem>): List<InfinityWhy.MoreLike> {
        val played = opening.mapTo(mutableSetOf()) { it.id }
        repeat(6) { played += mix.next(12, played).map { it.id } }
        return mix.state.value.why.values.filterIsInstance<InfinityWhy.MoreLike>()
    }

    @Test
    fun aKeptSongSeedsMoreLikeWithoutClaimingALike() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val opening = m.mix.start()
            val pick = m.metalPick(opening)
            // Heard to the end with no thumbs-up: kept, not liked.
            m.mix.onPlayEvent(finished(pick, metalTag))
            val whys = m.moreLikeWhys(opening)
            assertTrue(whys.isNotEmpty(), "the kept song seeded nothing")
            assertTrue(whys.all { !it.liked && it.title == pick.title }, "whys $whys")
            assertEquals(0, m.mix.state.value.likes)
        }

    @Test
    fun aLikedSongSeedsMoreLikeThatSaysLiked() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val opening = m.mix.start()
            val pick = m.metalPick(opening)
            // Kept first, then liked: the like wins.
            m.mix.onPlayEvent(finished(pick, metalTag))
            m.mix.feedback(pick, liked = true, origin = SurfaceTag.parse(metalTag))
            val whys = m.moreLikeWhys(opening).filter { it.title == pick.title }
            assertTrue(whys.isNotEmpty(), "the liked song seeded nothing")
            assertTrue(whys.all { it.liked }, "whys $whys")
        }

    @Test
    fun aRefillAfterTheMixWasLeftIsNotTagged() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val current = MutableStateFlow<SongItem?>(null)
                m.observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
                val batch = m.mix.start()
                current.value = batch.first()
                withTimeout(5_000) { while (m.observer.currentSong()?.id != batch.first().id) delay(10) }
                assertEquals(PlayPlace.INFINITY, m.observer.currentOrigin()?.place, "the mix's own song is tagged")
                m.observer.beginOccurrence()
                val more = m.mix.next(6, batch.mapTo(HashSet()) { it.id })
                assertTrue(more.isNotEmpty())
                current.value = more.first()
                withTimeout(5_000) { while (m.observer.currentSong()?.id != more.first().id) delay(10) }
                assertNull(m.observer.currentOrigin(), "a refill after the mix was left was tagged")
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun resteerKeepsListenerAddsAndTheNextTwoMixSongs() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val batch = m.firstBatch().map { it.id }
            assertTrue(batch.size >= 5)
            val (cur, m1, m2, m3, m4) = batch
            val queue = listOf(cur, "user1", m1, m2, m3, "user2", m4)
            assertEquals(setOf(4, 6), m.mix.resteerRemovals(queue, currentIndex = 0))
            // Once the listener has left the mix, re-steering removes nothing.
            m.observer.beginOccurrence()
            assertEquals(emptySet(), m.mix.resteerRemovals(queue, currentIndex = 0))
        }

    @Test
    fun aStartThatFindsNothingLeavesThePlayingMixAsItWas() =
        runBlocking {
            val source = FakeSource(hits) { radioOf(it) }
            val m = mix(source)
            val batch = m.firstBatch().map { it.id }
            val before = m.mix.state.value
            val occurrence = m.observer.occurrence()
            source.hits = emptyList()
            source.radio = { emptyList() }
            // A phrase nothing answers to: no songs of its own, and every pool runs dry.
            m.mix.setGenres(emptyList())
            assertEquals(emptyList(), m.mix.start(InfinitySeed.phrase("no such thing")))
            assertEquals(occurrence, m.observer.occurrence(), "the playing mix lost its occurrence")
            assertEquals(before.why, m.mix.state.value.why)
            assertNull(m.mix.state.value.seed)
            assertEquals((3 until batch.size).toSet(), m.mix.resteerRemovals(batch, currentIndex = 0))
        }

    @Test
    fun aDraftIsNotTheMixsUntilItIsCommitted() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val batch = m.firstBatch().map { it.id }
            val before = m.mix.state.value.why
            val draft = m.mix.draft(4, batch.toSet())
            val ids = draft.songs.map { it.id }
            assertEquals(4, ids.size)
            assertEquals(before, m.mix.state.value.why)
            val queue = batch.take(3) + ids
            assertEquals(emptySet(), m.mix.resteerRemovals(queue, currentIndex = 0), "a draft already counted as the mix's")
            assertEquals(ids, m.mix.commit(draft).map { it.id })
            assertEquals((3..6).toSet(), m.mix.resteerRemovals(queue, currentIndex = 0))
            // The player took only the first two.
            m.mix.retract(draft, ids.drop(2).toSet())
            assertEquals(setOf(3, 4), m.mix.resteerRemovals(queue, currentIndex = 0))
            assertTrue(m.mix.state.value.why.keys.none { it in ids.drop(2) })
        }

    @Test
    fun temporaryArtistFilterChecksAllCreditsAndDoesNotChangeSavedPreferences() = runBlocking {
        fun credit(song: SongItem) = song.copy(artists = song.artists + ArtistTiny("guest", "Guest"))
        val m = mix(FakeSource(hits.map(::credit)) { radioOf(it).map(::credit) })
        m.firstBatch()
        assertTrue(m.mix.draft(4, emptySet(), setOf("guest")).songs.isEmpty())
        assertTrue(m.mix.draft(4, emptySet()).songs.isNotEmpty())
    }

    @Test
    fun aDraftForAnEarlierMixIsRefused() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            m.firstBatch()
            val draft = m.mix.draft(4, emptySet())
            m.mix.start()
            assertEquals(emptyList(), m.mix.commit(draft))
        }

    /** Nothing heard and nothing picked: the mix opened with Home's songs follows them, and never says "kept on". */
    @Test
    fun aMixOpenedWithSongsFromHomeGoesOnFromThem() =
        runBlocking {
            val m = mix(FakeSource(emptyList()) { radioOf(it) }, genres = emptyList())
            assertEquals(emptyList(), m.mix.start())
            val home = List(4) { song("home$it") }
            m.mix.openWith(home)
            val more = m.mix.next(6, home.mapTo(HashSet()) { it.id })
            assertTrue(more.isNotEmpty(), "the mix ran dry after its opening")
            assertTrue(more.all { m.mix.state.value.why[it.id] is InfinityWhy.Seed })
        }

    // ---- The blend shown against the dial's aim (first session) --------------------------------

    @Test
    fun aSparseProfileReportsZeroFavouritesAgainstItsTarget() =
        runBlocking {
            discoveryDialState.value = 0.5
            val m = mix(FakeSource(hits) { radioOf(it) })
            assertEquals(0, m.mix.favouriteCount())
            val batch = m.firstBatch()
            assertTrue(batch.isNotEmpty())
            val blend = assertNotNull(m.mix.state.value.blend)
            assertEquals(0.475, blend.target, 1e-9)
            assertEquals(0, blend.familiar)
            assertEquals(0, blend.favouritesAvailable)
            assertEquals(batch.size, blend.total)
        }

    @Test
    fun likedSongsCountAsFavourites() =
        runBlocking {
            val liked = List(3) { song("fav$it") }
            // A liked song the song cache has never seen cannot be queued, so it is not counted.
            val votes = Votes(liked = liked.map { it.id }.toSet() + "fav-unknown")
            val m = mix(FakeSource(hits) { radioOf(it) }, votes, known = liked)
            assertEquals(3, m.mix.favouriteCount())
            discoveryDialState.value = 0.0
            m.firstBatch()
            val blend = assertNotNull(m.mix.state.value.blend)
            assertEquals(3, blend.favouritesAvailable)
            assertEquals(3, blend.familiar, "every favourite is used when the dial asks for mostly favourites")
        }

    // ---- Opening at once -------------------------------------------------------------------------

    @Test
    fun anOpeningWithFavouritesTouchesNoNetwork() =
        runBlocking {
            val liked = List(3) { song("fav$it") }
            // Past "Familiar", the opening's discovery slots run too, and must not stock the empty genre pool.
            for (dial in listOf(0.0, 0.5, 1.0)) {
                infinityStateFlow.value = InfinityState()
                val source = FakeSource(hits) { radioOf(it) }
                val m = mix(source, Votes(liked = liked.map { it.id }.toSet()), known = liked)
                discoveryDialState.value = dial
                val head = m.mix.start()
                assertTrue(head.size in 1..2, "dial $dial: opened with ${head.size} songs")
                assertTrue(head.all { m.mix.state.value.why[it.id] == InfinityWhy.Familiar }, "dial $dial: opened with ${head.map { it.id }}")
                assertEquals(0, source.searches, "dial $dial: searched")
                assertEquals(emptyList(), source.seeds, "dial $dial: loaded radios")
            }
        }

    @Test
    fun anOpeningAfterALikeLoadsNoRadio() =
        runBlocking {
            val liked = List(3) { song("fav$it") }
            // "More like" is a random draw: several seeds make sure the opening was offered it.
            for (seed in 1..8) {
                infinityStateFlow.value = InfinityState()
                val source = FakeSource(hits) { radioOf(it) }
                val m = mix(source, Votes(liked = liked.map { it.id }.toSet()), known = liked, seed = seed)
                val first = m.mix.start()
                m.mix.feedback(first.first(), liked = true, origin = SurfaceTag.parse(metalTag))
                val head = m.mix.start()
                assertTrue(head.isNotEmpty(), "seed $seed: nothing opened")
                assertEquals(0, source.searches, "seed $seed: searched")
                assertEquals(emptyList(), source.seeds, "seed $seed: the opening loaded a liked song's radio")
            }
        }

    @Test
    fun aNewMixShowsNoBlendUntilItsRestArrives() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            m.firstBatch()
            assertNotNull(m.mix.state.value.blend)
            discoveryDialState.value = 0.0
            val head = m.mix.start()
            assertNull(m.mix.state.value.blend, "the last mix's blend showed for the new one")
            val rest = m.mix.next(INFINITY_FIRST_BATCH - head.size, head.mapTo(HashSet()) { it.id })
            assertTrue(rest.isNotEmpty())
            val blend = assertNotNull(m.mix.state.value.blend)
            assertEquals(0.85, blend.target, 1e-9)
            assertEquals(head.size + rest.size, blend.total)
        }

    @Test
    fun anOpeningWithoutFavouritesStillPlays() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val head = m.mix.start()
            assertTrue(head.size in 1..2, "opened with ${head.size} songs")
        }

    @Test
    fun theOpeningAndItsRestReportOneBlend() =
        runBlocking {
            val liked = List(3) { song("fav$it") }
            val m = mix(FakeSource(hits) { radioOf(it) }, Votes(liked = liked.map { it.id }.toSet()), known = liked)
            discoveryDialState.value = 0.0
            val head = m.mix.start()
            assertNull(m.mix.state.value.blend, "the opening alone reported a blend")
            val rest = m.mix.next(INFINITY_FIRST_BATCH - head.size, head.mapTo(HashSet()) { it.id })
            val blend = assertNotNull(m.mix.state.value.blend)
            assertEquals(head.size + rest.size, blend.total)
            assertEquals(3, blend.favouritesAvailable)
            assertEquals(3, blend.familiar)
        }

    @Test
    fun aGenreFillFetchesItsSeedRadiosTogether() =
        runBlocking {
            val source = FakeSource(hits, radioDelayMs = 50) { radioOf(it) }
            val m = mix(source)
            assertEquals(1, m.mix.next(1, emptySet()).size)
            assertEquals(2, source.seeds.size, "seeded ${source.seeds}")
            assertEquals(2, source.maxInFlight)
        }

    @Test
    fun countingFavouritesLeavesTheNextBatchUnchanged() =
        runBlocking {
            val liked = List(4) { song("fav$it") }

            suspend fun batch(count: Boolean): List<String> {
                infinityStateFlow.value = InfinityState()
                val m = mix(FakeSource(hits) { radioOf(it) }, Votes(liked = liked.map { it.id }.toSet()), known = liked)
                if (count) repeat(3) { m.mix.favouriteCount() }
                return m.mix.start().map { it.id }
            }
            assertEquals(batch(count = false), batch(count = true), "counting drew random numbers")
        }

    // ---- Taste corners steer the familiar side too ----------------------------------------------------

    private val alpha = List(4) { song("alpha$it") }
    private val beta = List(4) { song("beta$it") }

    /** Vectors that put [alpha] and [beta] in two taste clusters far apart. */
    private fun corners() =
        InMemoryEmbeddingStore().apply {
            alpha.forEachIndexed { i, s -> putTrack(TrackKey.youtube(s.id), cornerVector(0, 2 + i)) }
            beta.forEachIndexed { i, s -> putTrack(TrackKey.youtube(s.id), cornerVector(1, 6 + i)) }
        }

    private fun cornerVector(
        main: Int,
        side: Int,
    ) = FloatArray(EMBEDDING_DIM).also {
        it[main] = 1f
        it[side] = 0.2f
    }

    // Three finishes each, days ago: every one an equal favourite.
    private fun cornerPlays() = (alpha + beta).flatMap { s -> List(3) { finished(s, null).copy(startedAtMs = t0 - (10L + it) * DAY_MS) } }

    private suspend fun Mix.cornerOf(song: SongItem) = taste.profile().clusters.first { TrackKey.youtube(song.id) in it.members }

    private fun List<SongItem>.ids() = mapTo(HashSet()) { it.id }

    @Test
    fun aLessCornerKeepsItsSongsOutOfTheFamiliarPicks() =
        runBlocking {
            discoveryDialState.value = 0.0
            val m = mix(FakeSource(hits) { radioOf(it) }, known = alpha + beta, plays = cornerPlays(), embeddings = corners())
            val less = m.cornerOf(alpha[0])
            assertEquals(alpha.map { TrackKey.youtube(it.id) }.toSet(), less.members.toSet(), "the fixture's corners")
            assertEquals(8, m.mix.favouriteCount())

            m.taste.steerCluster(less, ClusterSteer.LESS)
            assertEquals(4, m.mix.favouriteCount(), "the Less corner's songs are no longer favourites")
            val batch = m.firstBatch()
            val familiar = batch.filter { m.mix.state.value.why[it.id] == InfinityWhy.Familiar }
            assertTrue(familiar.isNotEmpty())
            assertTrue(familiar.none { it.id in alpha.ids() }, "served from the Less corner: ${familiar.map { it.id }}")
        }

    @Test
    fun aMoreCornerLeadsTheFamiliarOpeningMoreOften() =
        runBlocking {
            discoveryDialState.value = 0.0

            suspend fun firstFamiliar(
                seed: Int,
                more: Boolean,
            ): String? {
                infinityStateFlow.value = InfinityState()
                val m = mix(FakeSource(hits) { radioOf(it) }, known = alpha + beta, seed = seed, plays = cornerPlays(), embeddings = corners())
                if (more) m.taste.steerCluster(m.cornerOf(alpha[0]), ClusterSteer.MORE)
                return m.mix.start().firstOrNull { m.mix.state.value.why[it.id] == InfinityWhy.Familiar }?.id
            }
            var plain = 0
            var steered = 0
            for (seed in 1..12) {
                // The same seed draws the same shuffle, so the boost can only move a corner song up.
                val before = firstFamiliar(seed, more = false)
                val after = firstFamiliar(seed, more = true)
                if (before in alpha.ids()) {
                    plain++
                    assertTrue(after in alpha.ids(), "seed $seed: More of this lost the lead to $after")
                }
                if (after in alpha.ids()) steered++
            }
            assertTrue(steered > plain, "More of this led $steered of 12 openings, against $plain without it")
        }

    // ---- Picking the mix up after a relaunch --------------------------------------------------------

    /** The same app relaunched on [m1]'s turtle.db: nothing kept in memory, the process-wide state included. */
    private suspend fun relaunch(m1: Mix): Mix {
        infinityStateFlow.value = InfinityState()
        return mix(FakeSource(hits) { radioOf(it) }, store = m1.store)
    }

    /** The queue the player restores: the mix's songs, with one the listener added after the playing one. */
    private fun queueOf(batch: List<SongItem>) = batch.map { it.id }.toMutableList().apply { add(1, "user1") }

    @Test
    fun aRestoredMixKeepsItsReasonsAndKeepsSteering() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            assertTrue(batch.size >= 5)
            val queue = queueOf(batch)
            val whyBefore = m1.mix.state.value.why
            val m2 = relaunch(m1)

            assertTrue(m2.mix.resume(queue, currentIndex = 0))
            for (s in batch) assertEquals(whyBefore[s.id], m2.mix.state.value.why[s.id], "reason of ${s.id}")
            val removals = m2.mix.resteerRemovals(queue, currentIndex = 0)
            assertTrue(removals.isNotEmpty(), "re-steering the resumed mix removed nothing")
            assertTrue(1 !in removals, "the listener's add was removed")
            assertTrue(2 !in removals && 3 !in removals, "the next two mix songs were removed: $removals")
            // The queued mix songs count as served, so a refill never brings them again.
            val more = m2.mix.next(6, emptySet())
            assertTrue(more.isNotEmpty())
            val old = batch.mapTo(HashSet()) { it.id }
            assertTrue(more.none { it.id in old }, "served again: ${more.map { it.id }}")
        }

    @Test
    fun aResumedMixTagsItsQueuedSongs() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            val m2 = relaunch(m1)
            assertTrue(m2.mix.resume(queueOf(batch), currentIndex = 0))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val current = MutableStateFlow<SongItem?>(null)
                m2.observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
                current.value = batch[1]
                withTimeout(5_000) { while (m2.observer.currentSong()?.id != batch[1].id) delay(10) }
                assertEquals(PlayPlace.INFINITY, m2.observer.currentOrigin()?.place, "the next mix song is tagged")
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun aLikeOnTheSongPlayingAtRelaunchTunesTheResumedMix() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            val m2 = relaunch(m1)
            assertTrue(m2.mix.resume(queueOf(batch), currentIndex = 0))
            val before = m2.mix.state.value.likes
            // The playing song started before the resume, so its play carries no tag.
            m2.mix.feedback(batch[0], liked = true)
            assertEquals(before + 1, m2.mix.state.value.likes)
        }

    @Test
    fun resumeRefusesAQueueThatIsNotTheMix() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            val m2 = relaunch(m1)
            // A playlist that happens to hold one of the mix's songs.
            val playlist = listOf(batch[0].id) + List(10) { "p$it" }
            assertFalse(m2.mix.resume(playlist, currentIndex = 0))
            assertEquals(emptySet(), m2.mix.resteerRemovals(playlist, currentIndex = 0))
            // A mix already started in this run is never replaced by the old one.
            m2.mix.start()
            assertFalse(m2.mix.resume(queueOf(batch), currentIndex = 0))
        }

    @Test
    fun aResumedMixKeepsWhetherASeedWasLikedOrKept() =
        runBlocking {
            val liked = List(3) { song("fav$it") }
            val source = FakeSource(hits) { radioOf(it) }
            val m1 = mix(source, Votes(liked = liked.map { it.id }.toSet()), known = liked)
            val opening = m1.mix.start()
            val rest = m1.mix.next(INFINITY_FIRST_BATCH - opening.size, opening.mapTo(HashSet()) { it.id })
            val kept = m1.metalPick(rest)
            // The genre fills already served the hits' own radios, so the kept song's radio brings new songs.
            source.radio = { seed -> if (seed == kept.id) List(8) { song("$seed-more$it") } else radioOf(seed) }
            // Heard to the end with no thumbs-up: kept, not liked.
            m1.mix.onPlayEvent(finished(kept, metalTag))
            m1.moreLikeWhys(opening + rest)
            val whyBefore = m1.mix.state.value.why
            assertTrue(whyBefore.values.any { it is InfinityWhy.MoreLike && !it.liked }, "no kept reason: $whyBefore")
            assertTrue(InfinityWhy.Familiar in whyBefore.values, "no familiar reason: $whyBefore")
            val m2 = relaunch(m1)

            assertTrue(m2.mix.resume(whyBefore.keys.toList(), currentIndex = 0))
            assertEquals(whyBefore, m2.mix.state.value.why)
        }

    @Test
    fun aReasonSavedBeforeTheLikedFlagClaimsNoLike() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            // The format before liked and kept-on seeds were told apart.
            m1.store.setPref("infinity_why", "a\tmorelike:Song X\nb\tfamiliar")
            val m2 = relaunch(m1)
            assertTrue(m2.mix.resume(listOf("a", "b"), currentIndex = 0))
            assertEquals(InfinityWhy.MoreLike("Song X", liked = false), m2.mix.state.value.why["a"])
            assertEquals(InfinityWhy.Familiar, m2.mix.state.value.why["b"])
        }

    /** The player's queue as Shell sees it; [show] replaces it, as a playlist tapped elsewhere does. */
    private class ShownQueue(queue: List<SongItem>) : PlaybackController {
        private val shown = MutableStateFlow(PlaybackUiState(currentSong = queue.first(), isPlaying = true, queue = queue, currentQueueIndex = 0))
        override val state: StateFlow<PlaybackUiState> = shown

        fun show(
            queue: List<SongItem>,
            index: Int = 0,
        ) {
            shown.value = PlaybackUiState(currentSong = queue[index], isPlaying = true, queue = queue, currentQueueIndex = index)
        }

        override fun play(
            song: SongItem,
            queue: List<SongItem>,
            songsOnly: Boolean,
        ) = Unit

        override fun shuffleQueue(
            songs: List<SongItem>,
            queueTitle: String?,
            songsOnly: Boolean,
        ) = Unit

        override fun togglePlayPause() = Unit

        override fun seekTo(positionMs: Long) = Unit

        override fun skipToNext() = Unit

        override fun skipToPrevious() = Unit

        override fun setPlaybackSpeed(speed: Float) = Unit

        override fun startRadio(song: SongItem) = Unit

        override fun playNext(songs: List<SongItem>) = Unit

        override fun addToQueue(songs: List<SongItem>) = Unit
    }

    @Test
    fun aQueueStartedElsewhereAfterAResumeLeavesTheMix() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            val restored = batch.toMutableList().apply { add(1, song("user1")) }
            val player = ShownQueue(restored)
            infinityStateFlow.value = InfinityState()
            val m2 = mix(FakeSource(hits) { radioOf(it) }, store = m1.store, controller = { player })
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val current = MutableStateFlow<SongItem?>(null)
                m2.observer.attach(scope, current, MutableStateFlow(true), MutableSharedFlow<Unit>())
                // The restored song starts before Shell picks the mix up.
                current.value = batch[0]
                withTimeout(5_000) { while (m2.observer.currentSong()?.id != batch[0].id) delay(10) }
                assertTrue(m2.mix.resume(restored.map { it.id }, currentIndex = 0))
                val mixOccurrence = m2.observer.occurrence()

                // While it plays, the listener taps a playlist in upstream's screens holding a song the mix queued.
                val queuedByMix = batch[2]
                val playlist = listOf(song("p0"), queuedByMix)
                player.show(playlist)
                current.value = playlist[0]
                withTimeout(5_000) { while (m2.observer.currentSong()?.id != "p0") delay(10) }
                assertTrue(m2.observer.occurrence() > mixOccurrence, "the playlist stayed in the mix's occurrence")
                val likes = m2.mix.state.value.likes
                m2.mix.feedback(queuedByMix, liked = true)
                assertEquals(likes, m2.mix.state.value.likes, "a like in the playlist tuned the mix")
                player.show(playlist, index = 1)
                current.value = queuedByMix
                withTimeout(5_000) { while (m2.observer.currentSong()?.id != queuedByMix.id) delay(10) }
                assertNull(m2.observer.currentOrigin(), "the playlist's play was attributed to the mix")
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun anAbandonedResumeLeavesTheMix() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            val m2 = relaunch(m1)
            assertTrue(m2.mix.resume(queueOf(batch), currentIndex = 0))
            val mixOccurrence = m2.observer.occurrence()
            m2.mix.abandonResume()
            assertTrue(m2.observer.occurrence() > mixOccurrence)
            val likes = m2.mix.state.value.likes
            m2.mix.feedback(batch[0], liked = true)
            assertEquals(likes, m2.mix.state.value.likes, "a like tuned the abandoned mix")
            assertEquals(emptySet(), m2.mix.resteerRemovals(queueOf(batch), currentIndex = 0))
        }

    @Test
    fun startFreshForgetsSavedReasons() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch()
            m1.mix.startFresh()
            val m2 = relaunch(m1)
            assertFalse(m2.mix.resume(batch.map { it.id }, currentIndex = 0))
            assertTrue(m2.mix.state.value.why.isEmpty())
        }

    // ---- Infinity from anything: a seeded mix ----------------------------------------------------

    private val seedSong = song("seed1", title = "Blinding Lights")

    private val seedTag =
        SurfaceTag.format(PlayOrigin(PlayPlace.INFINITY, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, row = "seed"))

    private fun Mix.whyOf(song: SongItem) = mix.state.value.why[song.id]

    @Test
    fun aSongSeedOpensOnTheSongThenItsRadio() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val head = m.mix.start(InfinitySeed.song(seedSong))
            assertEquals(seedSong.id, head.first().id, "the mix did not open on its seed")
            assertEquals(InfinityWhy.Seed(seedSong.title, start = true), m.whyOf(seedSong))
            assertEquals(InfinitySeedLabel(InfinitySeed.Kind.SONG, seedSong.title), m.mix.state.value.seed)

            val rest = m.mix.next(INFINITY_FIRST_BATCH - head.size, head.mapTo(HashSet()) { it.id })
            val lead = rest.take(INFINITY_FIRST_BATCH / 2)
            val radio = radioOf(seedSong.id).mapTo(HashSet()) { it.id }
            assertEquals(INFINITY_FIRST_BATCH / 2, lead.size)
            assertTrue(lead.all { it.id in radio }, "lead ${lead.map { it.id }}")
            assertTrue(lead.all { m.whyOf(it) == InfinityWhy.Seed(seedSong.title) }, "${lead.map { m.whyOf(it) }}")
        }

    @Test
    fun aSeedLeadsTheFirstBatchOverPickedGenres() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val batch = m.firstBatch(InfinitySeed.song(seedSong))
            val lead = batch.filter { it.id != seedSong.id }.take(INFINITY_FIRST_BATCH / 2)
            assertEquals(INFINITY_FIRST_BATCH / 2, lead.size)
            assertTrue(lead.all { m.whyOf(it) is InfinityWhy.Seed }, "${lead.map { m.whyOf(it) }}")
            assertTrue(lead.none { m.whyOf(it) == InfinityWhy.Genre("metal") })
            // Control: the same mix without a seed opens with the picked genre.
            infinityStateFlow.value = InfinityState()
            val plain = mix(FakeSource(hits) { radioOf(it) })
            val plainBatch = plain.firstBatch()
            assertTrue(plainBatch.any { plain.whyOf(it) == InfinityWhy.Genre("metal") })
        }

    @Test
    fun aSeededMixTakesFavouritesOnlyFromTheSeedsArtists() =
        runBlocking {
            val seed = song("seed1", artist = "Band S")
            val mine = song("fav-s", artist = "Band S")
            val other = song("fav-o", artist = "Band O")
            val m = mix(FakeSource(hits) { radioOf(it) }, Votes(liked = setOf(mine.id, other.id)), known = listOf(mine, other))
            discoveryDialState.value = 0.0
            assertEquals(2, m.mix.favouriteCount())
            val head = m.mix.start(InfinitySeed.song(seed))
            // The dial's explanation counts only what the seeded mix can pick.
            assertEquals(1, m.mix.favouriteCount())
            val played = head.mapTo(mutableSetOf()) { it.id }
            val all = head + m.serve(played, batches = 3)
            assertTrue(other.id !in all.map { it.id }, "a favourite by another artist played: ${all.map { it.id }}")
            assertTrue(mine.id in all.map { it.id }, "the seed artist's favourite never played: ${all.map { it.id }}")
        }

    @Test
    fun aPhraseSeedSearchesThePhrase() =
        runBlocking {
            val source = FakeSource(hits) { radioOf(it) }
            val m = mix(source)
            val batch = m.firstBatch(InfinitySeed.phrase("  rainy sunday jazz "))
            assertTrue("rainy sunday jazz" in source.queries, "searched ${source.queries}")
            assertEquals(InfinitySeedLabel(InfinitySeed.Kind.PHRASE, "rainy sunday jazz"), m.mix.state.value.seed)
            val seeded = batch.filter { m.whyOf(it) is InfinityWhy.Seed }
            assertTrue(seeded.size >= INFINITY_FIRST_BATCH / 2, "${batch.map { m.whyOf(it) }}")
            assertTrue(seeded.all { m.whyOf(it) == InfinityWhy.Seed("rainy sunday jazz") })
        }

    @Test
    fun aPlainStartOrDropSeedEndsTheSeed() =
        runBlocking {
            val m = mix(FakeSource(hits) { radioOf(it) })
            val head = m.mix.start(InfinitySeed.song(seedSong))
            assertNotNull(m.mix.state.value.seed)
            m.mix.dropSeed()
            assertNull(m.mix.state.value.seed)
            val played = head.mapTo(mutableSetOf()) { it.id }
            val more = m.serve(played, batches = 2)
            assertTrue(more.isNotEmpty())
            assertTrue(more.none { m.whyOf(it) is InfinityWhy.Seed }, "${more.map { m.whyOf(it) }}")

            m.mix.start(InfinitySeed.song(seedSong))
            assertNotNull(m.mix.state.value.seed)
            val plain = m.firstBatch()
            assertNull(m.mix.state.value.seed)
            assertTrue(plain.none { m.whyOf(it) is InfinityWhy.Seed }, "${plain.map { m.whyOf(it) }}")
        }

    @Test
    fun aPassOnASeedPickPurgesTheArtistAndUndoRestoresIt() =
        runBlocking {
            val source = FakeSource(hits) { artistRadio(it) }
            val m = mix(source)
            val played = m.mix.start(InfinitySeed.song(seedSong)).mapTo(mutableSetOf()) { it.id }
            val pick = m.mix.next(1, played).single()
            played += pick.id
            assertTrue(m.whyOf(pick) is InfinityWhy.Seed, "${m.whyOf(pick)}")
            val artist = pick.artistKey()
            val pooled = artistRadio(seedSong.id).map { it.id }.filterTo(HashSet()) { it !in played }
            assertTrue(pooled.isNotEmpty())

            m.mix.feedback(pick, liked = false, origin = SurfaceTag.parse(seedTag))
            // Nothing new from YouTube: only an Undo can bring the artist's songs back.
            source.radio = { emptyList() }
            source.hits = emptyList()
            val during = m.serve(played)
            assertTrue(during.none { it.artistKey() == artist }, "$artist played while passed: ${during.map { it.id }}")

            m.mix.undoPass(pick)
            val back = m.serve(played, batches = 6).filter { it.id in pooled }
            assertTrue(back.isNotEmpty(), "the purged seed songs did not come back")
            assertTrue(back.all { m.whyOf(it) is InfinityWhy.Seed }, "${back.map { m.whyOf(it) }}")
        }

    @Test
    fun aYouTubeCategoryPickStocksFromTheCategoryAndSurvivesRestore() =
        runBlocking {
            val catSongs = List(8) { song("cat$it") }
            val source = FakeSource(hits) { radioOf(it) }.apply { categorySongs = { _, _ -> catSongs } }
            val m = mix(source)
            val cat = InfinityCategories.of(BrowseItem(id = "FEmusic_moods_and_genres_category", title = "Chill", params = "ggMPOg1uX1"))
            assertTrue(InfinityCategories.isCategory(cat.id))
            assertEquals(cat.id, InfinityCategories.of(BrowseItem(id = "FEmusic_moods_and_genres_category", title = "Calme", params = "ggMPOg1uX1")).id, "the id changed with the title's language")

            m.mix.setGenres(listOf("metal", cat.id), listOf(cat))
            assertEquals(listOf("metal", cat.id), m.mix.state.value.genres)
            assertEquals("Chill", m.mix.state.value.genreTitles[cat.id])
            val picks = m.serve(mutableSetOf(), batches = 3)
            assertTrue(picks.any { m.whyOf(it) == InfinityWhy.Genre(cat.id) }, "${picks.map { m.whyOf(it) }}")
            assertTrue("FEmusic_moods_and_genres_category" to "ggMPOg1uX1" in source.categories)

            infinityStateFlow.value = InfinityState()
            val m2 = mix(FakeSource(hits) { radioOf(it) }, store = m.store, genres = null)
            assertEquals(listOf("metal", cat.id), m2.mix.state.value.genres)
            assertEquals("Chill", m2.mix.state.value.genreTitles[cat.id])

            m2.mix.setGenres(listOf("yt:unknown"))
            assertEquals(emptyList(), m2.mix.state.value.genres)
        }

    @Test
    fun resumeKeepsASeedThatCanStillStock() =
        runBlocking {
            val m1 = mix(FakeSource(hits) { radioOf(it) })
            val batch = m1.firstBatch(InfinitySeed.phrase("rainy sunday jazz"))
            val m2 = relaunch(m1)
            assertTrue(m2.mix.resume(queueOf(batch), currentIndex = 0))
            assertEquals(InfinitySeedLabel(InfinitySeed.Kind.PHRASE, "rainy sunday jazz"), m2.mix.state.value.seed)
            assertTrue(batch.any { m2.whyOf(it) == InfinityWhy.Seed("rainy sunday jazz") }, "${batch.map { m2.whyOf(it) }}")

            // A song seed whose song the relaunched app no longer knows cannot stock the mix: its label goes, its reasons stay.
            infinityStateFlow.value = InfinityState()
            val m3 = mix(FakeSource(hits) { radioOf(it) })
            val songBatch = m3.firstBatch(InfinitySeed.song(seedSong))
            val m4 = relaunch(m3)
            assertTrue(m4.mix.resume(queueOf(songBatch), currentIndex = 0))
            assertNull(m4.mix.state.value.seed)
            assertEquals(InfinityWhy.Seed(seedSong.title, start = true), m4.whyOf(seedSong))
        }

    @Test
    fun aRestoreDuringASeededMixKeepsTheSeedsStock() =
        runBlocking {
            // A radio long enough that the seed's pool stays stocked through two batches.
            val source = FakeSource(hits) { id -> List(30) { song("$id-r$it") } }
            val m = mix(source)
            val head = m.mix.start(InfinitySeed.song(seedSong))
            val first = head + m.mix.next(INFINITY_FIRST_BATCH - head.size, head.mapTo(HashSet()) { it.id })
            val seedRadios = source.seeds.count { it == seedSong.id }
            assertTrue(seedRadios >= 1, "the seed's radio was never fetched")

            // Turtle's data restored from a backup while the mix plays.
            m.mix.reload()
            val more = m.mix.next(INFINITY_FIRST_BATCH, first.mapTo(HashSet()) { it.id })
            assertTrue(more.any { m.whyOf(it) is InfinityWhy.Seed }, "the seed stopped stocking the mix: ${more.map { m.whyOf(it) }}")
            assertEquals(seedRadios, source.seeds.count { it == seedSong.id }, "the seed's stocked songs were thrown away and fetched again")
        }
}
