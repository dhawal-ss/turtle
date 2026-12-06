package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.HOUR_MS
import app.turtleplayer.core.MINUTE_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.PlayEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Home shelves while the co-listening packs are missing: an EMPTY embedding store, real history
 * and an upstream (YouTube-like) radio.
 */
class HistoryShelvesTest {
    private val world = SyntheticWorld()
    private val user = world.user(0)
    private val history = world.history(user)
    private val clock = MutableClock(history.last().startedAtMs + 30 * MINUTE_MS)

    /** Deterministic fake radio: tracks of the seed's genre, then of the next genre, rotated per seed. Records every call. */
    private class FakeRadio(private val world: SyntheticWorld, private val latencyMs: Long = 0) : RecommendationSource {
        val calls = ArrayList<TrackKey>()

        override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> {
            calls += seed.key
            if (latencyMs > 0) delay(latencyMs)
            val g = world.trackGenre.getValue(seed.key)
            val genre = world.tracksOfGenre(g)
            val shift = genre.indexOf(seed).coerceAtLeast(0)
            val pool = genre.drop(shift) + genre.take(shift) + world.tracksOfGenre((g + 1) % world.genres)
            return pool.filter { it.key != seed.key }.take(limit)
        }
    }

    private suspend fun engine(
        events: List<PlayEvent> = history,
        upstream: RecommendationSource? = FakeRadio(world),
        store: EmbeddingStore = InMemoryEmbeddingStore(world.dim),
        controls: UserControls = UserControls(),
    ) = TasteEngine(
        events = InMemoryPlayEventStore().also { it.appendAll(events) },
        store = store, catalog = world.catalog, upstream = upstream, clock = clock, random = Random(7), controls = controls,
    )

    private fun assertSpacing(items: List<QueueItem>, spacing: Int) {
        val artists = items.map { it.track.artistKey }
        for (i in artists.indices) assertFalse(artists[i] in artists.subList(maxOf(0, i - spacing), i), "spacing broken: $artists")
    }

    @Test
    fun homeWithoutVectorsHasAllHistoryShelvesInOrder() = runTest {
        val radio = FakeRadio(world)
        val engine = engine(upstream = radio)
        val profile = engine.profile()
        assertTrue(profile.clusters.isEmpty(), "no vectors, no clusters")
        val shelves = engine.homeShelves()
        val kinds = shelves.map { it.kind }.distinct()
        val order = listOf(ShelfKind.DAILY_MIX, ShelfKind.MORE_LIKE, ShelfKind.ON_REPEAT, ShelfKind.WEEKLY_DISCOVERY, ShelfKind.FRESH_FOR_YOU, ShelfKind.REDISCOVER)
        assertEquals(order.take(4), kinds.take(4), "kinds: $kinds")
        assertEquals(kinds.sortedBy { order.indexOf(it) }, kinds)
        assertTrue(shelves.all { it.items.isNotEmpty() })
        assertEquals(shelves.size, shelves.map { it.id }.toSet().size, "unique ids")
        assertTrue(radio.calls.size <= 5, "bounded upstream calls: ${radio.calls.size}")
        assertEquals(radio.calls.size, radio.calls.toSet().size, "each seed fetched once")
    }

    @Test
    fun onRepeatHoldsTheirMostFinishedRecentTracks() = runTest {
        val engine = engine()
        val profile = engine.profile()
        val shelf = engine.homeShelves().single { it.kind == ShelfKind.ON_REPEAT }
        assertEquals(Reason.OnRepeat, shelf.reason)
        assertTrue(shelf.items.size in 10..20, "size ${shelf.items.size}")
        val cutoff = clock.now - 30 * DAY_MS
        for (item in shelf.items) {
            val s = assertNotNull(profile.track(item.key))
            assertTrue(s.lastPlayedMs >= cutoff && s.finishes > 0 && s.affinity > 0, "recent and finished: $s")
            assertEquals(SlotKind.FAMILIAR, item.slot)
        }
        // The top item is among the most-finished tracks of the last 30 days.
        val finishes30 = history.filter { it.startedAtMs >= cutoff && it.isFinished }.groupingBy { it.trackKey }.eachCount()
        val best = finishes30.values.max()
        assertTrue(finishes30.getValue(shelf.items.first().key) >= best - 2, "top: ${finishes30[shelf.items.first().key]} of max $best")
        assertTrue(shelf.items.zipWithNext().none { (a, b) -> a.track.artistKey == b.track.artistKey }, "no artist back to back")

        // Finished once lately is "recently played", not "on repeat".
        val once = history.filter { it.isFinished }.groupBy { it.trackKey }.filterValues { it.size == 1 }.keys
        assertTrue(shelf.items.none { it.key in once })

        val dropped = shelf.items.first()
        engine.lessLikeThis(dropped.lessLikeThis)
        assertTrue(engine.onRepeat().items.none { it.key == dropped.key })
    }

    @Test
    fun artistMixesCoverDistinctTopArtistsWithMostlyDistinctTracks() = runTest {
        val engine = engine()
        val profile = engine.profile()
        val mixes = engine.homeShelves().filter { it.kind == ShelfKind.DAILY_MIX }
        assertEquals(3, mixes.size)
        val artists = mixes.map { (it.reason as Reason.DailyMix).seedArtist }
        assertEquals(3, artists.filterNotNull().toSet().size, "distinct artists: $artists")
        val top = profile.topArtists(10).map { it.artist }
        assertTrue(artists.all { it in top.take(5) }, "top-affinity artists: $artists vs $top")
        for (mix in mixes) {
            val reason = mix.reason as Reason.DailyMix
            assertEquals(listOf(reason.seedArtist!!), reason.topArtists)
            assertTrue(mix.items.size >= 20, "mix size ${mix.items.size}")
            assertTrue(mix.items.count { it.track.artistKey == reason.seedArtist } >= 3, "mix of ${reason.seedArtist} holds its artist: ${mix.items.map { it.track.artistKey }}")
            val familiar = mix.items.count { profile.hasHeard(it.key) }.toDouble() / mix.items.size
            // The plan is 60% familiar; this synthetic listener has heard nearly all of their genres,
            // so discovery slots run short of supply and fall back to familiar ones.
            assertTrue(familiar in 0.5..0.85, "familiar share $familiar")
            assertSpacing(mix.items, 3)
        }
        for (i in mixes.indices) for (j in i + 1 until mixes.size) {
            val shared = mixes[i].items.map { it.key }.intersect(mixes[j].items.map { it.key }.toSet()).size
            // Mixes 1 and 2 seed from the same 48-track genre here, so some sharing is unavoidable.
            assertTrue(shared * 3 <= minOf(mixes[i].items.size, mixes[j].items.size), "mixes $i and $j share $shared tracks")
        }
        assertEquals(mixes.map { it.id }, engine.dailyMixes().map { it.id })
    }

    @Test
    fun moreLikeWithoutVectorsUsesTheSeedRadioAndExcludesTheSeed() = runTest {
        val engine = engine()
        val shelf = engine.homeShelves().single { it.kind == ShelfKind.MORE_LIKE }
        val seed = when (val r = shelf.reason) {
            is Reason.BecauseYouReplayed -> r.track
            is Reason.BecauseYouLiked -> r.track
            else -> error("replayed or liked pick expected: $r")
        }
        assertTrue(shelf.items.size >= 15, "size ${shelf.items.size}")
        assertTrue(shelf.items.none { it.key == seed }, "seed excluded")
        assertTrue(shelf.items.any { it.source == CandidateSource.UPSTREAM_RADIO }, "upstream radio used")
        val seedGenre = world.trackGenre.getValue(seed)
        assertTrue(shelf.items.count { world.trackGenre[it.key] in setOf(seedGenre, (seedGenre + 1) % world.genres) } >= shelf.items.size * 0.8)
    }

    @Test
    fun moreLikeFallsBackToTheMostFinishedTrack() = runTest {
        val plain = history.map { it.copy(liked = false, replayed = false) }
        val engine = engine(events = plain)
        val shelf = engine.homeShelves().single { it.kind == ShelfKind.MORE_LIKE }
        val reason = shelf.reason as Reason.BecauseYouListened
        val cutoff = clock.now - 30 * DAY_MS
        val finishes30 = plain.filter { it.startedAtMs >= cutoff && it.isFinished }.groupingBy { it.trackKey }.eachCount()
        val top5 = finishes30.entries.sortedByDescending { it.value }.take(5).map { it.value }
        // A song found this week (its first play held a minute) comes before the most-finished ones.
        val stats = engine.profile().track(reason.track)!!
        val freshFind = (stats.foundMs ?: Long.MIN_VALUE) >= clock.now - 7 * DAY_MS && stats.plays <= 3
        assertTrue(freshFind || (finishes30[reason.track] ?: 0) >= top5.last(), "pick ${finishes30[reason.track]} vs top $top5")
        assertTrue(shelf.items.none { it.key == reason.track }, "seed excluded")
    }

    @Test
    fun weeklyDiscoveryWithoutVectorsIsNeverHeardFromUpstream() = runTest {
        val engine = engine()
        val profile = engine.profile()
        val weekly = engine.homeShelves().single { it.kind == ShelfKind.WEEKLY_DISCOVERY }
        assertEquals(Reason.NewForYou, weekly.reason)
        assertTrue(weekly.items.size in 5..25, "size ${weekly.items.size}")
        assertTrue(weekly.items.none { profile.hasHeard(it.key) }, "never-heard only")
        assertTrue(weekly.items.all { it.reason is Reason.UpstreamRadio })
        // Never-heard artists come first (no artist back to back, so a known one may sit between them).
        val newArtist = weekly.items.map { !profile.hasHeardArtist(it.track.artistKey) }
        assertTrue(newArtist.first(), "first is a new artist: $newArtist")
        assertTrue(newArtist.lastIndexOf(true) < 2 * newArtist.count { it }, "new artists lead: $newArtist")
        assertEquals(weekly.items.map { it.key }, engine.weeklyDiscovery().items.map { it.key })
    }

    @Test
    fun noHistoryMeansNoUpstreamCallsAndNoShelves() = runTest {
        val radio = FakeRadio(world)
        val engine = engine(events = emptyList(), upstream = radio)
        assertTrue(engine.homeShelves().isEmpty())
        assertTrue(engine.dailyMixes().isEmpty())
        assertTrue(engine.weeklyDiscovery().items.isEmpty())
        assertEquals(emptyList(), radio.calls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun upstreamCallsRunConcurrentlyAndFailuresAreTolerated() = runTest {
        val slow = FakeRadio(world, latencyMs = 1_000)
        val engine = engine(upstream = slow)
        engine.profile()
        val t0 = currentTime
        assertTrue(engine.homeShelves().isNotEmpty())
        assertEquals(1_000, currentTime - t0, "radios fetched in parallel")
        assertEquals(5, slow.calls.size)

        val broken = object : RecommendationSource {
            override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> = error("YouTube changed again")
        }
        val shelves = engine(upstream = broken).homeShelves()
        assertTrue(shelves.any { it.kind == ShelfKind.ON_REPEAT })
        assertTrue(shelves.none { it.kind == ShelfKind.WEEKLY_DISCOVERY }, "nothing to discover without radio")

        val hanging = FakeRadio(world, latencyMs = 60_000)
        val t1 = currentTime
        val timedOut = engine(upstream = hanging).homeShelves()
        assertTrue(currentTime - t1 <= 2_000, "timeout bounds the refresh")
        assertTrue(timedOut.any { it.kind == ShelfKind.ON_REPEAT })
    }

    @Test
    fun withVectorsHomeKeepsClusterMixesAndSkipsUpstream() = runTest {
        val radio = FakeRadio(world)
        val engine = engine(upstream = radio, store = world.store)
        val profile = engine.profile()
        val shelves = engine.homeShelves()
        val mixes = shelves.filter { it.kind == ShelfKind.DAILY_MIX }
        assertEquals(profile.clusters.size, mixes.size)
        assertTrue(mixes.all { (it.reason as Reason.DailyMix).seedArtist == null })
        assertTrue(shelves.single { it.kind == ShelfKind.WEEKLY_DISCOVERY }.items.none { it.source == CandidateSource.UPSTREAM_RADIO })
        assertTrue(ShelfKind.ON_REPEAT in shelves.map { it.kind })
        assertEquals(emptyList(), radio.calls, "vectors cover every shelf: no network")
    }

    @Test
    fun steeringATasteClusterReshapesTheDailyMixesOnTheirNextBuild() = runTest {
        val engine = engine(store = world.store)
        val profile = engine.profile()
        assertTrue(profile.clusters.size >= 2, "the fixture learns several clusters")
        val target = profile.clusters[1]
        suspend fun mixes() = engine.homeShelves().filter { it.kind == ShelfKind.DAILY_MIX }.map { (it.reason as Reason.DailyMix).topArtists }
        fun steered(steer: ClusterSteer) =
            profile.clusters.filter { engine.listenerControls.steerOf(it.centroid) == steer }.map { it.topArtists }
        assertTrue(target.topArtists in mixes())

        engine.steerCluster(target, ClusterSteer.LESS)
        engine.refreshShelves()
        val less = mixes()
        assertTrue(target.topArtists !in less, "Less of this drops its Daily Mix: $less")
        assertTrue(less.none { it in steered(ClusterSteer.LESS) })
        assertTrue(less.isNotEmpty(), "the other corners keep theirs")

        engine.steerCluster(target, ClusterSteer.MORE)
        engine.refreshShelves()
        val more = mixes()
        assertTrue(target.topArtists in more, "More of this brings it back")
        assertTrue(more.first() in steered(ClusterSteer.MORE), "and its mix comes first: $more")
        assertEquals(emptyList(), engine.listenerControls.mutedClusters, "More replaced Less")

        assertEquals(TasteConfig().coldStartPlays, engine.coldStartPlays)
    }

    @Test
    fun displayNamesComeFromTheProfileAndCatalog() = runTest {
        val engine = engine()
        val t = user.heavyRotation[0]
        assertEquals(t.title, engine.displayName(t.key))
        assertEquals(t.artists.first(), engine.displayName(t.artistKey))
        val unheard = world.tracks.first { it.artistKey !in user.favoriteArtists }
        assertEquals(unheard.title, engine.displayName(unheard.key))
        assertNull(engine.displayName(TrackKey("mbid:nope")))
    }

    @Test
    fun mixesStayForTheDayAndDiscoveryForTheWeek() = runTest {
        // Monday 10:00 UTC, so "tomorrow" is the same week.
        clock.now = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS
        val radio = FakeRadio(world)
        val engine = engine(upstream = radio)
        fun List<Shelf>.of(kind: ShelfKind) = filter { it.kind == kind }.map { s -> s.id to s.items.map { it.key } }

        val morning = engine.homeShelves()
        val callsAfterFirst = radio.calls.size
        assertTrue(morning.of(ShelfKind.DAILY_MIX).isNotEmpty())
        // An afternoon of listening, then Home refreshes again the same day.
        repeat(8) {
            engine.onPlayEvent(play(user.heavyRotation[it % user.heavyRotation.size], clock.now))
            clock.now += 200_000
        }
        val afternoon = engine.homeShelves()
        assertEquals(morning.of(ShelfKind.DAILY_MIX), afternoon.of(ShelfKind.DAILY_MIX))
        assertEquals(morning.of(ShelfKind.WEEKLY_DISCOVERY), afternoon.of(ShelfKind.WEEKLY_DISCOVERY))
        assertEquals(callsAfterFirst, radio.calls.size, "kept shelves need no upstream calls")

        // "Less like this" still takes effect on a kept mix.
        val unwanted = afternoon.first { it.kind == ShelfKind.DAILY_MIX }.items.first()
        engine.lessLikeThis(LessLikeThis.Track(unwanted.key, unwanted.track.artistKey))
        assertTrue(engine.homeShelves().filter { it.kind == ShelfKind.DAILY_MIX }.flatMap { it.items }.none { it.key == unwanted.key })

        // Tomorrow the mixes are rebuilt; the week's discovery stays.
        clock.now += DAY_MS
        engine.homeShelves()
        assertTrue(radio.calls.size > callsAfterFirst, "new day, new mixes")
        assertEquals(morning.of(ShelfKind.WEEKLY_DISCOVERY), engine.homeShelves().of(ShelfKind.WEEKLY_DISCOVERY))
    }

    private fun List<Shelf>.ofKind(kind: ShelfKind) = filter { it.kind == kind }

    @Test
    fun keptShelvesComeBackAfterARestartUntilTheirPeriodEnds() = runTest {
        clock.now = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS // Monday 10:00 UTC
        val before = engine(upstream = FakeRadio(world)).let { first ->
            first.homeShelves().also { assertTrue(it.ofKind(ShelfKind.DAILY_MIX).isNotEmpty() && it.ofKind(ShelfKind.WEEKLY_DISCOVERY).isNotEmpty()) } to first.exportState()
        }
        val radio = FakeRadio(world)
        val restarted = engine(upstream = radio)
        assertTrue(restarted.importState(before.second))
        assertEquals(before.first, restarted.keptShelves(), "shown before any build")
        assertEquals(before.first, restarted.homeShelves())
        assertEquals(0, radio.calls.size, "restored shelves need no upstream calls")
        assertEquals(
            before.first.flatMap { s -> s.items.map { it.surfaceDetail } },
            restarted.homeShelves().flatMap { s -> s.items.map { it.surfaceDetail } },
            "plays keep their attribution",
        )

        clock.now += DAY_MS // Tuesday, same week
        val tuesday = restarted.homeShelves()
        assertTrue(radio.calls.isNotEmpty(), "a new day rebuilds the mixes")
        assertEquals(before.first.ofKind(ShelfKind.WEEKLY_DISCOVERY), tuesday.ofKind(ShelfKind.WEEKLY_DISCOVERY), "the week's discovery stays")
    }

    @Test
    fun aRestoredShelfStillDropsWhatTheListenerRulesOutLater() = runTest {
        clock.now = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS
        val first = engine()
        val mixes = first.homeShelves().ofKind(ShelfKind.DAILY_MIX)
        first.lessLikeThis(mixes[1].lessLikeThis) // dismissed before the restart
        val restarted = engine()
        assertTrue(restarted.importState(first.exportState()))
        assertTrue(restarted.keptShelves().none { it.id == mixes[1].id }, "a dismissed shelf stays dismissed")

        val mix = restarted.keptShelves().first { it.id == mixes[0].id }
        val seed = (mix.reason as Reason.DailyMix).seedArtist!!
        val other = mix.items.first { it.track.artistKey != seed }
        restarted.updateControls { it.copy(mutedArtists = it.mutedArtists + other.track.artistKey) }
        assertTrue(restarted.keptShelves().flatMap { it.items }.none { it.track.artistKey == other.track.artistKey }, "mutes apply to restored shelves")
        restarted.updateControls { it.copy(mutedArtists = it.mutedArtists - other.track.artistKey) }
        assertTrue(restarted.keptShelves().first { it.id == mix.id }.items.any { it.key == other.key }, "unmuting brings it back")
    }

    @Test
    fun aBuildInThisRunWinsOverRestoredShelves() = runTest {
        clock.now = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS
        val t = world.tracks[0]
        val sentinel = Shelf(
            "daily_mix:artist:sentinel", ShelfKind.DAILY_MIX, Reason.DailyMix(0, listOf(t.artistKey), seedArtist = t.artistKey),
            listOf(QueueItem(t, CandidateSource.LIBRARY, Reason.OnRepeat, SlotKind.FAMILIAR, 1f)),
        )
        val saved = TasteState(kept = listOf(KeptShelves(ShelfCadence.DAILY, clock.now.floorDiv(DAY_MS), listOf(sentinel)))).encode()

        val fresh = engine()
        assertTrue(fresh.importState(saved))
        assertEquals(listOf(sentinel.id), fresh.keptShelves().ofKind(ShelfKind.DAILY_MIX).map { it.id })

        val built = engine()
        val ids = built.homeShelves().ofKind(ShelfKind.DAILY_MIX).map { it.id }
        assertTrue(built.importState(saved))
        assertEquals(ids, built.homeShelves().ofKind(ShelfKind.DAILY_MIX).map { it.id }, "rows never jump to restored shelves")
    }

    @Test
    fun aRestoredDayWithNothingInItIsRebuilt() = runTest {
        clock.now = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS
        val empty = Shelf("daily_mix:artist:x", ShelfKind.DAILY_MIX, Reason.DailyMix(0, listOf(ArtistKey("x")), seedArtist = ArtistKey("x")), emptyList())
        val saved = TasteState(kept = listOf(KeptShelves(ShelfCadence.DAILY, clock.now.floorDiv(DAY_MS), listOf(empty)))).encode()
        val radio = FakeRadio(world)
        val engine = engine(upstream = radio)
        assertTrue(engine.importState(saved))
        assertTrue(engine.homeShelves().ofKind(ShelfKind.DAILY_MIX).isNotEmpty())
        assertTrue(radio.calls.isNotEmpty(), "an empty restored day is built, not pinned empty")
    }

    // ---- Weekly Discovery remembers what it showed ------------------------------------------------

    /** The same few songs for every seed: a source that cannot fill a new shelf every week. */
    private class FixedRadio(private val pool: List<TrackMeta>) : RecommendationSource {
        override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> = pool.filter { it.key != seed.key }.take(limit)
    }

    private val monday = SyntheticWorld.T0 + 10 * 60 * MINUTE_MS // Monday 10:00 UTC

    private suspend fun TasteEngine.weeklyKeys(): List<TrackKey> =
        homeShelves().ofKind(ShelfKind.WEEKLY_DISCOVERY).flatMap { s -> s.items.map { it.key } }

    @Test
    fun nextWeeksDiscoveryLeavesOutLastWeeksUnplayedSongs() = runTest {
        clock.now = monday
        val engine = engine(upstream = FakeRadio(world))
        val week1 = engine.weeklyKeys()
        assertTrue(week1.isNotEmpty())
        assertEquals(0, engine.weeklyHeldBack(), "the first week holds nothing back")

        clock.now += 7 * DAY_MS // next Monday, nothing played
        val week2 = engine.weeklyKeys()
        assertTrue(week2.size >= TasteConfig().minFallbackShelfSize, "still a shelf: $week2")
        val repeats = week2.filter { it in week1 }
        val unshown = week2.filterNot { it in week1 }
        if (repeats.isNotEmpty()) {
            // Last week's songs only top up a shelf that would fall below the minimum, after every unshown song.
            assertEquals(TasteConfig().minFallbackShelfSize, week2.size, "repeats beyond a top-up: $week2")
            assertTrue(week2.indexOfFirst { it in week1 } >= unshown.size, "a repeat before an unshown song: $week2")
        }
        val leftOut = week1.count { it !in week2 }
        assertTrue(engine.weeklyHeldBack() > 0, "the page has a number to show")
        assertEquals(leftOut, engine.weeklyHeldBack())
    }

    @Test
    fun theWeeklyMemorySurvivesARestart() = runTest {
        clock.now = monday
        val first = engine(upstream = FakeRadio(world))
        first.weeklyKeys()
        val saved = first.exportState()

        clock.now += 7 * DAY_MS
        first.refresh() // the same profile a fresh start builds now
        val oneRun = first.weeklyKeys()
        val oneRunHeld = first.weeklyHeldBack()
        assertTrue(oneRunHeld > 0)

        val restarted = engine(upstream = FakeRadio(world))
        assertTrue(restarted.importState(saved))
        assertEquals(oneRun, restarted.weeklyKeys())
        assertEquals(oneRunHeld, restarted.weeklyHeldBack())
        // And the count survives the next restart too, with this week's shelf kept.
        val again = engine(upstream = FakeRadio(world))
        assertTrue(again.importState(restarted.exportState()))
        assertEquals(oneRunHeld, again.weeklyHeldBack())
        assertEquals(oneRun, again.keptShelves().ofKind(ShelfKind.WEEKLY_DISCOVERY).flatMap { s -> s.items.map { it.key } })
    }

    @Test
    fun heldSongsComeBackAfterThreeWeeksAndTopUpAShortShelf() = runTest {
        val pool = world.tracks.filter { t -> history.none { it.trackKey == t.key } }.distinctBy { it.artistKey }.take(8)
        val min = TasteConfig().minFallbackShelfSize

        clock.now = monday
        val engine = engine(upstream = FixedRadio(pool))
        val week1 = engine.weeklyKeys()
        assertEquals(pool.map { it.key }.toSet(), week1.toSet(), "the whole pool is new in week 1")

        // Week 2: everything was shown, so the shelf is only topped up to the minimum.
        clock.now += 7 * DAY_MS
        val week2 = engine.weeklyKeys()
        assertEquals(min, week2.size)
        assertEquals(week1.size - min, engine.weeklyHeldBack())

        // Week 3: the songs shown longest ago lead.
        clock.now += 7 * DAY_MS
        val week3 = engine.weeklyKeys()
        assertEquals(min, week3.size)
        val onlyWeek1 = week1.filterNot { it in week2 }.toSet()
        assertEquals(onlyWeek1, week3.take(onlyWeek1.size).toSet(), "oldest shown first: $week3")

        // A song shown only in week 1 is free again four weeks later: the whole pool comes back.
        val other = engine(upstream = FixedRadio(pool))
        clock.now = monday
        assertEquals(week1, other.weeklyKeys())
        clock.now = monday + 28 * DAY_MS
        assertEquals(week1.toSet(), other.weeklyKeys().toSet())
        assertEquals(0, other.weeklyHeldBack())
    }

    @Test
    fun likedSongsAloneGiveANewListenerAHome() = runTest {
        // A first launch: no plays here, but a YouTube Music library with liked songs in their genres.
        val liked = user.likedGenres.flatMap { world.tracksOfGenre(it) }.take(40)
        val engine = engine(events = emptyList())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.DAILY_MIX }, "cold without saved songs")

        engine.setSavedTracks(liked.mapIndexed { i, t -> SavedTrack(t, SavedKind.LIKED, clock.now - i * DAY_MS) })
        val shelves = engine.homeShelves()

        assertTrue(shelves.any { it.kind == ShelfKind.DAILY_MIX && it.items.isNotEmpty() }, "kinds: ${shelves.map { it.kind }}")
        val mixed = shelves.filter { it.kind == ShelfKind.DAILY_MIX }.flatMap { it.items }
        val inTaste = mixed.count { world.trackGenre.getValue(it.key) in user.likedGenres }
        assertTrue(inTaste >= mixed.size * 0.8, "in taste $inTaste/${mixed.size}")
        // Saved songs are not news: Weekly Discovery never offers them.
        val savedKeys = liked.map { it.key }.toSet()
        assertTrue(shelves.filter { it.kind == ShelfKind.WEEKLY_DISCOVERY }.flatMap { it.items }.none { it.key in savedKeys })
    }

    @Test
    fun aLikeNeverPlayedHereDoesNotSeedBecauseYouLiked() = runTest {
        // A first sign-in: the account's old likes all arrive dated today.
        val liked = user.likedGenres.flatMap { world.tracksOfGenre(it) }.take(40)
        val engine = engine(events = emptyList())
        engine.setSavedTracks(liked.map { SavedTrack(it, SavedKind.LIKED, clock.now) })
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.MORE_LIKE }, "an imported like is not a recent one")

        // Once one of them is played and liked here, it can seed the row.
        val played = liked.first()
        val play = history.first { it.isFinished }.copy(track = played, startedAtMs = clock.now - HOUR_MS, liked = true, replayed = false)
        val withPlay = engine(events = listOf(play))
        withPlay.setSavedTracks(liked.map { SavedTrack(it, SavedKind.LIKED, clock.now) })
        val row = withPlay.homeShelves().single { it.kind == ShelfKind.MORE_LIKE }
        assertEquals(played.key, (row.reason as? Reason.BecauseYouLiked)?.track ?: (row.reason as? Reason.BecauseYouListened)?.track)
    }

    @Test
    fun aLikeOnAPlayAndInTheLibraryCountsOnce() = runTest {
        val t = world.tracks[0]
        val played = TasteProfileBuilder().apply {
            add(play(t, clock.now, liked = true))
            addSaved(SavedTrack(t, SavedKind.LIKED, clock.now))
        }.snapshot(clock.now, null)
        val onlyPlayed = TasteProfileBuilder().apply { add(play(t, clock.now, liked = true)) }.snapshot(clock.now, null)
        assertEquals(onlyPlayed.track(t.key)!!.affinity, played.track(t.key)!!.affinity, 1e-9)

        val savedOnly = TasteProfileBuilder().apply { addSaved(SavedTrack(t, SavedKind.LIBRARY, clock.now - DAY_MS)) }.snapshot(clock.now, null)
        val stats = savedOnly.track(t.key)!!
        assertTrue(stats.affinity > 0 && stats.plays == 0 && stats.saved)
        assertTrue(savedOnly.hasHeard(t.key) && savedOnly.hasHeardArtist(t.artistKey))
        assertEquals(clock.now - DAY_MS, stats.lastPlayedMs)
        assertEquals(0, savedOnly.artist(t.artistKey)!!.plays)
    }

    @Test
    fun aSavedLikeThenALikedPlayCountsOnce() = runTest {
        // Liked while playing: the saved like reaches taste before the play closes.
        val t = world.tracks[0]
        val savedFirst = TasteProfileBuilder().apply {
            addSaved(SavedTrack(t, SavedKind.LIKED, clock.now))
            add(play(t, clock.now, liked = true))
        }.snapshot(clock.now, null)
        val playsFirst = TasteProfileBuilder().apply {
            add(play(t, clock.now, liked = true))
            addSaved(SavedTrack(t, SavedKind.LIKED, clock.now))
        }.snapshot(clock.now, null)
        assertEquals(playsFirst.track(t.key)!!.affinity, savedFirst.track(t.key)!!.affinity, 1e-9)
        assertEquals(playsFirst.artist(t.artistKey)!!.affinity, savedFirst.artist(t.artistKey)!!.affinity, 1e-9)
        assertEquals(1, savedFirst.track(t.key)!!.likes)
        assertEquals(1, playsFirst.track(t.key)!!.likes)
    }

    @Test
    fun anUnlikedSongLosesItsPlayLike() = runTest {
        val t = world.tracks[0]
        val unliked = TasteProfileBuilder(currentLikes = emptySet()).apply { add(play(t, clock.now, liked = true)) }.snapshot(clock.now, null)
        val neverLiked = TasteProfileBuilder().apply { add(play(t, clock.now)) }.snapshot(clock.now, null)
        assertEquals(0, unliked.track(t.key)!!.likes)
        assertEquals(neverLiked.track(t.key)!!.affinity, unliked.track(t.key)!!.affinity, 1e-9)
        assertEquals(neverLiked.artist(t.artistKey)!!.affinity, unliked.artist(t.artistKey)!!.affinity, 1e-9)

        val stillLiked = TasteProfileBuilder(currentLikes = setOf(t.key)).apply { add(play(t, clock.now, liked = true)) }.snapshot(clock.now, null)
        assertEquals(1, stillLiked.track(t.key)!!.likes)
        assertTrue(stillLiked.track(t.key)!!.affinity > neverLiked.track(t.key)!!.affinity)
    }

    @Test
    fun aLikeLiftsItsArtistInMadeForYou() = runTest {
        // Three artists played a few times, and artist X once.
        val (a, b, c) = world.artists.take(3)
        val x = world.artists[world.artistsPerGenre * 2]
        val hour = 60 * MINUTE_MS
        val events = buildList {
            world.tracksOf(a).take(3).forEachIndexed { i, t -> add(play(t, clock.now - (i + 1) * hour)) }
            world.tracksOf(b).take(3).forEachIndexed { i, t -> add(play(t, clock.now - (i + 4) * hour)) }
            world.tracksOf(c).take(2).forEachIndexed { i, t -> add(play(t, clock.now - (i + 7) * hour)) }
            add(play(world.tracksOf(x).first(), clock.now - 9 * hour))
        }
        val engine = engine(events = events)

        fun mixArtists(shelves: List<Shelf>) = shelves.ofKind(ShelfKind.DAILY_MIX).flatMap { (it.reason as Reason.DailyMix).topArtists }
        suspend fun rankOfX() = engine.profile().topArtists(10).map { it.artist }.indexOf(x)

        assertEquals(3, rankOfX(), "played once, X ranks last")
        assertFalse(x in mixArtists(engine.homeShelves()))

        // X's songs liked from search: never played, and the like says nothing on a play.
        engine.setSavedTracks(world.tracksOf(x).map { SavedTrack(it, SavedKind.LIKED, clock.now - MINUTE_MS) }, likesComplete = true)
        assertEquals(0, rankOfX(), "likes lift X to the top")
        assertTrue(engine.profile().track(world.tracksOf(x).last().key)!!.likes == 1)
        engine.refreshShelves()
        assertTrue(x in mixArtists(engine.homeShelves()), "X gets a Daily mix")

        // Unliked again: X falls back.
        engine.setSavedTracks(emptyList(), likesComplete = true)
        assertEquals(3, rankOfX())
        engine.refreshShelves()
        assertFalse(x in mixArtists(engine.homeShelves()))
    }
}
