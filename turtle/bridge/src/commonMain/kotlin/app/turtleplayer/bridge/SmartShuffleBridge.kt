package app.turtleplayer.bridge

import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.HistoryLens
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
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
    /** The row every tag of this shuffle carries: the playlist's ([HistoryLens.playlistRow]), or null. */
    internal val row: String? = null,
)

/**
 * Smart Shuffle for a playlist or album: YouTube's radio for a few of its songs gives the
 * candidates, the taste engine ranks them, and [SmartShuffle] mixes them into the shuffled list.
 * A plain-shuffled head plays at once ([open]); the arranged rest follows ([rest]), so the radio
 * lookups never hold up the first song. The queue is attributed on the [PlayerObserver],
 * recommendations with their generator, so their skips and finishes train the engine.
 * Anything slow or failing gives a plain shuffle instead. Each queued recommendation says which
 * playlist song's radio it came from ([whys]); a song whose radio the listener said "Not for this
 * reason" to never seeds a Smart Shuffle again.
 */
internal class SmartShuffleBridge(
    private val taste: TasteEngine,
    private val cache: SongCache,
    private val observer: PlayerObserver,
    private val radio: RecommendationSource = YouTubeRadioSource(cache),
    private val random: Random = Random.Default,
    private val whys: SongWhys? = null,
) {
    /** The arranged queue (song, tag), and why each recommendation in it was added. */
    private class Arranged(
        val items: List<Pair<SongItem, String>>,
        val whys: Map<String, SongWhy> = emptyMap(),
    )

    /** Radio candidates, merged, with the seed whose radio first surfaced each (by YouTube id). */
    private class Found(
        val tracks: List<TrackMeta>,
        val seedOf: Map<String, TrackMeta>,
    )

    /**
     * The first [HEAD] songs of a plain shuffle of [songs], to play now. The whole loaded list is
     * attributed as one queue (a new occurrence), which [rest] extends with what it appends. From a
     * playlist page, [playlistId] tags every song with the playlist's row, recommendations included,
     * so "Don't learn from this playlist" covers the whole shuffle.
     */
    fun open(
        songs: List<SongItem>,
        playlistId: String? = null,
    ): SmartShuffleRun {
        val row = playlistId?.let { HistoryLens.playlistRow(notLearnedPlaylistKey(it)) }
        val loaded = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val head = plain(loaded, row).items.take(HEAD).map { it.first }
        // The occurrence this attribution began: read back later, another queue could have begun in between.
        val gen = observer.attribute(loaded.associate { it.id to plainTag(row) })
        return SmartShuffleRun(head, loaded, gen, this, row)
    }

    /**
     * The rest of [run]'s shuffle after its head, recommendations mixed in, within about 3 s.
     * [rest]: the whole playlist when the page loaded only part of it (null when it can't be had). It
     * loads alongside the radio lookups, within the same budget; past it, the loaded songs are used.
     * Empty when the listener has moved on from the queue [run] opened.
     */
    suspend fun rest(run: SmartShuffleRun, rest: (suspend () -> List<SongItem>?)?): List<SongItem> = withContext(Dispatchers.Default) {
        val loaded = run.loaded
        val row = run.row
        if (loaded.size < 2 && rest == null) return@withContext emptyList()
        val arranged =
            try {
                withTimeoutOrNull(BUDGET_MS) { mix(loaded, rest, row) } ?: plain(loaded, row).also {
                    TurtleLog.info("smart shuffle: plain shuffle (recommendations exceeded ${BUDGET_MS}ms)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("smart shuffle failed, plain shuffle used", e)
                plain(loaded, row)
            }
        val headIds = run.head.mapTo(HashSet()) { it.id }
        val remainder = arranged.items.filter { it.first.id !in headIds }
        if (remainder.isEmpty()) return@withContext emptyList()
        // Appended songs join the head's attribution: a new one would end it, and tags are capped.
        if (!observer.extendAttribution(remainder.associate { it.first.id to it.second }, run.gen)) {
            TurtleLog.info("smart shuffle: the listener moved on, the rest was not queued")
            return@withContext emptyList()
        }
        val remainderIds = remainder.mapTo(HashSet()) { it.first.id }
        whys?.put(run.gen, arranged.whys.filterKeys { it in remainderIds })
        remainder.map { it.first }
    }

    private suspend fun mix(loaded: List<SongItem>, rest: (suspend () -> List<SongItem>?)?, row: String?): Arranged = coroutineScope {
        val started = TimeSource.Monotonic.markNow()
        // A failing load is caught in its own coroutine: thrown out of it, it would cancel the radio
        // lookups beside it and leave a plain shuffle. The loaded songs are used instead.
        val whole =
            rest?.let {
                async {
                    try {
                        it()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        TurtleLog.error("smart shuffle: the rest of the playlist failed to load", e)
                        null
                    }
                }
            }
        // Seeds by different artists, so the mix spans the playlist rather than one corner of it, and never
        // a song whose radio the listener said "Not for this reason" to.
        val suppressed = taste.controls.suppressedReasons
        val seeds =
            loaded.map { it.toTrackMeta() }.shuffled(random).distinctBy { it.artistKey }
                .filter { Reason.UpstreamRadio(it.key).key !in suppressed }
                .take(SEEDS)
        val candidates = candidates(seeds, loaded.mapTo(HashSet()) { it.id })
        val waitMs = (REST_MS - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
        val fetched = whole?.let { w -> withTimeoutOrNull(waitMs) { w.await() }.also { w.cancel() } }
        val own = fetched?.filter { it.id.isNotBlank() }?.distinctBy { it.id }?.takeIf { it.size > loaded.size } ?: loaded
        if (whole != null && own === loaded) TurtleLog.info("smart shuffle: the rest of the playlist did not load; shuffling the ${loaded.size} loaded songs")
        val ownIds = own.mapTo(HashSet()) { it.id }
        mixInto(own, seeds, Found(candidates.tracks.filter { it.youtubeId !in ownIds }, candidates.seedOf), row)
    }

    private suspend fun mixInto(own: List<SongItem>, seeds: List<TrackMeta>, found: Found, row: String?): Arranged {
        val metas = own.map { it.toTrackMeta() }
        val candidates = found.tracks
        if (candidates.isEmpty() || seeds.isEmpty()) return plain(own, row)
        // Ranking gives every candidate the first seed's radio as its reason; each one's own seed is in [found].
        val ranked = taste.rankExternal(seeds.first(), candidates)
        val profile = taste.profile()
        val arranged = SmartShuffle(random).arrange(metas, ranked, taste.controls, profile)
        val byId = own.associateBy { it.id }
        val out = ArrayList<Pair<SongItem, String>>(arranged.size)
        val whys = HashMap<String, SongWhy>()
        for (item in arranged) {
            val id = item.track.youtubeId ?: continue
            val song = byId[id] ?: cache.get(id) ?: continue
            val rec = item.recommendation
            out += song to SurfaceTag.format(PlayOrigin(PlayPlace.SMART_SHUFFLE, rec?.source, rec?.slot, row = row))
            if (rec != null) {
                val seed = found.seedOf[id]
                whys[id] =
                    SongWhy(
                        PlayPlace.SMART_SHUFFLE,
                        seed?.let { Reason.UpstreamRadio(it.key) },
                        seed?.title?.takeIf { it.isNotBlank() },
                        newToYou = (profile.track(item.track.key)?.plays ?: 0) == 0,
                        canDismiss = seed != null,
                    )
            }
        }
        TurtleLog.info("smart shuffle: ${own.size} songs, ${out.size - own.size} recommendations from ${candidates.size} candidates")
        return Arranged(out, whys)
    }

    /** Each seed's radio, merged round-robin so every seed is represented near the top. */
    private suspend fun candidates(seeds: List<TrackMeta>, exclude: Set<String>): Found = coroutineScope {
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
        val seedOf = HashMap<String, TrackMeta>()
        for (i in 0 until (radios.maxOfOrNull { it.size } ?: 0)) {
            for ((k, r) in radios.withIndex()) {
                val t = r.getOrNull(i) ?: continue
                val id = t.youtubeId ?: continue
                if (seen.add(id)) {
                    merged += t
                    seedOf[id] = seeds[k]
                }
            }
        }
        Found(merged, seedOf)
    }

    /** Fallback: random order, no artist twice in a row where avoidable. */
    private fun plain(own: List<SongItem>, row: String?): Arranged {
        val byId = own.associateBy { it.id }
        val tag = plainTag(row)
        return Arranged(
            SmartShuffle(random)
                .arrange(own.map { it.toTrackMeta() }, emptyList())
                .mapNotNull { it.track.youtubeId?.let(byId::get) }
                .map { it to tag },
        )
    }

    /** The tag of the shuffle's own songs. */
    private fun plainTag(row: String?): String = SurfaceTag.format(PlayOrigin(PlayPlace.SMART_SHUFFLE, row = row))

    companion object {
        private const val BUDGET_MS = 3_000L
        // How long the rest of a paged playlist may take, leaving time to rank and arrange.
        private const val REST_MS = 2_000L
        private const val RADIO_MS = 2_200L
        private const val SEEDS = 3
        private const val RADIO_LIMIT = 50

        // Songs played at once, before the recommendations are in.
        private const val HEAD = 2
    }
}
