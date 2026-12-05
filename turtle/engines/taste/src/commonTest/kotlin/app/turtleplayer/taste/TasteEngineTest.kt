package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.MINUTE_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.LensedPlayEventStore
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.PlayEventStore
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TasteEngineTest {
    private val world = SyntheticWorld()
    private val user = world.user(0)
    private val history = world.history(user)
    private val clock = MutableClock(history.last().startedAtMs + 30 * MINUTE_MS)
    private val representation = TrackRepresentation(world.store)

    /** A song [history] never played: a discovery-tagged play of it is new to the listener. */
    private val unheard = world.tracks.last { t -> history.none { it.trackKey == t.key } }

    private suspend fun engineWithHistory(
        controls: UserControls = UserControls(),
        fresh: FreshReleaseSource? = null,
        upstream: RecommendationSource? = null,
    ): TasteEngine {
        val store = InMemoryPlayEventStore()
        store.appendAll(history)
        return world.engine(store, clock, controls = controls, fresh = fresh, upstream = upstream)
    }

    private fun genreOf(t: TrackMeta) = world.trackGenre.getValue(t.key)

    private fun assertQueueRules(queue: List<QueueItem>, nowPlaying: TrackMeta? = null) {
        val artists = listOfNotNull(nowPlaying?.artistKey) + queue.map { it.track.artistKey }
        for (i in artists.indices) assertFalse(artists[i] in artists.subList(maxOf(0, i - 3), i), "spacing broken: $artists")
        assertEquals(queue.size, queue.map { it.key }.toSet().size, "duplicates in queue")
        // 18 tracks of 200 s span under an hour: no album more than twice in any such window.
        for (window in queue.windowed(18, partialWindows = true)) {
            val albums = window.mapNotNull { it.track.albumKey }.groupingBy { it }.eachCount()
            assertTrue(albums.values.all { it <= 2 }, "album cap broken: $albums")
        }
    }

    /** Plays [item] to its end (or skips it) at the current clock and advances the clock. */
    private suspend fun TasteEngine.playThrough(item: QueueItem, skip: Boolean): List<QueueItem> {
        nowPlaying(item.track)
        val ms = if (skip) 5_000L else 200_000L
        val event = play(item.track, clock.now, if (skip) EndReason.SKIPPED else EndReason.COMPLETED, msPlayed = ms, surfaceDetail = item.surfaceDetail)
        clock.now += ms
        return onPlayEvent(event)
    }

    @Test
    fun autoplayFollowsTasteAndObeysQueueRules() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val queue = engine.startAutoplay(seed)
        assertEquals(20, queue.size)
        assertQueueRules(queue, seed)
        val inTaste = queue.count { genreOf(it.track) in user.likedGenres }
        assertTrue(inTaste >= 18, "in-taste $inTaste/20")
        assertTrue(queue.any { it.slot == SlotKind.DISCOVERY } && queue.any { it.slot == SlotKind.FAMILIAR })
        // Tracks finished in the last 3 hours are not queued again.
        val lastDay = history.filter { it.startedAtMs > clock.now - 3 * 60 * MINUTE_MS }.map { it.trackKey }.toSet()
        assertTrue(queue.none { it.key in lastDay })
    }

    @Test
    fun nextTwoItemsStayFrozenWhenReRankingAfterEachEvent() = runTest {
        val engine = engineWithHistory()
        var queue = engine.startAutoplay(user.heavyRotation[0])
        repeat(6) { step ->
            val head = queue.first()
            val expectedFrozen = queue.subList(1, 3)
            queue = engine.playThrough(head, skip = step % 2 == 0)
            assertEquals(expectedFrozen.map { it.key }, queue.take(2).map { it.key }, "step $step")
            assertTrue(queue.size >= 18)
            assertQueueRules(queue)
        }
    }

    @Test
    fun threeQuickSkipsChangeTheVibeAndReRankTheTail() = runTest {
        val engine = engineWithHistory()
        // The listener likes two genres; this session leans hard into one of them.
        val (focus, other) = user.likedGenres.toList()
        val focusTracks = world.tracksOfGenre(focus)
        val baseline = engine.startAutoplay().drop(2).count { genreOf(it.track) == focus }
        for (i in 0 until 4) {
            val t = focusTracks[i * 6] // different artists
            engine.nowPlaying(t)
            engine.onPlayEvent(play(t, clock.now))
            clock.now += 200_000
        }
        val drifted = engine.upNext().drop(2).count { genreOf(it.track) == focus }
        assertTrue(drifted > baseline, "session follows finished tracks: $baseline -> $drifted")

        var queue = engine.upNext()
        repeat(3) { i ->
            val t = focusTracks[(4 + i) * 6 + 1]
            engine.nowPlaying(t)
            queue = engine.onPlayEvent(play(t, clock.now, EndReason.SKIPPED, msPlayed = 4_000))
            clock.now += 4_000
        }
        val after = queue.drop(2).count { genreOf(it.track) == focus }
        assertTrue(after < drifted, "focus genre in tail: $drifted before vibe change, $after after")
        assertTrue(queue.drop(2).any { genreOf(it.track) == other }, "back to long-term taste: both liked genres")
    }

    @Test
    fun lessLikeThisRemovesTrackAndPenalisesArtist() = runTest {
        val engine = engineWithHistory()
        val queue = engine.startAutoplay(user.heavyRotation[0])
        val target = queue[5]
        val after = engine.lessLikeThis(target.lessLikeThis)
        assertTrue(after.none { it.key == target.key })
        assertTrue(target.key in engine.controls.lessLikeThisTracks)
        assertEquals(1, engine.controls.lessLikeThisArtists[target.track.artistKey])
        val recs = engine.recommendations(300)
        assertTrue(recs.none { it.candidate.key == target.key })
        assertEquals(1f, recs.first { it.track.artistKey == target.track.artistKey }.features[Feature.LESS_LIKE_THIS_MARKS])
    }

    @Test
    fun aDismissedSongReasonLeavesTheDaysMixesAtOnce() = runTest {
        val engine = engineWithHistory()
        val mix = engine.homeShelves().first { it.kind == ShelfKind.DAILY_MIX }
        val reason = mix.items.first().reason
        engine.lessLikeThis(LessLikeThis.ForReason(reason))
        val after = engine.homeShelves().filter { it.kind == ShelfKind.DAILY_MIX }.flatMap { it.items }
        assertTrue(after.none { it.reason.key == reason.key }, "songs for ${reason.key} still on the day's mixes")
    }

    @Test
    fun mutedArtistsAndClustersDisappear() = runTest {
        val engine = engineWithHistory()
        val profile = engine.profile()
        val muted = profile.topArtists(1).single().artist
        engine.updateControls { it.copy(mutedArtists = setOf(muted)) }
        assertTrue(engine.startAutoplay().none { it.track.artistKey == muted })
        val cluster = profile.clusters.first()
        engine.muteCluster(cluster)
        assertTrue(engine.dailyMixes().none { (it.reason as Reason.DailyMix).topArtists == cluster.topArtists })
        assertTrue(engine.upNext().drop(2).none { engine.controls.isInMutedCluster(representation.vectorFor(it.track)) })
    }

    @Test
    fun freshForYouDropsReleasesWithoutAKnownDate() = runTest {
        val artistTracks = world.tracksOf(user.favoriteArtists.first())
        fun release(id: String, releasedAtMs: Long?) = artistTracks.first().copy(
            key = TrackKey("mbid:$id"), title = "Release $id", album = "Release $id", releasedAtMs = releasedAtMs,
        )
        val undated = release("undated", null)
        val old = release("old", clock.now - 400 * DAY_MS)
        val fresh = release("fresh", clock.now - 2 * DAY_MS)
        listOf(undated, old, fresh).forEach(world.catalog::put)
        // A source that leaves the window to the engine, as a year-only catalogue would.
        val source = object : FreshReleaseSource {
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int) = listOf(undated, old, fresh)
        }
        val shelf = engineWithHistory(fresh = source).freshForYou()
        assertEquals(listOf(fresh.key), shelf?.items?.map { it.key })

        val onlyUndated = object : FreshReleaseSource {
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int) = listOf(undated)
        }
        val engine = engineWithHistory(fresh = onlyUndated)
        assertTrue(engine.freshForYou()?.items.isNullOrEmpty())
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.FRESH_FOR_YOU })
    }

    @Test
    fun freshForYouCoversFollowedArtistsNeverPlayed() = runTest {
        fun release(artist: String) = world.tracks.first().copy(
            key = TrackKey("mbid:new-$artist"), title = "New single", artists = listOf(artist), album = "New single",
            releasedAtMs = clock.now - 2 * DAY_MS,
        )
        val followed = release("Followed only")
        val muted = release("Followed but muted")
        listOf(followed, muted).forEach(world.catalog::put)
        val source = object : FreshReleaseSource {
            override suspend fun followedArtists() = listOf(followed.artistKey, muted.artistKey)
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int) =
                listOf(followed, muted).filter { it.artistKey in artists }
        }
        val engine = engineWithHistory(controls = UserControls(mutedArtists = setOf(muted.artistKey)), fresh = source)
        assertEquals(listOf(followed.key), engine.freshForYou()?.items?.map { it.key })

        // Hundreds of synced follows do not crowd out the artists they play, for a source that only
        // gets to the first artists it is asked about.
        val top = engine.profile().topArtists(1).single().artist
        val favorite = world.tracksOf(top).first().copy(
            key = TrackKey("mbid:new-favorite"), title = "New single", album = "New single", releasedAtMs = clock.now - 2 * DAY_MS,
        )
        world.catalog.put(favorite)
        val busy = object : FreshReleaseSource {
            override suspend fun followedArtists() = (1..300).map { ArtistKey.of("Followed $it") }
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int) =
                listOf(favorite).filter { it.artistKey in artists.take(15) }
        }
        assertEquals(listOf(favorite.key), engineWithHistory(fresh = busy).freshForYou()?.items?.map { it.key })
    }

    @Test
    fun homeShelvesCarryTypedReasons() = runTest {
        val fresh = world.tracksOf(user.favoriteArtists.first()).first().copy(
            key = TrackKey("mbid:fresh-single"), title = "New single", album = "New single", releasedAtMs = clock.now - 3 * DAY_MS,
        )
        world.catalog.put(fresh)
        val source = object : FreshReleaseSource {
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int) =
                listOf(fresh).filter { it.artistKey in artists && it.releasedAtMs!! >= sinceMs }
        }
        val engine = engineWithHistory(fresh = source)
        val profile = engine.profile()
        val shelves = engine.homeShelves()
        val kinds = shelves.map { it.kind }

        val mixes = shelves.filter { it.kind == ShelfKind.DAILY_MIX }
        assertEquals(profile.clusters.size, mixes.size)
        for (mix in mixes) {
            assertTrue(mix.items.size >= 20, "mix size ${mix.items.size}")
            val familiar = mix.items.count { profile.hasHeard(it.key) }.toDouble() / mix.items.size
            assertTrue(familiar in 0.55..0.85, "daily mix familiar share $familiar")
            assertTrue(mix.reason is Reason.DailyMix)
        }

        val weekly = shelves.single { it.kind == ShelfKind.WEEKLY_DISCOVERY }
        assertEquals(Reason.NewForYou, weekly.reason)
        assertTrue(weekly.items.isNotEmpty() && weekly.items.none { profile.hasHeard(it.key) }, "weekly discovery must be never-heard only")
        assertTrue(weekly.items.count { genreOf(it.track) in user.likedGenres } >= weekly.items.size * 0.8)

        val freshShelf = shelves.single { it.kind == ShelfKind.FRESH_FOR_YOU }
        assertEquals(Reason.FreshFrom(fresh.artistKey), freshShelf.items.single().reason)

        assertTrue(ShelfKind.MORE_LIKE in kinds)
        val moreLike = shelves.single { it.kind == ShelfKind.MORE_LIKE }
        assertTrue(moreLike.reason is Reason.BecauseYouReplayed || moreLike.reason is Reason.BecauseYouLiked)
        // Ids are unique, every item carries a reason.
        assertEquals(shelves.size, shelves.map { it.id }.toSet().size)

        // "Less like this" on a shelf hides it.
        engine.lessLikeThis(weekly.lessLikeThis)
        assertTrue(engine.homeShelves().none { it.kind == ShelfKind.WEEKLY_DISCOVERY })
    }

    @Test
    fun rediscoverShelfHoldsLovedButLongUnheardTracks() = runTest {
        val store = InMemoryPlayEventStore()
        val old = world.artists.take(3).map { world.tracksOf(it)[0] }
        val recentT = world.tracksOf(world.artists[9]).take(3)
        for ((i, t) in old.withIndex()) repeat(4) { store.append(play(t, clock.now - (80 + i + it) * DAY_MS)) }
        for ((i, t) in recentT.withIndex()) repeat(4) { store.append(play(t, clock.now - (5 + i + it) * DAY_MS)) }
        val engine = world.engine(store, clock)
        val shelf = engine.rediscover()
        assertEquals(old.map { it.key }.toSet(), shelf.items.map { it.key }.toSet())
        assertTrue(shelf.items.all { it.reason is Reason.Rediscover })
    }

    @Test
    fun radioFromAnArtistStaysNearIt() = runTest {
        val engine = engineWithHistory()
        val outGenre = (0 until world.genres).first { it !in user.likedGenres }
        val seed = world.artists.first { world.artistGenre[it] == outGenre }
        val radio = engine.radio(RadioSeed.Artist(seed))
        assertEquals(ShelfKind.RADIO, radio.kind)
        assertEquals(Reason.RadioFrom(RadioSeed.Artist(seed)), radio.reason)
        assertTrue(radio.items.size >= 15)
        val near = radio.items.count { genreOf(it.track) == outGenre }
        assertTrue(near >= radio.items.size * 0.7, "radio in seed genre: $near/${radio.items.size}")
        assertQueueRules(radio.items)

        val started = engine.startRadio(RadioSeed.Track(world.tracksOf(seed)[0]))
        assertTrue(started.items.count { genreOf(it.track) == outGenre } >= started.items.size * 0.7)
    }

    @Test
    fun coldStartUsesOnboardingArtistsAndCoListening() = runTest {
        val picks = listOf(world.artists[3], world.artists[3 * world.artistsPerGenre + 2]) // genres 0 and 3
        val engine = world.engine(InMemoryPlayEventStore(), clock)
        engine.onboard(picks)
        val queue = engine.upNext()
        assertTrue(queue.size >= 15, "cold start queue ${queue.size}: $queue")
        val pickedGenres = picks.map { world.artistGenre.getValue(it) }.toSet()
        assertTrue(queue.count { genreOf(it.track) in pickedGenres } >= queue.size * 0.8, "picked genres: ${queue.map { genreOf(it.track) }}")
        assertTrue(queue.any { it.reason is Reason.BecauseYouPicked }, "reasons: ${queue.map { it.reason }}")
        assertTrue(queue.all { it.slot == SlotKind.DISCOVERY }, "nothing is familiar without history")
        assertEquals(2, engine.dailyMixes().size, "one pseudo-cluster per onboarding artist")
        assertTrue(engine.weeklyDiscovery().items.isNotEmpty(), "weekly discovery empty")
    }

    @Test
    fun discoveryOutcomesMoveTheExplorationPosterior() = runTest {
        val engine = engineWithHistory()
        val start = engine.explorationState
        val queue = engine.startAutoplay(user.heavyRotation[0])
        val discovery = queue.first { it.slot == SlotKind.DISCOVERY }
        engine.playThrough(discovery, skip = false)
        assertTrue(engine.explorationState.alpha > start.alpha)
        val next = engine.upNext().first { it.slot == SlotKind.DISCOVERY }
        engine.playThrough(next, skip = true)
        assertTrue(engine.explorationState.beta > start.beta)
        // Familiar plays do not move it.
        val before = engine.explorationState
        engine.playThrough(engine.upNext().first { it.slot == SlotKind.FAMILIAR }, skip = true)
        assertEquals(before, engine.explorationState)
    }

    @Test
    fun homeShelfTagsAttributeDiscoveryLikeEngineTags() = runTest {
        val track = unheard
        val viaEngine = engineWithHistory()
        val viaHome = engineWithHistory()
        viaEngine.onPlayEvent(play(track, clock.now, EndReason.SKIPPED, msPlayed = 3_000, surfaceDetail = "taste/cf/d"))
        viaHome.onPlayEvent(play(track, clock.now, EndReason.SKIPPED, msPlayed = 3_000, surfaceDetail = "home-turtle/cf/d/weekly_discovery:weekly"))
        assertTrue(viaHome.explorationState != ExplorationState())
        assertEquals(viaEngine.explorationState, viaHome.explorationState)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun generatorsRunConcurrentlyAndFailuresAreIsolated() = runTest {
        val slowFresh = object : FreshReleaseSource {
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int): List<TrackMeta> {
                delay(1_500)
                return emptyList()
            }
        }
        val slowUpstream = object : RecommendationSource {
            override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> {
                delay(1_500)
                return world.tracksOfGenre(user.likedGenres.first()).take(limit)
            }
        }
        val engine = engineWithHistory(fresh = slowFresh, upstream = slowUpstream)
        engine.profile() // load history outside the timed section
        val t0 = currentTime
        val queue = engine.startAutoplay(user.heavyRotation[0])
        assertEquals(1_500, currentTime - t0, "two 1.5 s seams ran in parallel")
        assertTrue(queue.size == 20)

        val broken = object : RecommendationSource {
            override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> = error("YouTube changed again")
        }
        val hanging = object : FreshReleaseSource {
            override suspend fun freshReleases(artists: List<ArtistKey>, sinceMs: Long, limit: Int): List<TrackMeta> {
                delay(60_000)
                return emptyList()
            }
        }
        val resilient = engineWithHistory(fresh = hanging, upstream = broken)
        assertEquals(20, resilient.startAutoplay(user.heavyRotation[0]).size)
    }

    @Test
    fun stateRoundTripsThroughPlainData() = runTest {
        val engine = engineWithHistory()
        engine.startAutoplay(user.heavyRotation[0])
        engine.setDiscoveryDial(DiscoveryDial.ADVENTUROUS)
        val restored = world.engine(
            InMemoryPlayEventStore().also { it.appendAll(history) }, clock,
            controls = engine.controls,
        )
        assertNotNull(restored.profile())
        assertEquals(DiscoveryDial.ADVENTUROUS, restored.controls.discoveryDial)
        assertTrue(engine.recentlyRecommended().size >= 20)
    }

    @Test
    fun theDialChangesRankingControlsWithoutRebuildingTheProfile() = runTest {
        val engine = engineWithHistory()
        val queue = engine.startAutoplay(user.heavyRotation[0])
        val before = engine.profile()
        engine.setDiscoveryDial(DiscoveryDial.ADVENTUROUS)
        // The same instance: the dial never touches the profile, so a tap costs no rebuild.
        assertSame(before, engine.profile())
        assertEquals(DiscoveryDial.ADVENTUROUS, engine.listenerControls.discoveryDial)
        assertEquals(queue.take(2).map { it.key }, engine.upNext().take(2).map { it.key }, "the frozen head stays")
    }

    @Test
    fun rankExternalOrdersOnlyTheGivenTracksByTaste() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val disliked = (0 until world.genres).first { it !in user.likedGenres }
        // Distinct artists, so the artist-spacing rule does not interleave them by necessity.
        val inTaste = user.likedGenres.flatMap { world.tracksOfGenre(it) }.filter { it.artistKey != seed.artistKey }.distinctBy { it.artistKey }.take(10)
        val outOfTaste = world.tracksOfGenre(disliked).distinctBy { it.artistKey }.take(8)
        // Upstream order deliberately puts the out-of-taste tracks first.
        val upstream = outOfTaste + inTaste

        val ranked = engine.rankExternal(seed, upstream)

        assertEquals(upstream.map { it.key }.toSet(), ranked.map { it.key }.toSet(), "nothing added or lost")
        val firstHalf = ranked.take(inTaste.size).count { genreOf(it.track) in user.likedGenres }
        assertTrue(firstHalf >= inTaste.size - 2, "in-taste tracks first: $firstHalf/${inTaste.size}")
        assertTrue(ranked.all { it.source == CandidateSource.UPSTREAM_RADIO })

        val muted = engineWithHistory(controls = UserControls(mutedArtists = setOf(inTaste[0].artistKey)))
        assertTrue(muted.rankExternal(seed, upstream).none { it.track.artistKey == inTaste[0].artistKey })
    }

    @Test
    fun rankExternalWithoutASeedKeepsTheFirstCandidateAndStillExcludes() = runTest {
        val first = user.heavyRotation[0]
        val rest = user.likedGenres.flatMap { world.tracksOfGenre(it) }.filter { it.artistKey != first.artistKey }.distinctBy { it.artistKey }.take(10)
        val candidates = listOf(first) + rest

        // Taking the first candidate as the seed drops it; without a seed every eligible candidate stays.
        assertTrue(engineWithHistory().rankExternal(first, candidates).none { it.key == first.key })
        val seedless = engineWithHistory().rankExternal(null, candidates)
        assertEquals(candidates.map { it.key }.toSet(), seedless.map { it.key }.toSet(), "nothing added or lost")

        val hidden = engineWithHistory(controls = UserControls(lessLikeThisTracks = setOf(first.key), mutedArtists = setOf(rest[0].artistKey)))
        val ranked = hidden.rankExternal(null, candidates)
        assertTrue(ranked.none { it.key == first.key || it.track.artistKey == rest[0].artistKey }, "hidden track and muted artist stay out")
        assertEquals(candidates.size - 2, ranked.size)
    }

    @Test
    fun rankExternalLeavesOutOtherUploadsOfAHiddenRecording() = runTest {
        val first = user.heavyRotation[0]
        val rest = user.likedGenres.flatMap { world.tracksOfGenre(it) }.filter { it.artistKey != first.artistKey }.distinctBy { it.artistKey }.take(10)
        val hidden = rest[2]
        // The same recording under another id (a video next to the audio upload): only its identity is hidden.
        val twin = hidden.copy(key = TrackKey.youtube("twin"), youtubeId = "twin")
        val candidates = listOf(first) + rest + twin

        val ranked = engineWithHistory().rankExternal(null, candidates, hiddenRecordings = setOf(SongKeys().of(hidden)))
        assertTrue(ranked.none { it.key == hidden.key || it.key == twin.key }, "no upload of the hidden recording")
        assertEquals(candidates.size - 2, ranked.size)
        // Without the hidden recordings, one upload of it stays (duplicates still collapse to the first).
        assertEquals(candidates.size - 1, engineWithHistory().rankExternal(null, candidates).size)
    }

    @Test
    fun lessLikeThisSurvivesARestartAndKeepsTheTrackOutOfRadio() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = user.likedGenres.flatMap { world.tracksOfGenre(it) }.filter { it.artistKey != seed.artistKey }.distinctBy { it.artistKey }.take(10)
        val unwanted = candidates[3]
        engine.lessLikeThis(LessLikeThis.Track(unwanted.key, unwanted.artistKey))
        engine.startAutoplay(seed)
        val saved = engine.exportState()

        val restarted = engineWithHistory()
        assertTrue(restarted.importState(saved))
        assertTrue(unwanted.key in restarted.controls.lessLikeThisTracks)
        assertEquals(engine.recentlyRecommended(), restarted.recentlyRecommended())
        assertTrue(restarted.rankExternal(seed, candidates).none { it.key == unwanted.key })
        assertFalse(restarted.importState("not a saved state"))
    }

    @Test
    fun tasteStateRoundTripsEveryControl() {
        val state = TasteState(
            UserControls(
                mutedArtists = setOf(ArtistKey("a")),
                boostedArtists = setOf(ArtistKey("b")),
                mutedClusters = listOf(ClusterAnchor(listOf(0.6f, 0.8f))),
                lessLikeThisTracks = setOf(TrackKey("yt:x")),
                lessLikeThisArtists = mapOf(ArtistKey("c") to 3),
                lessLikeThisTrackArtists = mapOf(TrackKey("yt:x") to ArtistKey("c")),
                suppressedReasons = setOf("weekly"),
                onboardingArtists = listOf(ArtistKey("d"), ArtistKey("e")),
            ),
            ExplorationState(3.5, 7.25),
            listOf(TrackKey("yt:1"), TrackKey("yt:2")),
            weeklyShown = WeeklyShown(mapOf(TrackKey("meta:a|song one") to 20_390L, TrackKey("meta:b|song two|live") to 20_397L), 20_397L, 4),
        )
        assertEquals(state, TasteState.decode(state.encode()))
        assertEquals(TasteState(), TasteState.decode(TasteState().encode()))
    }

    @Test
    fun aDamagedWeeklyMemoryEntryCostsOnlyThatEntry() {
        val good = TrackKey("meta:a|song one")
        val text = TasteState(
            UserControls(mutedArtists = setOf(ArtistKey("a"))),
            weeklyShown = WeeklyShown(mapOf(good to 20_390L, TrackKey("meta:b|two") to 20_391L, TrackKey("meta:c|three") to 20_392L), 20_397L, 2),
        ).encode()
        val damaged = text
            .replace("meta:b|two\u001d20391", "meta:b|two-no-separator") // no separator
            .replace("meta:c|three\u001d20392", "nocolon\u001d20392") // a key without its scheme
        assertTrue(damaged != text)
        val decoded = assertNotNull(TasteState.decode(damaged))
        assertEquals(mapOf(good to 20_390L), decoded.weeklyShown.shown)
        assertEquals(2, decoded.weeklyShown.heldBackIn(20_397L))
        assertEquals(setOf(ArtistKey("a")), decoded.controls.mutedArtists)

        val badPeriod = text.replace("meta:a|song one\u001d20390", "meta:a|song one\u001dmonday")
        assertEquals(setOf(TrackKey("meta:b|two"), TrackKey("meta:c|three")), TasteState.decode(badPeriod)!!.weeklyShown.shown.keys)
    }

    @Test
    fun weeklyMemoryHoldsThreeWeeksKeepsFourAndCaps() {
        val week = 20_397L // a Monday's local day
        val a = TrackKey("meta:a|a")
        val b = TrackKey("meta:b|b")
        val memory = WeeklyShown().record(week - 21, listOf(a), heldBack = 0).record(week - 7, listOf(b), heldBack = 1)
        assertEquals(mapOf(a to week - 21, b to week - 7), memory.heldIn(week, 3))
        assertFalse(b in memory.heldIn(week - 7, 3), "a week never holds its own picks")
        assertEquals(mapOf(b to week - 7), memory.heldIn(week + 7, 3), "after three weeks a song comes back")
        assertEquals(1, memory.heldBackIn(week - 7))
        assertEquals(0, memory.heldBackIn(week))
        // Recording a later week forgets entries older than four weeks.
        assertEquals(setOf(b), memory.record(week + 14, emptyList(), heldBack = 0).shown.keys)
        // Past the cap the oldest weeks go first.
        val capped = WeeklyShown().record(week - 7, listOf(a, b), 0).record(week, listOf(TrackKey("meta:c|c")), 0, cap = 2)
        assertEquals(setOf(TrackKey("meta:c|c"), a), capped.shown.keys)
        // Merging keeps each song's later week and the newer held-back count.
        val merged = WeeklyShown(mapOf(a to week - 7), week - 7, 3).merge(WeeklyShown(mapOf(a to week, b to week - 14), week, 5))
        assertEquals(mapOf(a to week, b to week - 14), merged.shown)
        assertEquals(5, merged.heldBackIn(week))
    }

    @Test
    fun oneDamagedFieldCostsOnlyThatFieldAndNotEveryControl() {
        val state = TasteState(
            UserControls(
                mutedArtists = setOf(ArtistKey("a")),
                mutedClusters = listOf(ClusterAnchor(listOf(0.6f, 0.8f))),
                lessLikeThisArtists = mapOf(ArtistKey("c") to 3),
                suppressedReasons = setOf("weekly"),
            ),
            ExplorationState(3.5, 7.25),
            listOf(TrackKey("yt:1")),
        )
        val text = state.encode()

        // A damaged value used to throw out of the whole decode, so every mute, every "less like this"
        // and the exploration posterior went at once — and the next play wrote the empty state back,
        // making one bad character permanent. Each field is read on its own now.
        val badFloat = text.replace("0.6,0.8", "0.6,not-a-float")
        val afterBadFloat = assertNotNull(TasteState.decode(badFloat), "a bad cluster float discarded the whole state")
        assertEquals(setOf(ArtistKey("a")), afterBadFloat.controls.mutedArtists)
        assertEquals(mapOf(ArtistKey("c") to 3), afterBadFloat.controls.lessLikeThisArtists)
        assertEquals(ExplorationState(3.5, 7.25), afterBadFloat.exploration)
        assertTrue(afterBadFloat.controls.mutedClusters.isEmpty(), "the damaged cluster survived")

        val badPair = text.replace("c\u001d3", "c-with-no-separator")
        val afterBadPair = assertNotNull(TasteState.decode(badPair), "a missing pair separator discarded the whole state")
        assertEquals(setOf(ArtistKey("a")), afterBadPair.controls.mutedArtists)
        assertEquals(setOf("weekly"), afterBadPair.controls.suppressedReasons)
        assertTrue(afterBadPair.controls.lessLikeThisArtists.isEmpty(), "the damaged pair survived")

        val badExploration = text.replace("3.5", "three-point-five")
        val afterBadExploration = assertNotNull(TasteState.decode(badExploration), "a bad posterior discarded the whole state")
        assertEquals(setOf(ArtistKey("a")), afterBadExploration.controls.mutedArtists)
        assertEquals(ExplorationState(), afterBadExploration.exploration)
    }

    @Test
    fun undoRestoresWhatWasRuledOut() {
        val a = ArtistKey("a")
        val t = TrackKey.youtube("t")
        val m = ArtistKey("m")
        val c = UserControls().apply(LessLikeThis.Track(t, a)).apply(LessLikeThis.Track(t, a))
            .copy(mutedArtists = setOf(m), suppressedReasons = setOf("mix:x"))
        // Marking the same track twice counts once.
        assertEquals(mapOf(a to 1), c.lessLikeThisArtists)
        assertEquals(listOf(Hidden.Track(t, null), Hidden.Artist(m), Hidden.Shelf("mix:x")), c.hidden())
        val u = c.undo(Hidden.Track(t, a)).undo(Hidden.Artist(m)).undo(Hidden.Shelf("mix:x"))
        assertEquals(UserControls(), u)
        // The mark count never goes below zero.
        assertEquals(emptyMap(), c.undo(Hidden.Track(t, a)).undo(Hidden.Track(t, a)).undo(Hidden.Track(t, a)).lessLikeThisArtists)
        // A track marked again after an undo counts again; different tracks by one artist add up.
        assertEquals(mapOf(a to 1), UserControls().apply(LessLikeThis.Track(t, a)).undo(Hidden.Track(t, a)).apply(LessLikeThis.Track(t, a)).lessLikeThisArtists)
        val t2 = TrackKey.youtube("t2")
        assertEquals(mapOf(a to 2), UserControls().apply(LessLikeThis.Track(t, a)).apply(LessLikeThis.Track(t2, a)).lessLikeThisArtists)
        // A repeated undo (a double tap on Show again) does not take the mark the other track added.
        val both = UserControls().apply(LessLikeThis.Track(t, a)).apply(LessLikeThis.Track(t2, a))
        assertEquals(mapOf(a to 1), both.undo(Hidden.Track(t, a)).undo(Hidden.Track(t, a)).lessLikeThisArtists)
    }

    @Test
    fun savedDoubledArtistMarksAreCappedAtTheArtistsMarkedTracks() = runTest {
        val heard = history.last().track
        val a = heard.artistKey
        val unknown = TrackKey.youtube("never-heard-here")
        fun saved(tracks: Set<TrackKey>, marks: Int) =
            TasteState(UserControls(lessLikeThisTracks = tracks, lessLikeThisArtists = mapOf(a to marks))).encode()

        // Older builds saved two marks for one tap on the playing song; Show again then left one behind.
        val coldStart = engineWithHistory()
        assertTrue(coldStart.importState(saved(setOf(heard.key), 2)))
        coldStart.profile()
        assertEquals(1, coldStart.controls.lessLikeThisArtists[a])
        clock.now += MINUTE_MS
        coldStart.onFeedback(TrackFeedback(track = heard, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = clock.now))
        assertNull(coldStart.controls.lessLikeThisArtists[a], "a stale mark kept the artist out of Smart Shuffle and mixes")

        // A mark left with no marked track goes, whether the state comes before or after the first load.
        val loaded = engineWithHistory().also { it.profile() }
        assertTrue(loaded.importState(saved(emptySet(), 1)))
        assertNull(loaded.controls.lessLikeThisArtists[a])
        val notYetLoaded = engineWithHistory()
        assertTrue(notYetLoaded.importState(saved(emptySet(), 1)))
        notYetLoaded.profile()
        assertNull(notYetLoaded.controls.lessLikeThisArtists[a])

        // A marked track nothing knows may be the artist's: its mark stays.
        val kept = engineWithHistory().also { it.profile() }
        assertTrue(kept.importState(saved(setOf(unknown), 1)))
        assertEquals(1, kept.controls.lessLikeThisArtists[a])
    }

    @Test
    fun aMarkedTrackTheProfileDoesNotKnowIsLookedUpBeforeItKeepsAStaleMark() = runTest {
        val heard = history.last().track
        val a = heard.artistKey
        // Marked while history was paused, or its plays removed since: the catalog still knows it.
        val other = world.tracks.first { t -> t.artistKey != a && history.none { it.trackKey == t.key } }
        fun saved(tracks: Set<TrackKey>, marks: Map<ArtistKey, Int>, artists: Map<TrackKey, ArtistKey> = emptyMap()) =
            TasteState(UserControls(lessLikeThisTracks = tracks, lessLikeThisArtists = marks, lessLikeThisTrackArtists = artists)).encode()

        val engine = engineWithHistory()
        assertTrue(engine.importState(saved(setOf(heard.key, other.key), mapOf(a to 2))))
        engine.profile()
        assertEquals(1, engine.controls.lessLikeThisArtists[a], "a track by another artist kept the doubled mark")
        clock.now += MINUTE_MS
        engine.onFeedback(TrackFeedback(track = heard, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = clock.now))
        assertNull(engine.controls.lessLikeThisArtists[a], "Show again left the artist marked")

        // Known only from a play older than the profile's window.
        val old = TrackMeta(TrackKey.youtube("old-only"), "Old", listOf("Old Band"))
        val store = InMemoryPlayEventStore().also {
            it.appendAll(listOf(play(old, clock.now - 800 * DAY_MS)) + history)
        }
        val fromPlays = world.engine(store, clock)
        assertTrue(fromPlays.importState(saved(setOf(heard.key, old.key), mapOf(a to 2))))
        fromPlays.profile()
        assertEquals(1, fromPlays.controls.lessLikeThisArtists[a])

        // Known only from the artist saved with its mark.
        val unknown = TrackKey.youtube("never-heard-here")
        val stored = engineWithHistory()
        assertTrue(stored.importState(saved(setOf(heard.key, unknown), mapOf(a to 2), mapOf(unknown to ArtistKey("b")))))
        stored.profile()
        assertEquals(1, stored.controls.lessLikeThisArtists[a])

        // One unknown track is one artist's at most: it cannot keep two artists' extra marks.
        val c = ArtistKey("c")
        val oneUnknown = engineWithHistory()
        assertTrue(oneUnknown.importState(saved(setOf(heard.key, unknown), mapOf(a to 2, c to 2))))
        oneUnknown.profile()
        assertEquals(mapOf(a to 1), oneUnknown.controls.lessLikeThisArtists)
    }

    @Test
    fun undoTakesTheMarkFromTheArtistItWentTo() {
        val a = ArtistKey("a")
        val t = TrackKey.youtube("t")
        val marked = UserControls().apply(LessLikeThis.Track(t, a))
        assertEquals(mapOf(t to a), marked.lessLikeThisTrackArtists)
        // Show again may name the song's artist differently from the mark.
        assertEquals(UserControls(), marked.undo(Hidden.Track(t, ArtistKey("a - topic"))))
        assertEquals(UserControls(), marked.undo(Hidden.Track(t, null)))
    }

    @Test
    fun aMarkedPlayThatClosesAfterItsUndoDoesNotMarkTheSongAgain() = runTest {
        val engine = engineWithHistory()
        val target = engine.startAutoplay(user.heavyRotation[0])[2].track
        val startedAt = clock.now
        engine.nowPlaying(target)
        engine.lessLikeThis(LessLikeThis.Track(target.key, target.artistKey))
        clock.now += MINUTE_MS
        // Undo while the song still plays (nothing to skip to), or before its marked play reaches the engine.
        engine.onFeedback(TrackFeedback(track = target, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = clock.now))
        engine.onPlayEvent(play(target, startedAt, lessLikeThis = true))
        assertFalse(target.key in engine.controls.lessLikeThisTracks, "the undone mark came back")
        assertNull(engine.controls.lessLikeThisArtists[target.artistKey])

        // A later play marked again is a new mark.
        clock.now += 5 * MINUTE_MS
        engine.onPlayEvent(play(target, clock.now, EndReason.SKIPPED, msPlayed = 4_000, lessLikeThis = true))
        assertTrue(target.key in engine.controls.lessLikeThisTracks)
        assertEquals(1, engine.controls.lessLikeThisArtists[target.artistKey])
    }

    @Test
    fun lessLikeThisOnThePlayingSongMarksTheArtistOnceAndUndoClearsIt() = runTest {
        val engine = engineWithHistory()
        val target = engine.startAutoplay(user.heavyRotation[0])[2].track
        engine.nowPlaying(target)
        engine.lessLikeThis(LessLikeThis.Track(target.key, target.artistKey))
        assertEquals(1, engine.controls.lessLikeThisArtists[target.artistKey])
        // The Shell skips the song, and the tracker closes its play marked lessLikeThis.
        engine.onPlayEvent(play(target, clock.now, EndReason.SKIPPED, msPlayed = 4_000, lessLikeThis = true))
        assertEquals(1, engine.controls.lessLikeThisArtists[target.artistKey])
        assertTrue(target.key in engine.controls.lessLikeThisTracks)
        clock.now += MINUTE_MS
        engine.onFeedback(TrackFeedback(track = target, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = clock.now))
        assertNull(engine.controls.lessLikeThisArtists[target.artistKey])
        assertFalse(target.key in engine.controls.lessLikeThisTracks)
    }

    @Test
    fun notInterestedFeedbackRulesOutAndUndoBringsBack() = runTest {
        val engine = engineWithHistory()
        val target = engine.startAutoplay(user.heavyRotation[0])[2].track
        engine.onFeedback(TrackFeedback(track = target, kind = TrackFeedbackKind.NOT_INTERESTED, atMs = clock.now))
        assertTrue(target.key in engine.controls.lessLikeThisTracks)
        assertTrue(engine.upNext().none { it.key == target.key })
        assertTrue(engine.profile().track(target.key)!!.lessLikeThis)
        clock.now += MINUTE_MS
        engine.onFeedback(TrackFeedback(track = target, kind = TrackFeedbackKind.UNDO_NOT_INTERESTED, atMs = clock.now))
        assertFalse(target.key in engine.controls.lessLikeThisTracks)
        assertFalse(engine.profile().track(target.key)!!.lessLikeThis)
    }

    @Test
    fun forYouLeavesTheLiveSessionAlone() = runTest {
        val engine = engineWithHistory()
        val upNext = engine.startAutoplay(user.heavyRotation[0])
        val recent = engine.recentlyRecommended()
        val picks = engine.forYou(12)
        assertEquals(12, picks.size)
        assertQueueRules(picks)
        assertEquals(upNext, engine.upNext())
        assertEquals(recent, engine.recentlyRecommended())
    }

    @Test
    fun appBlocksApplyLiveAndAreNeverSaved() = runTest {
        var blocked = BlockedSet.NONE
        val store = InMemoryPlayEventStore().also { it.appendAll(history) }
        val engine = world.engine(store, clock, blocks = ExternalBlocks { blocked })
        val seed = user.heavyRotation[0]
        val tracks = engine.startAutoplay(seed).map { it.track }
        val artist = tracks.first().artistKey
        val song = tracks.last { it.artistKey != artist }
        blocked = BlockedSet(tracks = setOf(song.key), artists = setOf(artist))
        val ranked = engine.rankExternal(seed, tracks)
        assertTrue(ranked.none { it.track.artistKey == artist || it.key == song.key })
        assertTrue(artist in engine.controls.mutedArtists)
        assertFalse(artist in engine.listenerControls.mutedArtists)
        val saved = TasteState.decode(engine.exportState())!!
        assertFalse(artist in saved.controls.mutedArtists || song.key in saved.controls.lessLikeThisTracks)
        blocked = BlockedSet.NONE // unblocked upstream
        val again = engine.rankExternal(seed, tracks)
        assertTrue(again.any { it.track.artistKey == artist } && again.any { it.key == song.key })
    }

    @Test
    fun storedFeedbackShapesTheProfileAfterARestartAndCountsOnce() = runTest {
        val store = InMemoryPlayEventStore().also { it.appendAll(history) }
        val fresh = world.tracks.first { t -> history.none { it.trackKey == t.key } }
        val w = AffinityWeights()
        store.appendFeedback(TrackFeedback(track = fresh, kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = clock.now - DAY_MS))
        assertEquals(w.addedToPlaylist * w.decay(DAY_MS), world.engine(store, clock).profile().track(fresh.key)!!.affinity, 1e-9)
        // The app stores an add, then hands it to an engine that has not loaded yet: it must count once, not twice.
        val live = TrackFeedback(track = fresh, kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = clock.now)
        store.appendFeedback(live)
        val engine = world.engine(store, clock)
        engine.onFeedback(live)
        assertEquals(w.addedToPlaylist * (w.decay(DAY_MS) + 1.0), engine.profile().track(fresh.key)!!.affinity, 1e-9)
    }

    @Test
    fun aStoredSaveIsMeasurementOnlyAndLeavesTheProfileAlone() = runTest {
        val store = InMemoryPlayEventStore().also { it.appendAll(history) }
        val fresh = world.tracks.first { t -> history.none { it.trackKey == t.key } }
        store.appendFeedback(TrackFeedback(track = fresh, kind = TrackFeedbackKind.SAVED, atMs = clock.now - DAY_MS, detail = TrackFeedback.SAVED_LIKED))
        assertNull(world.engine(store, clock).profile().track(fresh.key), "a save does not make an unheard song known")
    }

    @Test
    fun aLiveSaveChangesNeitherRecommendationsNorUpNext() = runTest {
        val engine = engineWithHistory()
        val queue = engine.startAutoplay(user.heavyRotation[0])
        val before = engine.recommendations(20).map { it.candidate.key }
        val profile = engine.profile()
        val target = queue.last().track
        engine.onFeedback(TrackFeedback(track = target, kind = TrackFeedbackKind.SAVED, atMs = clock.now, detail = TrackFeedback.SAVED_LIBRARY))
        assertEquals(before, engine.recommendations(20).map { it.candidate.key })
        assertEquals(profile.track(target.key)?.affinity, engine.profile().track(target.key)?.affinity)
        assertEquals(queue.map { it.key }, engine.upNext().map { it.key }, "no rerank")
    }

    @Test
    fun aRebuildBetweenStoringAndHandingInFeedbackCountsItOnce() = runTest {
        val store = InMemoryPlayEventStore().also { it.appendAll(history) }
        val fresh = world.tracks.first { t -> history.none { it.trackKey == t.key } }
        val engine = world.engine(store, clock)
        engine.profile()
        val add = TrackFeedback(track = fresh, kind = TrackFeedbackKind.ADDED_TO_PLAYLIST, atMs = clock.now)
        val stored = add.copy(id = store.appendFeedback(add))
        engine.refresh() // e.g. the library sync or a co-listening rebuild, before the app hands the add in
        engine.onFeedback(stored)
        assertEquals(AffinityWeights().addedToPlaylist, engine.profile().track(fresh.key)!!.affinity, 1e-9)
    }

    private val fullTrack = TrackMeta(
        TrackKey("yt:a1"), "Song", listOf("Artist A", "Guest"), album = "LP", durationMs = 201_000,
        releasedAtMs = 1_700_000_000_000, youtubeId = "a1", isrc = "USX1", explicit = true, popularity = 0.25f,
    )
    private val bareTrack = TrackMeta(TrackKey("meta:artist b|song,live"), "Bare", listOf("Artist B"), album = "")
    private fun item(t: TrackMeta, reason: Reason = Reason.SimilarTo(ArtistKey("a"))) =
        QueueItem(t, CandidateSource.SESSION, reason, SlotKind.FAMILIAR, 1f)

    @Test
    fun tasteStateRoundTripsKeptShelves() {
        val items = listOf(
            QueueItem(fullTrack, CandidateSource.UPSTREAM_RADIO, Reason.UpstreamRadio(TrackKey("yt:seed")), SlotKind.DISCOVERY, 0.8125f),
            QueueItem(bareTrack, CandidateSource.LIBRARY, Reason.Rediscover(TrackKey("yt:r"), 1_600_000_000_000), SlotKind.FAMILIAR, -1.5f),
        )
        val mix = Shelf("daily_mix:artist:artist a", ShelfKind.DAILY_MIX, Reason.DailyMix(0, listOf(ArtistKey("artist a")), seedArtist = ArtistKey("artist a")), items)
        val weekly = Shelf("weekly_discovery:weekly", ShelfKind.WEEKLY_DISCOVERY, Reason.NewForYou, items.reversed())
        val state = TasteState(
            UserControls(mutedArtists = setOf(ArtistKey("m"))),
            kept = listOf(KeptShelves(ShelfCadence.DAILY, 20_000, listOf(mix)), KeptShelves(ShelfCadence.WEEKLY, 19_997, listOf(weekly))),
        )
        assertEquals(state, TasteState.decode(state.encode()))
        assertTrue(state.encode().startsWith("turtle-taste-state 1\n"), "header unchanged, so older builds still read it")
    }

    @Test
    fun everyHomeReasonKeepsItsKeyAcrossARoundTrip() {
        val a = ArtistKey("a")
        val b = ArtistKey("b")
        val t = TrackKey("yt:t")
        val reasons = listOf(
            Reason.BecauseYouListened(t), Reason.BecauseYouReplayed(t), Reason.BecauseYouLiked(t), Reason.SimilarTo(a),
            Reason.ListenersAlsoPlay(a), Reason.FromYourTaste(2, listOf(a, b)), Reason.FreshFrom(a), Reason.Rediscover(t, 42),
            Reason.UpstreamRadio(t), Reason.BecauseYouPicked(a), Reason.DailyMix(1, listOf(a, b)), Reason.DailyMix(0, listOf(a), seedArtist = a),
            Reason.OnRepeat, Reason.NewForYou, Reason.FreshForYou, Reason.RediscoverShelf,
        )
        for (r in reasons) {
            val shelf = Shelf("s", ShelfKind.MORE_LIKE, r, listOf(item(fullTrack, r)))
            val decoded = TasteState.decode(TasteState(kept = listOf(KeptShelves(ShelfCadence.DAILY_MORE_LIKE, 1, listOf(shelf)))).encode())!!
            val back = decoded.kept.single().shelves.single()
            assertEquals(r, back.reason)
            assertEquals(r.key, back.reason.key, "suppressedReasons match by key")
            assertEquals(r, back.items.single().reason)
        }
    }

    @Test
    fun versionOneStateWithoutShelvesStillLoads() {
        val v1 = "turtle-taste-state 1\nmuted\tartist x\nboosted\t\nlessTracks\tyt:gone\nlessArtists\tartist y\u001d2\n" +
            "suppressed\tmix:artist z\nonboarding\t\nmutedClusters\t\nboostedClusters\t\nexploration\t2.0\u001f3.0\nrecent\tyt:1\u001fyt:2"
        val expected = TasteState(
            UserControls(
                mutedArtists = setOf(ArtistKey("artist x")), lessLikeThisTracks = setOf(TrackKey("yt:gone")),
                lessLikeThisArtists = mapOf(ArtistKey("artist y") to 2), suppressedReasons = setOf("mix:artist z"),
            ),
            ExplorationState(2.0, 3.0),
            listOf(TrackKey("yt:1"), TrackKey("yt:2")),
        )
        assertEquals(expected, TasteState.decode(v1))
        assertNull(TasteState.decode(v1.replace("turtle-taste-state 1", "turtle-taste-state 9")))
    }

    @Test
    fun unsafeTextOrAnUnreadableItemCostsOnlyThatItem() {
        val good1 = item(TrackMeta(TrackKey("yt:g1"), "Fine", listOf("A")))
        val good2 = item(bareTrack) // '|' and ',' in a meta key, and an empty (not null) album
        val bad = listOf(
            item(TrackMeta(TrackKey("yt:b1"), "Tab\there", listOf("A"))),
            item(TrackMeta(TrackKey("yt:b2"), "Fine", listOf("A\u001eB"))),
            item(TrackMeta(TrackKey("yt:b3"), "Fine", listOf("A"), album = "\u001c")),
            item(TrackMeta(TrackKey("yt:b4"), "Fine", listOf("A")), Reason.RadioFrom(RadioSeed.Artist(ArtistKey("a")))),
            item(TrackMeta(TrackKey("yt:b5"), "Fine", listOf("A")), Reason.UpNext),
        )
        val shelf = Shelf("more_like:yt:g1", ShelfKind.MORE_LIKE, Reason.BecauseYouReplayed(TrackKey("yt:g1")), listOf(good1) + bad + good2)
        val unsafeShelf = shelf.copy(id = "bad\nid")
        val state = TasteState(kept = listOf(KeptShelves(ShelfCadence.DAILY_MORE_LIKE, 20_000, listOf(shelf, unsafeShelf))))
        assertEquals(listOf(shelf.copy(items = listOf(good1, good2))), TasteState.decode(state.encode())!!.kept.single().shelves)

        // A damaged item line (its key lost the scheme) drops only that item.
        val clean = TasteState(kept = listOf(KeptShelves(ShelfCadence.DAILY_MORE_LIKE, 20_000, listOf(shelf.copy(items = listOf(good1, good2))))))
        val damaged = clean.encode().replace("item\tyt:g1\u001f", "item\tnoscheme\u001f")
        assertEquals(listOf(good2), TasteState.decode(damaged)!!.kept.single().shelves.single().items)
    }

    @Test
    fun unreadableShelvesKeepTheListenersControls() {
        val shelf = Shelf("weekly_discovery:weekly", ShelfKind.WEEKLY_DISCOVERY, Reason.NewForYou, listOf(item(fullTrack)))
        val state = TasteState(
            UserControls(mutedArtists = setOf(ArtistKey("m")), lessLikeThisTracks = setOf(TrackKey("yt:x"))),
            kept = listOf(KeptShelves(ShelfCadence.WEEKLY, 19_997, listOf(shelf))),
        )
        val text = state.encode()
        val withoutShelves = state.copy(kept = emptyList())
        assertEquals(withoutShelves, TasteState.decode(text.replace("shelves\t1", "shelves\t2")), "future shelf format")
        assertEquals(withoutShelves, TasteState.decode(text.replace("kept\tWEEKLY\u001f19997", "kept\tNOT_A_CADENCE\u001fx")), "unknown cadence")
        assertEquals(withoutShelves, TasteState.decode(text.replace("\u001fWEEKLY_DISCOVERY\u001f", "\u001fGONE_KIND\u001f")), "unknown kind")
    }

    @Test
    fun artistSkippedTwiceThisSessionWaitsAtTheBackOfRadio() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = user.likedGenres.flatMap { world.tracksOfGenre(it) }.filter { it.artistKey != seed.artistKey }.distinctBy { it.artistKey }.take(10)
        val before = engine.rankExternal(seed, candidates)
        val skipped = before.first().track.artistKey
        val theirs = world.tracks.filter { it.artistKey == skipped }.take(2)
        for (t in theirs) {
            engine.onPlayEvent(play(t, clock.now, EndReason.SKIPPED, msPlayed = 5_000))
            clock.now += 5_000
        }
        val after = engine.rankExternal(seed, candidates)
        assertEquals(candidates.map { it.key }.toSet(), after.map { it.key }.toSet(), "nothing added or lost")
        assertEquals(skipped, after.last().track.artistKey)
    }

    @Test
    fun oneShotAutoplayDoesNotCallUpstreamOnLaterPlays() = runTest {
        var calls = 0
        val counting = object : RecommendationSource {
            override suspend fun related(seed: TrackMeta, limit: Int): List<TrackMeta> {
                calls++
                return world.tracksOfGenre(user.likedGenres.first()).take(limit)
            }
        }
        val engine = engineWithHistory(upstream = counting)
        engine.startAutoplay(continuous = false)
        val afterStart = calls
        repeat(3) {
            engine.onPlayEvent(play(user.heavyRotation[it], clock.now))
            clock.now += 200_000
        }
        assertEquals(afterStart, calls)
    }

    // ---- Learning bound to a queue occurrence ----------------------------------------------------

    private val discoveryTag = SurfaceTag.format(PlayOrigin(PlayPlace.RADIO, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, served = Served.RANKED))

    @Test
    fun aRankedSongPlayedWithoutItsOwnTagTeachesNothingAboutDiscovery() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = world.tracks.filter { it.artistKey != seed.artistKey }.distinctBy { it.artistKey }.take(30)
        val pick = engine.rankExternal(seed, candidates).firstOrNull { it.slot == SlotKind.DISCOVERY }
        assertNotNull(pick, "a 30-song page has a discovery slot")
        val start = engine.explorationState
        // Played later from somewhere else: untagged, and from a search (a tag without a slot).
        engine.onPlayEvent(play(pick.track, clock.now, EndReason.SKIPPED, msPlayed = 3_000))
        clock.now += 3_000
        engine.onPlayEvent(play(pick.track, clock.now, EndReason.SKIPPED, msPlayed = 3_000, surfaceDetail = "search/-/-"))
        clock.now += 3_000
        assertEquals(start, engine.explorationState)
    }

    @Test
    fun aReplayOrBackStepOfADiscoveryPickIsNotAnOutcome() = runTest {
        val engine = engineWithHistory()
        val track = unheard
        val start = engine.explorationState
        engine.onPlayEvent(play(track, clock.now, replayed = true, surfaceDetail = discoveryTag))
        engine.onPlayEvent(play(track, clock.now, EndReason.SKIPPED, msPlayed = 3_000, startReason = StartReason.USER_PREVIOUS, surfaceDetail = discoveryTag))
        assertEquals(start, engine.explorationState)
        // Control: the pick's own play, heard to the end, is a success.
        engine.onPlayEvent(play(track, clock.now, surfaceDetail = discoveryTag))
        assertTrue(engine.explorationState.alpha > start.alpha)
    }

    // ---- Discovery credit only for songs new when played -----------------------------------------

    @Test
    fun aKeptWeeklyPickPlayedOnTwoDaysMovesThePosteriorOnce() = runTest {
        val engine = engineWithHistory()
        val weeklyTag = "home-turtle/cf/d/weekly_discovery:weekly"
        val start = engine.explorationState
        engine.onPlayEvent(play(unheard, clock.now, surfaceDetail = weeklyTag))
        val afterFirst = engine.explorationState
        assertTrue(afterFirst.alpha > start.alpha, "the first play of a new song is a discovery")
        // Tuesday: the same kept Weekly item, played to the end again from the same shelf.
        clock.now += DAY_MS
        engine.onPlayEvent(play(unheard, clock.now, surfaceDetail = weeklyTag))
        assertEquals(afterFirst, engine.explorationState, "a song already found is no second discovery")
    }

    @Test
    fun discoveryTaggedPlaysOfKnownSongsAreNeutral() = runTest {
        val engine = engineWithHistory()
        val played = user.heavyRotation[0]
        val twin = played.copy(key = TrackKey.youtube("twin-upload"), youtubeId = "twin-upload")
        engine.setSavedTracks(listOf(SavedTrack(unheard, SavedKind.LIKED, clock.now - DAY_MS)))
        val start = engine.explorationState
        // Played many times before, saved the day before, and another upload of a played song.
        for (t in listOf(played, unheard, twin)) {
            engine.onPlayEvent(play(t, clock.now, surfaceDetail = discoveryTag))
            clock.now += 200_000
        }
        assertEquals(start, engine.explorationState)
    }

    @Test
    fun aLikeDuringTheFirstPlayStillCountsAsADiscovery() = runTest {
        val engine = engineWithHistory()
        val start = engine.explorationState
        val at = clock.now
        clock.now += 200_000
        // The library sync saw the like before the play closed.
        engine.setSavedTracks(listOf(SavedTrack(unheard, SavedKind.LIKED, at + 60_000)))
        engine.onPlayEvent(play(unheard, at, liked = true, surfaceDetail = discoveryTag))
        assertTrue(engine.explorationState.alpha > start.alpha)
    }

    @Test
    fun creditHoldsWhenARebuildAlreadyReadThePlay() = runTest {
        val store = InMemoryPlayEventStore().also { it.appendAll(history) }
        val engine = world.engine(store, clock)
        engine.profile()
        val event = play(unheard, clock.now, surfaceDetail = discoveryTag)
        val stored = event.copy(id = store.append(event))
        // A rebuild between storing the play and handing it in reads it first.
        engine.refresh()
        engine.onPlayEvent(stored)

        val reference = engineWithHistory()
        reference.onPlayEvent(event)
        assertTrue(reference.explorationState.alpha > ExplorationState().alpha)
        assertEquals(reference.explorationState, engine.explorationState, "credited exactly once")
    }

    /**
     * One song by each of the listener's favourite artists (not the seed's): their long histories
     * keep them near the top after two skips, so only the session push-back can put one last.
     */
    private fun favouritesPage(seed: TrackMeta): List<TrackMeta> =
        user.favoriteArtists.filter { it != seed.artistKey }.mapNotNull { a ->
            world.tracksOf(a).firstOrNull { t -> t !in user.heavyRotation && t.key !in user.discoverLate }
        }

    /** Quick-skips two songs by [artist] at the current clock, off the page's albums (so the album cap stays out of it). */
    private suspend fun TasteEngine.skipTwice(artist: ArtistKey, page: List<TrackMeta>) {
        val pageAlbums = page.mapNotNull { it.albumKey }.toSet()
        for (t in world.tracksOf(artist).filter { it.albumKey !in pageAlbums }.take(2)) {
            onPlayEvent(play(t, clock.now, EndReason.SKIPPED, msPlayed = 5_000))
            clock.now += 5_000
        }
    }

    /** Ranks a page of favourites, quick-skips its top artist twice and returns (engine, page, that artist). */
    private suspend fun skippedTwice(seed: TrackMeta): Triple<TasteEngine, List<TrackMeta>, ArtistKey> {
        val engine = engineWithHistory()
        val candidates = favouritesPage(seed)
        val skipped = engine.rankExternal(seed, candidates).first().track.artistKey
        engine.skipTwice(skipped, candidates)
        return Triple(engine, candidates, skipped)
    }

    @Test
    fun skipsFromAnEarlierOccurrenceNoLongerPushAnArtistBack() = runTest {
        val seed = user.heavyRotation[0]
        // A new listening session (the tracker's sessionId).
        skippedTwice(seed).let { (engine, candidates, skipped) ->
            engine.onPlayEvent(play(seed, clock.now, sessionId = "s2"))
            clock.now += 200_000
            assertTrue(engine.rankExternal(seed, candidates).last().track.artistKey != skipped, "new session")
        }
        // Over half an hour without a play.
        skippedTwice(seed).let { (engine, candidates, skipped) ->
            clock.now += 31 * MINUTE_MS
            assertTrue(engine.rankExternal(seed, candidates).last().track.artistKey != skipped, "idle")
        }
        // A new queue occurrence.
        skippedTwice(seed).let { (engine, candidates, skipped) ->
            engine.beginOccurrence("q:2")
            assertTrue(engine.rankExternal(seed, candidates, station = "q:2").last().track.artistKey != skipped, "new occurrence")
        }
        // Control: the same occurrence and session keep it at the back.
        skippedTwice(seed).let { (engine, candidates, skipped) ->
            assertEquals(skipped, engine.rankExternal(seed, candidates).last().track.artistKey, "same session")
        }
    }

    @Test
    fun playsInsideAnOccurrenceSurviveItsFirstRanking() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = favouritesPage(seed)
        val skipped = engine.rankExternal(seed, candidates).first().track.artistKey
        // The occurrence begins eagerly, before its plays; its first ranking keeps what they taught.
        engine.beginOccurrence("q:2")
        engine.skipTwice(skipped, candidates)
        assertEquals(skipped, engine.rankExternal(seed, candidates, station = "q:2").last().track.artistKey)
        // A station key the engine has not seen is a new occurrence (the backstop when the begin lags).
        assertTrue(engine.rankExternal(seed, candidates, station = "q:3").last().track.artistKey != skipped)
    }

    @Test
    fun theFirstSongOfAnOccurrenceNoticedLateStillCounts() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = favouritesPage(seed)
        val skipped = engine.rankExternal(seed, candidates).first().track.artistKey
        val pageAlbums = candidates.mapNotNull { it.albumKey }.toSet()
        val (first, second) = world.tracksOf(skipped).filter { it.albumKey !in pageAlbums }.take(2)
        // A queue replaced outside the app is only seen as its first song starts: the boundary lands just after it.
        val firstStarted = clock.now
        clock.now += 300
        engine.beginOccurrence("q:2")
        clock.now += 4_700
        engine.onPlayEvent(play(first, firstStarted, EndReason.SKIPPED, msPlayed = 5_000))
        engine.onPlayEvent(play(second, clock.now, EndReason.SKIPPED, msPlayed = 5_000))
        clock.now += 5_000
        assertEquals(skipped, engine.rankExternal(seed, candidates, station = "q:2").last().track.artistKey)
    }

    @Test
    fun aLatePageForAnOccurrenceAlreadyLeftDoesNotResetTheCurrentOne() = runTest {
        val engine = engineWithHistory()
        val seed = user.heavyRotation[0]
        val candidates = favouritesPage(seed)
        val skipped = engine.rankExternal(seed, candidates).first().track.artistKey
        engine.beginOccurrence("q:1")
        clock.now += 10_000
        engine.beginOccurrence("q:2")
        clock.now += 10_000
        engine.skipTwice(skipped, candidates)
        // A page ranked for q:1 comes back after the listener moved on to q:2.
        engine.rankExternal(seed, candidates, station = "q:1")
        engine.beginOccurrence("q:1")
        assertEquals(skipped, engine.rankExternal(seed, candidates, station = "q:2").last().track.artistKey)
    }

    @Test
    fun aNewOccurrenceKeepsExplorationAndControls() = runTest {
        val engine = engineWithHistory()
        engine.onPlayEvent(play(world.tracks.last(), clock.now, surfaceDetail = discoveryTag))
        engine.lessLikeThis(LessLikeThis.Track(world.tracks[1].key, world.tracks[1].artistKey))
        engine.setDiscoveryDial(DiscoveryDial.fromPosition(0.8))
        val exploration = engine.explorationState
        val controls = engine.listenerControls
        val recent = engine.recentlyRecommended()
        engine.beginOccurrence("q:7")
        engine.rankExternal(null, world.tracks.take(20), station = "q:8")
        assertEquals(exploration, engine.explorationState)
        assertEquals(controls, engine.listenerControls)
        assertTrue(engine.recentlyRecommended().containsAll(recent), "recently recommended memory kept")
    }

    @Test
    fun repairedLegacySkipsNoLongerCountAgainstASong() = runTest {
        val skipped = world.tracks.last()
        val next = world.tracks.first()
        // An older build labelled a replaced queue as a quick skip of the song before it.
        val legacy = (0 until 3).flatMap { i ->
            val at = clock.now - (i + 1) * DAY_MS
            listOf(
                play(skipped, at, EndReason.SKIPPED, msPlayed = 5_000, sessionId = "s$i"),
                play(next, at + 5_000, startReason = StartReason.UNKNOWN, sessionId = "s$i").copy(position = 1),
            )
        }
        val store = InMemoryPlayEventStore().also { it.appendAll(legacy) }
        var lens = HistoryLens()
        val engine = world.engine(LensedPlayEventStore(store) { lens }, clock)
        assertTrue(engine.profile().tracks.getValue(skipped.key).affinity < 0)

        lens = HistoryLens(repairLegacySkips = true)
        engine.refresh()
        assertEquals(0.0, engine.profile().tracks.getValue(skipped.key).affinity)
        assertEquals(0, engine.profile().tracks.getValue(skipped.key).quickSkips)
        assertEquals(6L, store.count()) // stored history is unchanged

        lens = HistoryLens()
        engine.refresh()
        assertTrue(engine.profile().tracks.getValue(skipped.key).affinity < 0)
    }

    @Test
    fun explorationCanBeReplacedAndIsSaved() = runTest {
        val engine = engineWithHistory()
        engine.lessLikeThis(LessLikeThis.Track(world.tracks[1].key, world.tracks[1].artistKey))
        val controls = engine.listenerControls
        val chosen = ExplorationState(alpha = 7.0, beta = 3.0)
        engine.setExploration(chosen)
        assertEquals(chosen, engine.explorationState)
        assertEquals(chosen, TasteState.decode(engine.exportState())!!.exploration)
        assertEquals(controls, engine.listenerControls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun observeKeepsLearningAfterAFailingPlay() = runTest {
        val stored = InMemoryPlayEventStore()
        var reads = 0
        val events = object : PlayEventStore by stored {
            override suspend fun since(sinceMs: Long, limit: Int): List<PlayEvent> {
                if (reads++ == 0) throw IllegalStateException("database is locked")
                return stored.since(sinceMs, limit)
            }
        }
        val errors = ArrayList<Throwable>()
        val engine = TasteEngine(
            events = events, store = world.store, catalog = world.catalog, clock = clock, random = Random(7),
            onObserveError = { errors += it },
        )
        engine.observe(backgroundScope)
        runCurrent()
        val (a, b) = world.tracks.take(2)
        // A throw used to end the collector, and with it all learning until the app restarted.
        events.append(play(a, clock.now))
        runCurrent()
        events.append(play(b, clock.now, EndReason.SKIPPED, msPlayed = 4_000))
        runCurrent()

        assertEquals(1, errors.size, "errors: $errors")
        val profile = engine.profile()
        assertTrue(profile.hasHeard(b.key), "the play after a failure was not learned")
        assertTrue(profile.hasHeard(a.key), "the failed play was lost instead of rebuilt from the store")
        // The rebuild B triggered already read B from the store: it counts once, not twice.
        assertEquals(1, profile.track(a.key)!!.plays)
        assertEquals(1, profile.track(b.key)!!.plays)
        assertEquals(1, profile.recentPlays.count { it.track == b.key })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aPlayThatFailsHalfwayIsRebuiltAndNoPlayCountsTwice() = runTest {
        val stored = InMemoryPlayEventStore()
        var reads = 0
        val events = object : PlayEventStore by stored {
            override suspend fun since(sinceMs: Long, limit: Int): List<PlayEvent> {
                reads++
                return stored.since(sinceMs, limit)
            }
        }
        val (a, b, c, d) = world.tracks.take(4)
        var failed = false
        val vectors = object : EmbeddingStore by world.store {
            override fun trackVector(key: TrackKey): FloatArray? {
                if (key == a.key && !failed) {
                    failed = true
                    throw IllegalStateException("pack read failed")
                }
                return world.store.trackVector(key)
            }
        }
        val errors = ArrayList<Throwable>()
        val engine = TasteEngine(
            events = events, store = vectors, catalog = world.catalog, clock = clock, random = Random(7),
            onObserveError = { errors += it },
        )
        engine.profile()
        engine.observe(backgroundScope)
        runCurrent()
        // A is added to the profile, then its vector read throws: the half-applied play must go.
        events.append(play(a, clock.now))
        runCurrent()
        // Two plays stored before the collector runs: the rebuild for B reads both.
        events.append(play(b, clock.now, EndReason.SKIPPED, msPlayed = 4_000))
        events.append(play(c, clock.now))
        runCurrent()
        events.append(play(d, clock.now))
        runCurrent()

        assertEquals(1, errors.size, "errors: $errors")
        // The first load, then one rebuild after the failure; D is learned without another.
        assertEquals(2, reads)
        val profile = engine.profile()
        for (t in listOf(a, b, c, d)) assertEquals(1, profile.track(t.key)?.plays, t.title)
        assertEquals(1, profile.recentPlays.count { it.track == b.key })
    }

    @Test
    fun aRefreshThatFailsWhileLoadedDoesNotSkipAPlayItRead() = runTest {
        val stored = InMemoryPlayEventStore().also { it.appendAll(history) }
        var failFeedback = false
        val events = object : PlayEventStore by stored {
            override suspend fun feedbackSince(sinceMs: Long, limit: Int): List<TrackFeedback> {
                if (failFeedback) throw IllegalStateException("database is locked")
                return stored.feedbackSince(sinceMs, limit)
            }
        }
        val engine = world.engine(events, clock)
        engine.profile()
        val track = world.tracks.first { t -> history.none { it.trackKey == t.key } }
        // Stored but not yet delivered when a refresh reads the plays and then fails.
        val id = events.append(play(track, clock.now))
        failFeedback = true
        assertTrue(runCatching { engine.refresh() }.isFailure)
        failFeedback = false
        engine.onPlayEvent(play(track, clock.now).copy(id = id))
        assertEquals(1, engine.profile().track(track.key)?.plays, "the kept profile never learned the play")
    }

    @Test
    fun aDamagedTrackKeyCostsOnlyThatKey() = runTest {
        val one = TrackKey("yt:1")
        val two = TrackKey("yt:2")
        val text = TasteState(
            UserControls(mutedArtists = setOf(ArtistKey("a")), lessLikeThisTracks = setOf(one, two)),
            recent = listOf(one, two),
        ).encode()
        val damaged = text.replace("yt:2", "nocolon")
        assertTrue(damaged != text)

        // A key without its scheme threw in TrackKey's init, and the whole state went with it.
        val decoded = assertNotNull(TasteState.decode(damaged), "a damaged track key discarded the whole state")
        assertEquals(setOf(ArtistKey("a")), decoded.controls.mutedArtists)
        assertEquals(setOf(one), decoded.controls.lessLikeThisTracks)
        assertEquals(listOf(one), decoded.recent)
        assertTrue(engineWithHistory().importState(damaged))
    }

    @Test
    fun aNonFiniteOrNonPositivePosteriorDecodesAsThePrior() = runTest {
        val text = TasteState(UserControls(mutedArtists = setOf(ArtistKey("a"))), ExplorationState(3.5, 7.25)).encode()
        for (bad in listOf("NaN", "Infinity", "-Infinity", "0.0", "-1.0", "1.0E7")) {
            val badAlpha = text.replace("exploration\t3.5", "exploration\t$bad")
            val badBeta = text.replace("\u001f7.25", "\u001f$bad")
            for (damaged in listOf(badAlpha, badBeta)) {
                assertTrue(damaged != text, bad)
                val decoded = assertNotNull(TasteState.decode(damaged), bad)
                assertEquals(ExplorationState(), decoded.exploration, bad)
                assertEquals(setOf(ArtistKey("a")), decoded.controls.mutedArtists, bad)
            }
        }

        // Such a posterior made every Thompson draw throw: autoplay, radio and For you all failed.
        val engine = engineWithHistory()
        assertTrue(engine.importState(text.replace("exploration\t3.5", "exploration\tNaN")))
        val seed = user.heavyRotation[0]
        assertTrue(engine.startAutoplay(seed).isNotEmpty())
        engine.radio(RadioSeed.Track(seed))
        engine.forYou()
    }
}
