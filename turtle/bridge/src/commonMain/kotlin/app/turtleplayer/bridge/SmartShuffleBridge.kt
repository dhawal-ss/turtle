package app.turtleplayer.bridge

import app.turtleplayer.core.TrackMeta
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.RecommendationSource
import app.turtleplayer.taste.SmartShuffle
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random
import kotlin.time.TimeSource

/**
 * A Smart Shuffle under way: [head] plays at once, and the rest of the shuffle (with its
 * recommendations) is appended after it once built. Without a bridge there is nothing to append.
 */
class SmartShuffleRun internal constructor(
    val head: List<SongItem>,
    internal val loaded: List<SongItem>,
    internal val gen: Long,
    internal val bridge: SmartShuffleBridge?,
)

/**
 * Smart Shuffle for a playlist or album: YouTube's radio for a few of its songs gives the
 * candidates, the taste engine ranks them, and [SmartShuffle] mixes them into the shuffled list.
 * A plain-shuffled head plays at once ([open]); the arranged rest follows ([rest]), so the radio
 * lookups never hold up the first song. The queue is attributed on the [PlayerObserver],
 * recommendations with their generator, so their skips and finishes train the engine.
 * Anything slow or failing gives a plain shuffle instead.
 */
internal class SmartShuffleBridge(
    private val taste: TasteEngine,
    private val cache: SongCache,
    private val observer: PlayerObserver,
    private val radio: RecommendationSource = YouTubeRadioSource(cache),
    private val random: Random = Random.Default,
) {
    /**
     * The first [HEAD] songs of a plain shuffle of [songs], to play now. The whole loaded list is
     * attributed as one queue (a new occurrence), which [rest] extends with what it appends.
     */
    fun open(songs: List<SongItem>): SmartShuffleRun {
        val loaded = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val head = plain(loaded).take(HEAD).map { it.first }
        observer.attribute(loaded.associate { it.id to PLAIN_TAG })
        return SmartShuffleRun(head, loaded, observer.occurrence(), this)
    }

    /**
     * The rest of [run]'s shuffle after its head, recommendations mixed in, within about 3 s.
     * [rest]: the whole playlist when the page loaded only part of it (null when it can't be had). It
     * loads alongside the radio lookups, within the same budget; past it, the loaded songs are used.
     * Empty when the listener has moved on from the queue [run] opened.
     */
    suspend fun rest(run: SmartShuffleRun, rest: (suspend () -> List<SongItem>?)?): List<SongItem> = withContext(Dispatchers.Default) {
        val loaded = run.loaded
        if (loaded.size < 2 && rest == null) return@withContext emptyList()
        val arranged =
            try {
                withTimeoutOrNull(BUDGET_MS) { mix(loaded, rest) } ?: plain(loaded).also {
                    TurtleLog.info("smart shuffle: plain shuffle (recommendations exceeded ${BUDGET_MS}ms)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("smart shuffle failed, plain shuffle used", e)
                plain(loaded)
            }
        val headIds = run.head.mapTo(HashSet()) { it.id }
        val remainder = arranged.filter { it.first.id !in headIds }
        if (remainder.isEmpty()) return@withContext emptyList()
        // Appended songs join the head's attribution: a new one would end it, and tags are capped.
        if (!observer.extendAttribution(remainder.associate { it.first.id to it.second }, run.gen)) {
            TurtleLog.info("smart shuffle: the listener moved on, the rest was not queued")
            return@withContext emptyList()
        }
        remainder.map { it.first }
    }

    private suspend fun mix(loaded: List<SongItem>, rest: (suspend () -> List<SongItem>?)?): List<Pair<SongItem, String>> = coroutineScope {
        val started = TimeSource.Monotonic.markNow()
        val whole = rest?.let { async { it() } }
        // Seeds by different artists, so the mix spans the playlist rather than one corner of it.
        val seeds = loaded.map { it.toTrackMeta() }.shuffled(random).distinctBy { it.artistKey }.take(SEEDS)
        val candidates = candidates(seeds, loaded.mapTo(HashSet()) { it.id })
        val waitMs = (REST_MS - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
        val fetched = whole?.let { w -> withTimeoutOrNull(waitMs) { w.await() }.also { w.cancel() } }
        val own = fetched?.filter { it.id.isNotBlank() }?.distinctBy { it.id }?.takeIf { it.size > loaded.size } ?: loaded
        if (whole != null && own === loaded) TurtleLog.info("smart shuffle: the rest of the playlist did not load; shuffling the ${loaded.size} loaded songs")
        val ownIds = own.mapTo(HashSet()) { it.id }
        mixInto(own, seeds, candidates.filter { it.youtubeId !in ownIds })
    }

    private suspend fun mixInto(own: List<SongItem>, seeds: List<TrackMeta>, candidates: List<TrackMeta>): List<Pair<SongItem, String>> {
        val metas = own.map { it.toTrackMeta() }
        if (candidates.isEmpty() || seeds.isEmpty()) return plain(own)
        val ranked = taste.rankExternal(seeds.first(), candidates)
        val arranged = SmartShuffle(random).arrange(metas, ranked, taste.controls, taste.profile())
        val byId = own.associateBy { it.id }
        val out = ArrayList<Pair<SongItem, String>>(arranged.size)
        for (item in arranged) {
            val id = item.track.youtubeId ?: continue
            val song = byId[id] ?: cache.get(id) ?: continue
            val rec = item.recommendation
            out += song to SurfaceTag.format(PlayOrigin(PlayPlace.SMART_SHUFFLE, rec?.source, rec?.slot))
        }
        TurtleLog.info("smart shuffle: ${own.size} songs, ${out.size - own.size} recommendations from ${candidates.size} candidates")
        return out
    }

    /** Each seed's radio, merged round-robin so every seed is represented near the top. */
    private suspend fun candidates(seeds: List<TrackMeta>, exclude: Set<String>): List<TrackMeta> = coroutineScope {
        val radios = seeds.map { seed ->
            async {
                withTimeoutOrNull(RADIO_MS) {
                    try {
                        radio.related(seed, RADIO_LIMIT)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        TurtleLog.error("smart shuffle: radio for ${seed.youtubeId} failed", e)
                        null
                    }
                }.orEmpty()
            }
        }.awaitAll()
        val seen = HashSet(exclude)
        val merged = ArrayList<TrackMeta>()
        for (i in 0 until (radios.maxOfOrNull { it.size } ?: 0)) {
            for (r in radios) {
                val t = r.getOrNull(i) ?: continue
                val id = t.youtubeId ?: continue
                if (seen.add(id)) merged += t
            }
        }
        merged
    }

    /** Fallback: random order, no artist twice in a row where avoidable. */
    private fun plain(own: List<SongItem>): List<Pair<SongItem, String>> {
        val byId = own.associateBy { it.id }
        return SmartShuffle(random)
            .arrange(own.map { it.toTrackMeta() }, emptyList())
            .mapNotNull { it.track.youtubeId?.let(byId::get) }
            .map { it to PLAIN_TAG }
    }

    companion object {
        private const val BUDGET_MS = 3_000L
        // How long the rest of a paged playlist may take, leaving time to rank and arrange.
        private const val REST_MS = 2_000L
        private const val RADIO_MS = 2_200L
        private const val SEEDS = 3
        private const val RADIO_LIMIT = 50

        // Songs played at once, before the recommendations are in.
        private const val HEAD = 2
        private val PLAIN_TAG = SurfaceTag.format(PlayOrigin(PlayPlace.SMART_SHUFFLE))
    }
}
