package app.turtleplayer.search.golden

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.Clock
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.TextNormalizer
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.search.AlbumResult
import app.turtleplayer.search.ArtistResult
import app.turtleplayer.search.FakeOnlineProvider
import app.turtleplayer.search.HistoryAffinityProvider
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.LocalSource
import app.turtleplayer.search.MixResult
import app.turtleplayer.search.ResultItem
import app.turtleplayer.search.SearchConfig
import app.turtleplayer.search.SearchEngine
import app.turtleplayer.search.SearchResults
import app.turtleplayer.search.TrackResult
import app.turtleplayer.search.fmt
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Runs every golden query through the full engine (local + lyrics + fake online + history
 * affinity) and checks top-1 and top-3 hit rates. Failures are printed with the actual top 3 so a
 * regression is easy to diagnose. The CI gate: a regression over 2% blocks the merge. Golden values
 * are the engine's rates when the gate was set; lower them only with a written reason in the PR,
 * raise them when the engine improves.
 */
class GoldenQuerySetTest {
    private val now = 1_790_000_000_000L
    private val clock = Clock { now }

    private suspend fun buildEngine(scope: TestScope, config: SearchConfig = SearchConfig()): SearchEngine {
        val library = LocalLibrary()
        val events = InMemoryPlayEventStore()
        var t = now - 30 * DAY_MS
        for (row in GoldenCatalog.library) {
            val sources = buildSet {
                if (row.inLibrary) add(LocalSource.LIBRARY)
                if (row.plays > 0) add(LocalSource.HISTORY)
            }
            library.upsert(row.meta, sources)
            GoldenCatalog.lyrics[row.meta.youtubeId]?.let { library.putLyrics(row.meta, it) }
            repeat(row.plays) { i ->
                t += 3 * 60_000L
                events.append(
                    PlayEvent(
                        track = row.meta, sessionId = "s${i % 3}", position = i, surface = Surface.LIBRARY,
                        startReason = StartReason.TAPPED, endReason = EndReason.COMPLETED, startedAtMs = t,
                        msPlayed = 200_000, durationMs = 200_000,
                    ),
                )
            }
        }
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        return SearchEngine(
            library = library,
            online = FakeOnlineProvider(GoldenCatalog.online, delayMs = 150),
            affinity = HistoryAffinityProvider(events, clock),
            cpuDispatcher = dispatcher,
            config = config,
        )
    }

    private fun matches(item: ResultItem, expect: Expect): Boolean = when (expect) {
        is Expect.Track -> item is TrackResult && (item.track.youtubeId == expect.id || item.alternates.any { it.id == expect.id })
        is Expect.Artist -> item is ArtistResult && item.artist == ArtistKey.of(expect.name)
        is Expect.Album -> item is AlbumResult && item.key == "${ArtistKey.of(expect.artist).value}|${TextNormalizer.key(expect.title)}"
        Expect.Mix -> item is MixResult
    }

    private fun describe(item: ResultItem): String = when (item) {
        is TrackResult -> "track ${item.track.youtubeId} '${item.track.title}' ${item.score.fmt()}"
        is ArtistResult -> "artist ${item.name} ${item.score.fmt()}"
        is AlbumResult -> "album ${item.title} ${item.score.fmt()}"
        is MixResult -> "mix"
    }

    @Test
    fun savedUploadPreferenceReturnsTheExpectedPrimaryResult() = runTest {
        val engine = buildEngine(this, SearchConfig(minOnlineChars = 1, preferSavedUpload = true))
        val misses = GoldenQueries.all.filter { example ->
            val top = engine.search(example.query).last().ranked.firstOrNull()
            val expected = example.expect
            when {
                top == null -> true
                expected is Expect.Track -> top !is TrackResult || top.track.youtubeId != expected.id
                else -> !matches(top, expected)
            }
        }
        assertTrue(misses.isEmpty(), "Primary results changed for " + misses.map { it.query })
    }

    @Test
    fun goldenQuerySetMeetsHitRateThresholds() = runTest { measure("Golden set", GoldenQueries.all, GOLDEN_TOP1, GOLDEN_TOP3) }

    /** The queries nobody tuned for, so the golden set's perfect score can be believed. */
    @Test
    fun independentQueriesMeetHitRateThresholds() = runTest { measure("Independent set", IndependentQueries.all, INDEPENDENT_TOP1, INDEPENDENT_TOP3) }

    /**
     * The same queries as the search page asks them, which also searches online from the first letter and prefers a saved
     * upload. Only the song the page would play counts: another upload of it behind the result is not a hit.
     */
    @Test
    fun independentQueriesFindTheUploadThatPlays() = runTest {
        val (first, top3) = playableHits(IndependentQueries.all)
        assertTrue(first >= 63 && top3 >= 64, "Independent set: $first first and $top3 in the top three, was 63 and 64")
    }

    @Test
    fun otherLanguagesAndVersionsFindTheUploadThatPlays() = runTest {
        val (first, top3) = playableHits(IndependentQueries.languagesAndVersions)
        assertTrue(first >= 35 && top3 >= 35, "Languages and versions: $first first and $top3 in the top three, was 35 on its first run")
    }

    /** How many of [queries] have the right song first, and in the top three, with the search page's own settings. */
    private suspend fun TestScope.playableHits(queries: List<GoldenQuery>): Pair<Int, Int> {
        val engine = buildEngine(this, SearchConfig(minOnlineChars = 1, preferSavedUpload = true))
        fun plays(item: ResultItem, expect: Expect) = if (expect is Expect.Track) item is TrackResult && item.track.youtubeId == expect.id else matches(item, expect)
        val ranks = queries.map { query ->
            val ranked = engine.search(query.query).last().ranked
            val rank = ranked.take(3).indexOfFirst { plays(it, query.expect) }
            if (rank != 0) println("  ${if (rank > 0) "top3 " else "MISS "}'${query.query}' expected ${query.expect} got: " + ranked.take(3).joinToString(" | ") { describe(it) })
            rank
        }
        println("  first ${ranks.count { it == 0 }}, top three ${ranks.count { it >= 0 }} of ${queries.size}")
        return ranks.count { it == 0 } to ranks.count { it >= 0 }
    }

    /** An artist and an album's name mean the album, unless a song has that name too; covers never gain from the name of who they cover. */
    @Test
    fun anAlbumByNameWinsOnlyWithoutATitleTrack() = runTest {
        val engine = buildEngine(this)
        suspend fun top(query: String) = engine.search(query).last().ranked.first()
        for (query in listOf("nirvana nevermind", "nevermind nirvana")) assertTrue(top(query) is AlbumResult, "$query: ${describe(top(query))}")
        for ((query, id) in listOf("starboy the weeknd" to "weeknd-starboy", "michael jackson thriller" to "mj-thriller", "yellow coldplay" to "coldplay-yellow")) {
            assertTrue(matches(top(query), Expect.Track(id)), "$query: ${describe(top(query))}")
        }
    }

    private suspend fun TestScope.measure(name: String, queries: List<GoldenQuery>, golden1: Double, golden3: Double) {
        val engine = buildEngine(this)
        var top1 = 0
        var top3 = 0
        val failures = ArrayList<String>()
        val perCategory = HashMap<Category, IntArray>() // [count, top1, top3]
        for (g in queries) {
            val results: SearchResults = engine.search(g.query).last()
            val ranked = results.ranked
            val hit1 = ranked.firstOrNull()?.let { matches(it, g.expect) } == true
            val hit3 = ranked.take(3).any { matches(it, g.expect) }
            if (hit1) top1++
            if (hit3) top3++
            perCategory.getOrPut(g.category) { IntArray(3) }.let {
                it[0]++
                if (hit1) it[1]++
                if (hit3) it[2]++
            }
            if (!hit1) {
                failures += "${if (hit3) "top3 " else "MISS "}'${g.query}' expected ${g.expect} " +
                    "[intent=${results.query.intent} ${results.query.confidence.fmt(2)}] got: " +
                    ranked.take(3).joinToString(" | ") { describe(it) }
            }
        }
        val n = queries.size
        val rate1 = top1.toDouble() / n
        val rate3 = top3.toDouble() / n
        println("$name: $n queries, top-1 ${rate1.fmt()}, top-3 ${rate3.fmt()}")
        perCategory.entries.sortedBy { it.key }.forEach { (c, v) -> println("  $c: ${v[1]}/${v[0]} top-1, ${v[2]}/${v[0]} top-3") }
        failures.forEach { println("  $it") }
        assertTrue(rate3 >= golden3 * 0.98, "$name: top-3 hit rate regressed: $rate3 < $golden3")
        assertTrue(rate1 >= golden1 * 0.98, "$name: top-1 hit rate regressed: $rate1 < $golden1")
    }

    private companion object {
        const val GOLDEN_TOP1 = 1.0
        // 59 of 65 first on the first run, 62 after two general fixes, 63 after a third (27 Dec 2026). Still missed: an
        // English word for a kana title, and an artist whose name lost a letter.
        const val INDEPENDENT_TOP1 = 63.0 / 65
        const val INDEPENDENT_TOP3 = 64.0 / 65
        const val GOLDEN_TOP3 = 1.0
    }
}
