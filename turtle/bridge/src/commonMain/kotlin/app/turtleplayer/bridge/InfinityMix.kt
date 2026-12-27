package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.Clock
import app.turtleplayer.core.TrackKey
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.taste.CandidateSource
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.PlayOrigin
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.QueueItem
import app.turtleplayer.taste.Served
import app.turtleplayer.taste.SlotKind
import app.turtleplayer.taste.SongKeys
import app.turtleplayer.taste.SurfaceTag
import app.turtleplayer.taste.TasteEngine
import app.turtleplayer.taste.TasteProfile
import app.turtleplayer.taste.UserControls
import app.turtleplayer.taste.steerOf
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLive
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.state.SongLikeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.random.Random

/** Songs in a new mix's first batch: its opening songs and the rest Shell asks for once they play. */
internal const val INFINITY_FIRST_BATCH = 12

/** The Infinity Mix's state, readable before our runtime is up (empty until restored). */
internal val infinityStateFlow = MutableStateFlow(InfinityState())

/** What the Infinity Mix reads from YouTube: a genre's top songs, a song's radio and a Moods & genres category's songs. */
internal interface InfinitySource {
    suspend fun search(query: String): List<SongItem>

    suspend fun radio(seedId: String): List<SongItem>

    suspend fun category(
        browseId: String,
        params: String?,
    ): List<SongItem>
}

/** [InfinitySource] on upstream's repository. */
internal class YouTubeInfinitySource(
    private val repository: () -> YouTubeRepository = { GlobalYouTubeRepository.instance },
) : InfinitySource {
    override suspend fun search(query: String): List<SongItem> =
        repository().searchFiltered(query, SearchFilter.SONG, allowOfflineFallback = false).items.filterIsInstance<SongItem>()

    override suspend fun radio(seedId: String): List<SongItem> = repository().startRadio(seedId)

    /** A category page's songs; most pages hold only playlists, so then the songs of its first two. */
    override suspend fun category(
        browseId: String,
        params: String?,
    ): List<SongItem> {
        val items = repository().getBrowsePageData(browseId, params, loadAllPages = false).sections.flatMap { it.items }
        val songs = items.filterIsInstance<SongItem>()
        if (songs.size >= CATEGORY_MIN_SONGS) return songs
        return songs +
            items.filterIsInstance<PlaylistItem>().take(CATEGORY_PLAYLISTS).flatMap { playlist ->
                try {
                    repository().getPlaylistPlaybackPage(playlist.id).songs.take(CATEGORY_PLAYLIST_SONGS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("infinity: could not read a category playlist", e)
                    emptyList()
                }
            }
    }

    private companion object {
        const val CATEGORY_MIN_SONGS = 4
        const val CATEGORY_PLAYLISTS = 2
        const val CATEGORY_PLAYLIST_SONGS = 25
    }
}

/**
 * A YouTube Music Moods & genres category the listener put into the Infinity Mix. [id] is stable
 * ([InfinityCategories.idOf]) and is what the picks save; [title] is YouTube's own, in the listener's
 * content language.
 */
data class InfinityCategory(
    val id: String,
    val title: String,
    internal val browseId: String,
    internal val params: String?,
)

/** Ids for YouTube's categories, kept apart from Turtle's fixed [InfinityGenres] by their prefix. */
object InfinityCategories {
    const val PREFIX = "yt:"

    fun of(item: BrowseItem): InfinityCategory = InfinityCategory(idOf(item.id, item.params), item.title, item.id, item.params)

    fun isCategory(id: String): Boolean = id.startsWith(PREFIX)

    /**
     * "yt:" and the 64-bit FNV-1a of the browse id and params, in 16 hex digits: the same on every
     * platform, and free of the separators the saved picks, weights and reasons use.
     */
    internal fun idOf(
        browseId: String,
        params: String?,
    ): String {
        var hash = 0xcbf29ce484222325UL
        for (b in "$browseId\u0000${params.orEmpty()}".encodeToByteArray()) {
            hash = hash xor b.toUByte().toULong()
            hash *= 0x100000001b3UL
        }
        return PREFIX + hash.toString(16).padStart(16, '0')
    }
}

/**
 * What a seeded Infinity Mix starts from: a song, an artist's popular songs, a playlist's or album's
 * songs, a typed mood phrase, or a YouTube category. Its new picks lead with songs from the seed's
 * radios, and the mix says so ("From [title]").
 */
class InfinitySeed internal constructor(
    val kind: Kind,
    val title: String,
    internal val start: SongItem?,
    internal val songs: List<SongItem>,
    internal val query: String?,
    internal val category: InfinityCategory?,
) {
    enum class Kind { SONG, ARTIST, PLAYLIST, ALBUM, PHRASE, CATEGORY }

    companion object {
        private const val MAX_SONGS = 8

        fun song(s: SongItem): InfinitySeed = InfinitySeed(Kind.SONG, s.title, s, listOf(s), null, null)

        fun artist(
            name: String,
            popular: List<SongItem>,
        ): InfinitySeed = InfinitySeed(Kind.ARTIST, name, popular.firstOrNull(), popular.take(MAX_SONGS), null, null)

        fun playlist(
            title: String,
            songs: List<SongItem>,
        ): InfinitySeed = InfinitySeed(Kind.PLAYLIST, title, songs.firstOrNull(), songs.take(MAX_SONGS), null, null)

        fun album(
            title: String,
            songs: List<SongItem>,
        ): InfinitySeed = InfinitySeed(Kind.ALBUM, title, songs.firstOrNull(), songs.take(MAX_SONGS), null, null)

        fun phrase(text: String): InfinitySeed = text.trim().let { InfinitySeed(Kind.PHRASE, it, null, emptyList(), it, null) }

        fun category(c: InfinityCategory): InfinitySeed = InfinitySeed(Kind.CATEGORY, c.title, null, emptyList(), null, c)
    }
}

/** What the mix shows of its seed: "From [title]". */
data class InfinitySeedLabel(
    val kind: InfinitySeed.Kind,
    val title: String,
)

/** The listener's thumbs on songs, by id. */
internal interface SongVotes {
    val liked: Set<String>

    fun isDisliked(id: String): Boolean
}

/** [SongVotes] from upstream's like and dislike state. */
internal object UpstreamSongVotes : SongVotes {
    override val liked: Set<String> get() = SongLikeState.likedSongIds.value

    override fun isDisliked(id: String): Boolean = SongLikeState.isDisliked(id)
}

/** Share of Infinity songs that are favourites at dial [position] (0 familiar .. 1 all new). */
fun infinityFamiliarShare(position: Double): Double = 0.85 - 0.75 * position.coerceIn(0.0, 1.0)

/** A genre or mood the listener can put into the Infinity Mix. The UI owns the display names. */
class InfinityGenre(val id: String, internal val query: String, val mood: Boolean = false)

/** Everything the Infinity Mix can be built from. Ids are stable: they are saved. */
object InfinityGenres {
    val all: List<InfinityGenre> = listOf(
        InfinityGenre("pop", "pop hits"),
        InfinityGenre("hiphop", "hip hop hits"),
        InfinityGenre("rnb", "r&b hits"),
        InfinityGenre("rock", "rock anthems"),
        InfinityGenre("indie", "indie hits"),
        InfinityGenre("alternative", "alternative rock hits"),
        InfinityGenre("electronic", "electronic music hits"),
        InfinityGenre("house", "house music"),
        InfinityGenre("techno", "techno"),
        InfinityGenre("dance", "dance pop hits"),
        InfinityGenre("lofi", "lofi hip hop beats"),
        InfinityGenre("jazz", "jazz classics"),
        InfinityGenre("soul", "soul classics"),
        InfinityGenre("funk", "funk classics"),
        InfinityGenre("classical", "classical music essentials"),
        InfinityGenre("country", "country hits"),
        InfinityGenre("latin", "latin hits"),
        InfinityGenre("reggaeton", "reggaeton hits"),
        InfinityGenre("afrobeats", "afrobeats hits"),
        InfinityGenre("kpop", "k-pop hits"),
        InfinityGenre("metal", "metal anthems"),
        InfinityGenre("punk", "punk rock"),
        InfinityGenre("folk", "indie folk"),
        InfinityGenre("blues", "blues classics"),
        InfinityGenre("reggae", "reggae classics"),
        InfinityGenre("ambient", "ambient music"),
        InfinityGenre("bollywood", "bollywood hits"),
        InfinityGenre("punjabi", "punjabi hits"),
        InfinityGenre("chill", "chill vibes songs", mood = true),
        InfinityGenre("focus", "focus instrumental music", mood = true),
        InfinityGenre("workout", "workout songs", mood = true),
        InfinityGenre("party", "party anthems", mood = true),
        InfinityGenre("sleep", "sleep calm music", mood = true),
        InfinityGenre("romance", "love songs", mood = true),
        InfinityGenre("sad", "sad songs", mood = true),
        InfinityGenre("feelgood", "feel good songs", mood = true),
        InfinityGenre("throwback", "2000s hits", mood = true),
        InfinityGenre("roadtrip", "road trip songs", mood = true),
    )

    private val byId = all.associateBy { it.id }

    operator fun get(id: String): InfinityGenre? = byId[id]
}

/** Why the Infinity Mix picked a song: shown under the title, so the listener sees the dial work. */
sealed interface InfinityWhy {
    /** One of your favourites (liked, replayed or finished often). */
    data object Familiar : InfinityWhy

    /** New to you, from a genre or mood you picked. */
    data class Genre(val id: String) : InfinityWhy

    /**
     * New to you, because you liked [title] ([liked]) or kept it playing for a minute without a
     * like, while the mix played.
     */
    data class MoreLike(val title: String, val liked: Boolean = true) : InfinityWhy

    /** New to you, from your listening taste (no genre picked). */
    data object ForYou : InfinityWhy

    /** From the seed the mix started from ([title]); [start] is the seed song itself, which opens the mix. */
    data class Seed(val title: String, val start: Boolean = false) : InfinityWhy
}

/**
 * How the last batch the mix built came out against the dial's aim: [target] is the share of
 * favourites asked for (0..1), [familiar] of the [total] songs were favourites, and
 * [favouritesAvailable] favourites could be picked when it was built. Fewer favourites than the
 * target needs means the rest were new music.
 */
data class InfinityBlend(
    val target: Double,
    val familiar: Int,
    val total: Int,
    val favouritesAvailable: Int,
)

/** Songs the mix picked but has not queued yet ([InfinityMix.draft]), with what [InfinityMix.commit] needs to own them. */
class InfinityDraft internal constructor(
    internal val gen: Long,
    val songs: List<SongItem>,
    internal val why: Map<String, InfinityWhy>,
    internal val tags: List<Pair<String, String>>,
    internal val familiarShare: Double,
    internal val favouritesAvailable: Int,
    internal val dial: Double,
    internal val opening: Boolean,
) {
    /** This draft with only [left] of its songs. */
    internal fun only(left: List<SongItem>): InfinityDraft {
        val ids = left.mapTo(HashSet()) { it.id }
        return InfinityDraft(gen, left, why.filterKeys { it in ids }, tags.filter { it.first in ids }, familiarShare, favouritesAvailable, dial, opening)
    }
}

/** What the Infinity sheet shows: the picks, how each has been tuned, and how much feedback we have. */
data class InfinityState(
    val genres: List<String> = emptyList(),
    val weights: Map<String, Double> = emptyMap(),
    val likes: Int = 0,
    val passes: Int = 0,
    val why: Map<String, InfinityWhy> = emptyMap(),
    /** True once the listener has saved picks (even none), so the sheet stops opening on Play. */
    val configured: Boolean = false,
    /** The last batch's blend against the dial's aim; null until a batch is built. */
    val blend: InfinityBlend? = null,
    /** What the playing mix was started from; null for a mix of the whole taste. */
    val seed: InfinitySeedLabel? = null,
    /** YouTube's titles of the picked categories ([InfinityCategories]), by id. */
    val genreTitles: Map<String, String> = emptyMap(),
)

/**
 * The Infinity Mix: an endless queue that blends the listener's favourites with new music from the
 * genres and moods they picked. The discovery dial sets the blend (Familiar is mostly favourites,
 * New is mostly new), likes pull more of a genre and songs like the liked one, and passes ("less
 * like this", quick skips) push a genre down. Picks and tuning are saved, so the mix keeps learning.
 */
class InfinityMix internal constructor(
    private val store: SqlitePlayEventStore,
    private val taste: TasteEngine,
    private val cache: SongCache,
    private val observer: PlayerObserver,
    private val source: InfinitySource = YouTubeInfinitySource(),
    private val random: Random = Random.Default,
    private val votes: SongVotes = UpstreamSongVotes,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()
    private val _state = infinityStateFlow
    val state: StateFlow<InfinityState> = _state.asStateFlow()

    /** New candidates per genre id, best first. */
    private val pools = HashMap<String, ArrayDeque<SongItem>>()
    /** Songs liked, or new picks kept on for a minute, while the mix played: each seeds a radio of songs like it. */
    private val likedSeeds = ArrayDeque<LikeSeed>()
    private val moreLike = ArrayDeque<Pair<SongItem, InfinityWhy>>()

    /**
     * A seed remembers whether it was liked, only kept on, or merely what the mix opened with
     * ([starter]), so its picks never claim something the listener did not do.
     */
    private class LikeSeed(val song: SongItem, val liked: Boolean, val starter: Boolean = false)

    /** "For you" picks from the taste engine, each with the queue item that says which generator proposed it. */
    private var forYou = ArrayDeque<Pair<SongItem, QueueItem>>()

    // Queue items of the "for you" songs picked in the current batch, for their play attribution.
    private val forYouPicked = HashMap<String, QueueItem>()

    /** How each pooled genre and "more like" song was ordered, by [servedKey]; only songs still in a pool. */
    private val servedBy = HashMap<String, Served>()

    // How the genre and "more like" songs picked in the current batch were ordered, for their play attribution.
    private val discoveryPicked = HashMap<String, Served>()

    /** Everything served this session, so nothing repeats, an upload twin included. */
    private val served = Taken()

    /** Artists passed in this session, each with the passes that hold it out. */
    private val passedArtists = HashMap<ArtistKey, ArtistHold>()

    /** An artist's passes: it comes back, with the candidates they took out, when the last one is undone. */
    private class ArtistHold {
        var passes = 0
        // The candidates taken out of each genre pool and the "more like" queue, and how each was ordered (by [servedKey]).
        val purged = HashMap<String, MutableList<SongItem>>()
        val purgedMoreLike = ArrayList<Pair<SongItem, InfinityWhy>>()
        val served = HashMap<String, Served>()
    }

    /** What a pass changed, so its Undo can take it back; [artist] is the artist it holds out. */
    private class PassRecord(
        val genreId: String?,
        val weightBefore: Double,
        val weightAfter: Double,
        val artist: ArtistKey?,
        val seed: LikeSeed?,
    )

    // This session's passes, by song id.
    private val passUndo = HashMap<String, PassRecord>()

    // One song per recording across uploads ("X - Topic" twins); version variants (live, remix) stay apart.
    private val songKeys = SongKeys()
    private var restored = false

    // The queue occurrence the mix began at its last start (-1: not started in this run).
    private var mixGen = -1L
    // Genre stock-ups allowed in the current batch, so the first songs are not held up by every genre at once.
    private var fillBudget = 0

    // The reasons saved with the last run's mix; they reach the state only when [resume] picks that mix up.
    private var savedWhy: Map<String, InfinityWhy> = emptyMap()

    // The opening songs' blend, held until the batch after them reports the blend over both.
    private var openingBlend: InfinityBlend? = null

    /** YouTube categories the listener picked, by id; their songs stock the pools of those ids. */
    private val categories = HashMap<String, InfinityCategory>()

    // The seed the playing mix started from; its songs live in pools[SEED_POOL].
    private var activeSeed: InfinitySeed? = null
    // New seed picks still owed before the mix blends in the rest.
    private var seedLead = 0
    // Seed stock-ups allowed in the current batch.
    private var seedFills = 0
    // Artists of the seed and its picks: a seeded mix's favourites come only from them. Null without a seed.
    // Copy-on-write, so [favouriteCount] can read it without the lock.
    @Volatile
    private var seedArtists: Set<ArtistKey>? = null

    // The seed saved with the last run's mix; it comes back only when [resume] picks that mix up.
    private var savedSeed: String? = null

    suspend fun restore() = mutex.withLock { restoreLocked() }

    /** Reads the saved picks and tuning again, after Turtle's data was restored from a backup. */
    internal suspend fun reload() {
        mutex.withLock {
            restored = false
            restoreLocked()
            // The seed's pool too, as [setGenres] keeps it: a restore during a seeded mix keeps its stock.
            pools.keys.retainAll(_state.value.genres.toSet() + SEED_POOL)
        }
    }

    private suspend fun restoreLocked() {
        if (restored) return
        // Restored only once every read succeeds: until then the tuning is not saved over what is stored.
        val (savedGenres, savedWeights, savedLikes, savedPasses, savedCategories) = try {
            listOf(PREF_GENRES, PREF_WEIGHTS, PREF_LIKES, PREF_PASSES, PREF_CATEGORIES).map { store.pref(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not read saved tuning; will retry", e)
            return
        }
        // Best effort, but read before [restored] is set: a cancelled caller leaves the restore to the next one.
        val whyText = orNull { store.pref(PREF_WHY) }
        val seedText = orNull { store.pref(PREF_SEED) }
        restored = true
        categories.clear()
        decodeCategories(savedCategories).forEach { categories[it.id] = it }
        val genres = savedGenres
            ?.split(',')?.map { it.trim() }?.filter { InfinityGenres[it] != null || it in categories }.orEmpty()
        val weights = savedWeights
            ?.split(';')?.mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { (k, v) -> v.toDoubleOrNull()?.let { k to it } } }
            ?.toMap().orEmpty()
        val likes = savedLikes?.toIntOrNull() ?: 0
        val passes = savedPasses?.toIntOrNull() ?: 0
        savedWhy = decodeWhy(whyText)
        savedSeed = seedText
        _state.value =
            _state.value.copy(
                genres = genres,
                weights = weights,
                likes = likes,
                passes = passes,
                configured = savedGenres != null && savedGenres != UNSET,
                genreTitles = titlesOf(genres),
            )
    }

    /**
     * Saves the listener's picks: Turtle's fixed genres and moods, and YouTube categories, which
     * [picked] describes (or an earlier pick did). Pools for genres they dropped are let go.
     */
    suspend fun setGenres(
        ids: List<String>,
        picked: List<InfinityCategory> = emptyList(),
    ) = mutex.withLock {
        restoreLocked()
        picked.forEach { categories[it.id] = it }
        val clean = ids.distinct().filter { InfinityGenres[it] != null || it in categories }
        pools.keys.retainAll(clean.toSet() + SEED_POOL)
        _state.value = _state.value.copy(genres = clean, configured = true, genreTitles = titlesOf(clean))
        runCatching {
            store.setPref(PREF_GENRES, clean.joinToString(","))
            store.setPref(PREF_CATEGORIES, encodeCategories(clean.mapNotNull { categories[it] }))
        }.onFailure { TurtleLog.error("infinity: could not save genres", it) }
    }

    /** The titles of the YouTube categories among [ids]. */
    private fun titlesOf(ids: List<String>): Map<String, String> = ids.mapNotNull { id -> categories[id]?.let { id to it.title } }.toMap()

    /** [PREF_CATEGORIES]'s format: one `id<TAB>title<TAB>browseId<TAB>params` line per picked category. */
    private fun encodeCategories(list: List<InfinityCategory>): String =
        list.joinToString("\n") { c -> listOf(c.id, c.title, c.browseId, c.params.orEmpty()).joinToString("\t") { it.flat() } }

    private fun decodeCategories(saved: String?): List<InfinityCategory> {
        if (saved.isNullOrEmpty()) return emptyList()
        return saved.split('\n').mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 4 || !InfinityCategories.isCategory(p[0]) || p[2].isEmpty()) return@mapNotNull null
            InfinityCategory(p[0], p[1], p[2], p[3].ifEmpty { null })
        }
    }

    /** One field of a saved line: no tabs or newlines. */
    private fun String.flat(): String = replace('\t', ' ').replace('\n', ' ')

    /** [block]'s value, null when it fails; a cancelled caller stays cancelled rather than reading as a failure. */
    private inline fun <T> orNull(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    /**
     * Opens a fresh mix: forgets what this session served, begins a new queue occurrence (the last
     * queue's tags and the engine's short-term session end here), then picks up to [OPENING] songs to
     * play at once. They are local favourites when there are any, so no network call holds up the
     * first sound; without any, a networked pick. The caller then asks [next] for the rest of the
     * first [INFINITY_FIRST_BATCH], and that batch reports the blend over both.
     */
    suspend fun start(seed: InfinitySeed? = null): List<SongItem> = mutex.withLock {
        restoreLocked()
        val before = Session()
        var started = false
        try {
            served.clear()
            passedArtists.clear()
            passUndo.clear()
            forYou.clear()
            openingBlend = null
            // The last mix's blend is not this one's: no blend line until this mix's rest reports one.
            _state.value = _state.value.copy(blend = null)
            seedLocked(seed)
            // A seed song opens the mix from the local pass; a phrase or category seed stocks it over the network.
            val opening =
                draftLocked(OPENING, emptySet(), local = true, opening = true).takeIf { it.songs.isNotEmpty() }
                    ?: draftLocked(OPENING, emptySet(), opening = true)
            // The new occurrence begins only once there is something to play: until then the queue
            // playing, maybe this mix itself, keeps its tags, reasons and session.
            if (opening.songs.isEmpty()) return@withLock emptyList()
            mixGen = observer.beginOccurrence()
            started = true
            commitLocked(opening)
            opening.songs
        } finally {
            // Nothing to open with, or cancelled: the mix that may still be playing goes on as it was.
            if (!started) withContext(NonCancellable) { before.restoreLocked() }
        }
    }

    /**
     * A mix opened with [songs] from elsewhere (Home's, when [start] had nothing to go on): a new
     * occurrence, whose next batches follow the first of those songs until there is listening to follow.
     */
    suspend fun openWith(songs: List<SongItem>) = mutex.withLock {
        restoreLocked()
        served.clear()
        passedArtists.clear()
        passUndo.clear()
        forYou.clear()
        openingBlend = null
        _state.value = _state.value.copy(blend = null)
        mixGen = observer.beginOccurrence()
        seedLocked(null)
        cache.putAll(songs)
        for (song in songs.take(STARTER_SEEDS)) if (likedSeeds.none { it.song.id == song.id }) likedSeeds.addLast(LikeSeed(song, liked = false, starter = true))
        while (likedSeeds.size > 6) likedSeeds.removeFirst()
        TurtleLog.info("infinity: opened with ${songs.size} songs from Home")
    }

    /** What [start] replaces, so a start that finds nothing can put it back. */
    private inner class Session {
        private val servedBefore = Taken().apply { addAll(served) }
        private val passedBefore = HashMap(passedArtists)
        private val undoBefore = HashMap(passUndo)
        private val forYouBefore = ArrayDeque(forYou)
        private val openingBefore = openingBlend
        private val blendBefore = _state.value.blend
        private val seedBefore = activeSeed
        private val labelBefore = _state.value.seed
        private val leadBefore = seedLead
        private val artistsBefore = seedArtists
        private val poolBefore = pools[SEED_POOL]?.let { ArrayDeque(it) }
        private val savedBefore = savedSeed

        suspend fun restoreLocked() {
            served.clear()
            served.addAll(servedBefore)
            passedArtists.clear()
            passedArtists.putAll(passedBefore)
            passUndo.clear()
            passUndo.putAll(undoBefore)
            forYou = forYouBefore
            openingBlend = openingBefore
            activeSeed = seedBefore
            seedLead = leadBefore
            seedArtists = artistsBefore
            if (poolBefore == null) pools.remove(SEED_POOL) else pools[SEED_POOL] = poolBefore
            savedSeed = savedBefore
            _state.value = _state.value.copy(blend = blendBefore, seed = labelBefore)
            runCatching { store.setPref(PREF_SEED, savedBefore.orEmpty()) }.onFailure { TurtleLog.error("infinity: could not put the seed back", it) }
        }
    }

    /**
     * Sets the mix's seed ([seed] null: none). A seed's new picks lead the first batch and its start
     * song opens the mix. The seed is saved, so a resumed mix can follow it.
     */
    private suspend fun seedLocked(seed: InfinitySeed?) {
        activeSeed = seed
        seedLead = if (seed != null) INFINITY_FIRST_BATCH / 2 else 0
        pools.remove(SEED_POOL)
        seedArtists = seed?.let { s -> (s.songs + listOfNotNull(s.start)).mapNotNullTo(HashSet()) { artistOf(it) } }
        if (seed != null) {
            cache.putAll(seed.songs + listOfNotNull(seed.start))
            seed.start?.let { s ->
                pools[SEED_POOL] = ArrayDeque(listOf(s))
                noteServed(SEED_POOL, s, Served.DIRECT, earlier = false)
            }
        }
        _state.value = _state.value.copy(seed = seed?.let { InfinitySeedLabel(it.kind, it.title) })
        savedSeed = seed?.let(::encodeSeed)
        runCatching { store.setPref(PREF_SEED, savedSeed.orEmpty()) }.onFailure { TurtleLog.error("infinity: could not save the seed", it) }
        if (seed != null) TurtleLog.info("infinity: seeded from a ${seed.kind.name.lowercase()}")
    }

    /** Back to the whole taste: the playing mix stops following its seed. Shell re-steers after it. */
    suspend fun dropSeed() = mutex.withLock {
        restoreLocked()
        seedLocked(null)
    }

    /** [PREF_SEED]'s format: `kind<TAB>title<TAB>query<TAB>browseId<TAB>params<TAB>comma-separated song ids`. */
    private fun encodeSeed(seed: InfinitySeed): String =
        listOf(
            seed.kind.name,
            seed.title,
            seed.query.orEmpty(),
            seed.category?.browseId.orEmpty(),
            seed.category?.params.orEmpty(),
            seed.songs.joinToString(",") { it.id },
        ).joinToString("\t") { it.flat() }

    /** Reads [encodeSeed] back; null when nothing is left to stock from (its songs are no longer cached). */
    private suspend fun decodeSeed(saved: String?): InfinitySeed? {
        val p = saved?.takeIf { it.isNotEmpty() }?.split('\t')?.takeIf { it.size == 6 } ?: return null
        val kind = InfinitySeed.Kind.entries.firstOrNull { it.name == p[0] } ?: return null
        val title = p[1]
        val query = p[2].ifEmpty { null }
        val category =
            p[3].ifEmpty { null }?.let { browseId ->
                val params = p[4].ifEmpty { null }
                InfinityCategory(InfinityCategories.idOf(browseId, params), title, browseId, params)
            }
        val songs = p[5].split(',').filter { it.isNotEmpty() }.mapNotNull { cache.get(it) }
        if (songs.isEmpty() && query == null && category == null) return null
        return InfinitySeed(kind, title, null, songs, query, category)
    }

    /**
     * Picks up a mix the player restored after a relaunch: [queueIds] is the restored queue and
     * [currentIndex] the song it is on. The queue's mix songs count as served and the upcoming ones are
     * tagged with their saved reasons, so likes, passes, refills and re-steers work on it again. False
     * when a mix already started in this run, or when too little of the queue is the saved mix (a
     * playlist that merely holds one of its songs).
     */
    suspend fun resume(
        queueIds: List<String>,
        currentIndex: Int,
    ): Boolean = mutex.withLock {
        restoreLocked()
        if (mixGen >= 0) return@withLock false
        val why = savedWhy.filterKeys { it in queueIds }
        val distinct = queueIds.toSet().size
        if (why.isEmpty() || why.size * 2 < distinct) return@withLock false
        served.clear()
        passedArtists.clear()
        passUndo.clear()
        forYou.clear()
        for (id in queueIds) if (id in why) served.add(id, cache.get(id))
        // Mid-song: a queue the listener then starts outside Turtle still begins another occurrence.
        mixGen = observer.beginOccurrenceMidSong()
        // The playing song started before this, so it stays untagged; its thumbs go through served and live().
        val upcoming = queueIds.drop((currentIndex + 1).coerceAtLeast(0)).distinct().filter { it in why }.takeLast(MAX_WHY)
        observer.tagAll(upcoming.map { id -> id to SurfaceTag.format(originOf(why.getValue(id), null, null)) }, mixGen)
        val merged = LinkedHashMap(_state.value.why).apply { putAll(why) }
        while (merged.size > MAX_WHY) merged.remove(merged.keys.first())
        _state.value = _state.value.copy(why = merged)
        // The seed comes back only when it can still stock the mix: a label never claims a seed the mix cannot follow.
        val seed = decodeSeed(savedSeed)
        if (seed == null && !savedSeed.isNullOrEmpty()) TurtleLog.info("infinity: the saved seed can no longer stock the mix")
        seedLocked(seed)
        // Its lead was played before the relaunch.
        seedLead = 0
        TurtleLog.info("infinity: resumed after relaunch (${why.size} mix songs queued)")
        true
    }

    /**
     * Undoes a [resume] whose queue the listener replaced while it ran (Shell could not take the queue
     * back): the queue playing now begins its own occurrence, unless something already began one.
     */
    suspend fun abandonResume() = mutex.withLock {
        if (!live()) return@withLock
        observer.beginOccurrenceMidSong()
        mixGen = -1
        TurtleLog.info("infinity: resume abandoned, the queue was replaced")
    }

    /** True while the mix's own queue occurrence is the listener's current one. */
    private fun live(): Boolean = mixGen >= 0 && observer.occurrence() == mixGen

    /** The next [count] songs, skipping anything already [queued]: a [draft] committed at once. */
    suspend fun next(count: Int, queued: Set<String>): List<SongItem> = mutex.withLock {
        restoreLocked()
        draftLocked(count, queued).also { commitLocked(it) }.songs
    }

    /**
     * The next [count] songs, skipping anything already [queued], without counting them as served,
     * tagging them or saving anything: [commit] does that once they are about to be queued, so a
     * batch that is thrown away leaves no trace.
     */
    suspend fun draft(count: Int, queued: Set<String>, skipArtists: Set<String> = emptySet()): InfinityDraft = mutex.withLock {
        restoreLocked()
        draftLocked(count, queued, skipArtists = skipArtists)
    }

    /**
     * The songs of [draft] to queue now, counted as the mix's own and tagged with their reasons. Songs
     * the listener ruled out since are left out. Empty when the mix it was built for is over.
     */
    suspend fun commit(draft: InfinityDraft): List<SongItem> = mutex.withLock {
        if (draft.gen != mixGen) return@withLock emptyList()
        val ruled = taste.controls
        val excluded = Exclusions(ruled, ruledSongs(ruled, orNull { taste.profile() }))
        val left = draft.songs.filter { it !in excluded && it !in served }
        if (left.isNotEmpty()) commitLocked(if (left.size == draft.songs.size) draft else draft.only(left))
        left
    }

    /**
     * The player did not take these songs after a [commit]: they stop counting as the mix's own, so a
     * copy the listener adds later is theirs, and they may be picked again.
     */
    suspend fun retract(draft: InfinityDraft, ids: Set<String>) = mutex.withLock {
        if (draft.gen != mixGen || ids.isEmpty()) return@withLock
        draft.songs.filter { it.id in ids }.forEach(served::remove)
        _state.value = _state.value.copy(why = _state.value.why - ids)
        runCatching { store.setPref(PREF_WHY, encodeWhy(_state.value.why)) }.onFailure { TurtleLog.error("infinity: could not save reasons", it) }
        TurtleLog.info("infinity: ${ids.size} songs never reached the queue")
    }

    /**
     * A like (true) or a pass (false) on a song. Tunes its genre and seeds "more like this", but only
     * for one of the mix's own picks: the playing song's [origin] when it is an Infinity play,
     * otherwise a song this mix served while it is still the listener's queue. Any other song (one
     * the mix once served, played again from elsewhere) tunes nothing.
     */
    suspend fun feedback(
        song: SongItem,
        liked: Boolean,
        origin: PlayOrigin? = null,
    ) = mutex.withLock {
        restoreLocked()
        val why =
            when {
                origin != null && origin.place == PlayPlace.INFINITY -> whyOf(origin.row)
                origin == null && song.id in served.ids && live() -> _state.value.why[song.id]
                else -> null
            } ?: run {
                // This tap tuned nothing: its Undo must not take back an earlier pass on the song.
                if (!liked) passUndo.remove(song.id)
                return@withLock
            }
        val s = _state.value
        val weights = s.weights.toMutableMap()
        val before = (why as? InfinityWhy.Genre)?.let { weights[it.id] ?: 1.0 }
        if (why is InfinityWhy.Genre) {
            val w = weights[why.id] ?: 1.0
            weights[why.id] = if (liked) (w + LIKE_STEP).coerceAtMost(MAX_WEIGHT) else (w * PASS_FACTOR).coerceAtLeast(MIN_WEIGHT)
        }
        if (liked) {
            // A like upgrades a song that was only kept on.
            likedSeeds.removeAll { it.song.id == song.id }
            likedSeeds.addLast(LikeSeed(song, liked = true))
            while (likedSeeds.size > 6) likedSeeds.removeFirst()
        } else {
            // A passed song builds nothing more, and that artist's other queued candidates go for this session.
            val seed = likedSeeds.firstOrNull { it.song.id == song.id }
            likedSeeds.removeAll { it.song.id == song.id }
            val artist = artistOf(song)
            if (artist != null) {
                val hold = passedArtists.getOrPut(artist) { ArtistHold() }
                hold.passes++
                pools.forEach { (id, pool) ->
                    val out = pool.filter { artistOf(it) == artist }
                    if (out.isNotEmpty()) {
                        hold.purged.getOrPut(id) { ArrayList() } += out
                        out.forEach { keepServed(hold, servedKey(id, it.id)) }
                        pool.removeAll { artistOf(it) == artist }
                    }
                }
                val out = moreLike.filter { artistOf(it.first) == artist }
                hold.purgedMoreLike += out
                out.forEach { keepServed(hold, servedKey(MORE_LIKE_POOL, it.first.id)) }
                moreLike.removeAll { artistOf(it.first) == artist }
            }
            val genreId = (why as? InfinityWhy.Genre)?.id
            val record = PassRecord(genreId, before ?: 1.0, genreId?.let { weights[it] } ?: 1.0, artist, seed)
            // A repeat pass on the song replaces its record, and that record's hold on the artist.
            passUndo.put(song.id, record)?.artist?.let { a -> passedArtists[a]?.let { it.passes -= 1 } }
        }
        _state.value = s.copy(weights = weights, likes = s.likes + if (liked) 1 else 0, passes = s.passes + if (liked) 0 else 1)
        saveTuningLocked()
    }

    /**
     * Takes back this session's last pass on [song] (its Undo): the genre's cut (scaled back, so plays
     * tuned since still count), the seed it dropped and the count. Its artist comes back only when no
     * other pass still holds it out, and then with every candidate those passes purged (at the back of
     * their pools, skipping any served since). A no-op when the pass tuned nothing.
     */
    suspend fun undoPass(song: SongItem) = mutex.withLock {
        val record = passUndo.remove(song.id) ?: return@withLock
        record.artist?.let { artist ->
            val hold = passedArtists[artist] ?: return@let
            hold.passes -= 1
            if (hold.passes > 0) return@let
            passedArtists -= artist
            hold.purged.forEach { (id, songs) ->
                val pool = pools.getOrPut(id) { ArrayDeque() }
                songs.filter { it.id !in served.ids && pool.none { p -> p.id == it.id } }.forEach {
                    pool.addLast(it)
                    putServedBack(hold, servedKey(id, it.id))
                }
            }
            hold.purgedMoreLike
                .filter { (s, _) -> s.id !in served.ids && moreLike.none { it.first.id == s.id } }
                .forEach {
                    moreLike.addLast(it)
                    putServedBack(hold, servedKey(MORE_LIKE_POOL, it.first.id))
                }
        }
        record.seed?.let { seed ->
            if (likedSeeds.none { it.song.id == seed.song.id }) likedSeeds.addLast(seed)
            while (likedSeeds.size > 6) likedSeeds.removeFirst()
        }
        val s = _state.value
        val weights = s.weights.toMutableMap()
        record.genreId?.let { id ->
            val w = weights[id] ?: record.weightAfter
            weights[id] = (w * record.weightBefore / record.weightAfter).coerceIn(MIN_WEIGHT, MAX_WEIGHT)
        }
        _state.value = s.copy(weights = weights, passes = (s.passes - 1).coerceAtLeast(0))
        saveTuningLocked()
    }

    /**
     * Finished and quick-skipped plays of mix songs gently tune their genre, without any tap. Only a
     * play the mix itself started counts, as its bound tag says: a mix song played again from a
     * playlist, replayed or stepped back to teaches the mix nothing (replays are neutral, as for the
     * exploration policy, which also drops a seek back to the start of a mostly heard pick).
     */
    suspend fun onPlayEvent(event: PlayEvent) {
        val id = event.track.youtubeId ?: return
        val origin = SurfaceTag.parse(event.surfaceDetail)?.takeIf { it.place == PlayPlace.INFINITY } ?: return
        if (event.source != EventSource.LOCAL || event.replayed || event.startReason == StartReason.USER_PREVIOUS) return
        val why = whyOf(origin.row) ?: return
        mutex.withLock {
            // A new song kept for a minute is a find: songs like it come next, without a tap.
            val kept = why != InfinityWhy.Familiar && !event.isQuickSkip && event.msPlayed >= KEEP_MS
            if (kept) cache.get(id)?.let { song ->
                if (likedSeeds.none { it.song.id == id }) likedSeeds.addLast(LikeSeed(song, liked = false))
                while (likedSeeds.size > 6) likedSeeds.removeFirst()
            }
            if (why !is InfinityWhy.Genre) return
            val w = _state.value.weights[why.id] ?: 1.0
            val next = when {
                event.isQuickSkip -> (w * SKIP_FACTOR).coerceAtLeast(MIN_WEIGHT)
                event.isFinished -> (w + FINISH_STEP).coerceAtMost(MAX_WEIGHT)
                kept -> (w + KEEP_STEP).coerceAtMost(MAX_WEIGHT)
                else -> return
            }
            _state.value = _state.value.copy(weights = _state.value.weights + (why.id to next))
            saveTuningLocked()
        }
    }

    /**
     * Start fresh: forgets the mix's tuning (genre weights, likes, passes, songs to build on) and
     * the picks, so the listener can rebuild it from scratch. Listening history is kept.
     */
    suspend fun startFresh() = mutex.withLock {
        pools.clear()
        likedSeeds.clear()
        moreLike.clear()
        forYou.clear()
        servedBy.clear()
        served.clear()
        passedArtists.clear()
        passUndo.clear()
        categories.clear()
        activeSeed = null
        seedLead = 0
        seedArtists = null
        _state.value = InfinityState()
        runCatching {
            store.setPref(PREF_GENRES, UNSET)
            for (k in listOf(PREF_WEIGHTS, PREF_LIKES, PREF_PASSES, PREF_WHY, PREF_CATEGORIES, PREF_SEED)) store.setPref(k, "")
        }.onFailure { TurtleLog.error("infinity: could not reset", it) }
        savedWhy = emptyMap()
        savedSeed = null
        restored = true
        TurtleLog.info("infinity: started fresh")
    }

    private suspend fun saveTuningLocked() {
        // Saved tuning not read yet: saving now would replace it with what this run learned alone.
        if (!restored) return
        val s = _state.value
        runCatching {
            store.setPref(PREF_WEIGHTS, s.weights.entries.joinToString(";") { "${it.key}=${(it.value * 1000).toLong() / 1000.0}" })
            store.setPref(PREF_LIKES, s.likes.toString())
            store.setPref(PREF_PASSES, s.passes.toString())
        }.onFailure { TurtleLog.error("infinity: could not save tuning", it) }
    }

    // ---- Building batches ----------------------------------------------------------------------

    /**
     * [local]: no network call (no genre stock-up, radio or "for you"), only favourites and genre pools
     * already stocked. [opening]: the mix's opening songs, whose blend waits for the batch after them.
     */
    private suspend fun draftLocked(
        count: Int,
        queued: Set<String>,
        local: Boolean = false,
        opening: Boolean = false,
        skipArtists: Set<String> = emptySet(),
    ): InfinityDraft {
        val picks = ArrayList<SongItem>(count)
        val why = LinkedHashMap<String, InfinityWhy>()
        val taken =
            Taken().apply {
                for (id in queued) add(id, cache.get(id))
                addAll(served)
            }
        val dial = discoveryDialState.value.coerceIn(0.0, 1.0)
        // Familiar 85% of songs at "Familiar", about half at the centre, 10% at "All new".
        val familiarShare = infinityFamiliarShare(dial)
        // The one "not interested" list (Turtle's own and upstream's block list), read once per batch.
        val profile = orNull { taste.profile() }
        val ruled = taste.controls
        val batch = Batch(taken, Exclusions(ruled, ruledSongs(ruled, profile), skipArtists = skipArtists), profile)
        val familiar = familiarCandidates(batch).toCollection(ArrayDeque())
        val favouritesAvailable = familiar.size
        fillBudget = if (local) 0 else FILLS_PER_BATCH
        seedFills = if (local) 0 else SEED_FILLS_PER_BATCH
        forYouPicked.clear()
        discoveryPicked.clear()
        var acc = if (familiarShare >= 0.5) 0.5 else 0.0
        var attempts = 0
        withTimeoutOrNull(BATCH_TIMEOUT_MS) {
            while (picks.size < count && attempts++ < count * 4) {
                acc += familiarShare
                val wantFamiliar = acc >= 1.0 - 1e-9
                if (wantFamiliar) acc -= 1.0
                // While a seed leads, every slot is a new pick from it.
                val leading = activeSeed != null && seedLead > 0
                val pick = if (wantFamiliar && !leading && familiar.isNotEmpty()) {
                    takeSpaced(familiar, batch)?.let { it to InfinityWhy.Familiar }
                } else {
                    discoveryPick(batch, local)
                        ?: takeSpaced(familiar, batch)?.let { it to InfinityWhy.Familiar }
                } ?: continue
                val (song, reason) = pick
                picks += song
                why[song.id] = reason
                taken.add(song)
                artistOf(song)?.let { batch.recentArtists.addLast(it) }
                if (batch.recentArtists.size > ARTIST_SPACING) batch.recentArtists.removeFirst()
            }
        }
        pruneServedBy()
        val tags = why.map { (id, reason) -> id to SurfaceTag.format(originOf(reason, forYouPicked[id], discoveryPicked[id])) }
        return InfinityDraft(mixGen, picks, why, tags, familiarShare, favouritesAvailable, dial, opening)
    }

    /** Counts [draft]'s songs as served, tags them and reports and saves their reasons. */
    private suspend fun commitLocked(draft: InfinityDraft) {
        val picks = draft.songs
        val why = draft.why
        val opening = draft.opening
        val familiarShare = draft.familiarShare
        val favouritesAvailable = draft.favouritesAvailable
        for (song in picks) served.add(song)
        // For the mix's own occurrence only: a refill after the listener left the mix is not tagged.
        observer.tagAll(draft.tags, mixGen)
        val merged = LinkedHashMap(_state.value.why).apply { putAll(why) }
        while (merged.size > MAX_WHY) merged.remove(merged.keys.first())
        val familiarPicked = why.values.count { it == InfinityWhy.Familiar }
        val held = openingBlend
        // An empty batch (offline, nothing usable) keeps the last blend rather than report 0 of 0.
        // The opening songs are too few to show the dial's aim, so the batch after them reports both.
        val blend =
            when {
                picks.isEmpty() -> _state.value.blend
                opening -> {
                    openingBlend = InfinityBlend(familiarShare, familiarPicked, picks.size, favouritesAvailable)
                    _state.value.blend
                }
                held != null -> {
                    openingBlend = null
                    InfinityBlend(familiarShare, familiarPicked + held.familiar, picks.size + held.total, held.favouritesAvailable)
                }
                else -> InfinityBlend(familiarShare, familiarPicked, picks.size, favouritesAvailable)
            }
        _state.value = _state.value.copy(why = merged, blend = blend)
        // Saved so a mix the player restores after a relaunch keeps its reasons ([resume]).
        if (picks.isNotEmpty()) runCatching { store.setPref(PREF_WHY, encodeWhy(merged)) }.onFailure { TurtleLog.error("infinity: could not save reasons", it) }
        val marker = if (opening) " opening" else ""
        TurtleLog.info("infinity: ${picks.size} songs (${why.values.count { it == InfinityWhy.Familiar }} familiar, dial ${(draft.dial * 100).toInt()}%)$marker")
    }

    /**
     * Queue indices a re-steer drops so the new blend is heard within a song: after [currentIndex],
     * every song the mix did not serve (one the listener added, an upstream append) stays, and so do
     * the first [RESTEER_KEEP] mix songs; the later mix songs go. Exact upload ids only, so the
     * listener's own upload of a song the mix also served is kept. Nothing once the listener has
     * left the mix's queue occurrence.
     */
    suspend fun resteerRemovals(
        queueIds: List<String>,
        currentIndex: Int,
    ): Set<Int> = mutex.withLock {
        if (!live()) return@withLock emptySet()
        var kept = 0
        buildSet {
            for (i in (currentIndex + 1).coerceAtLeast(0) until queueIds.size) {
                if (queueIds[i] !in served.ids) continue
                if (kept < RESTEER_KEEP) kept++ else add(i)
            }
        }
    }

    /** The reason a tag's row names ([originOf]); "more like" only says it was not familiar. */
    private fun whyOf(row: String?): InfinityWhy? = when {
        row == null -> null
        row == "familiar" -> InfinityWhy.Familiar
        row == "foryou" -> InfinityWhy.ForYou
        row == "morelike" -> InfinityWhy.MoreLike("")
        row == "seed" -> InfinityWhy.Seed(activeSeed?.title.orEmpty())
        row.startsWith("genre:") -> InfinityWhy.Genre(row.removePrefix("genre:"))
        else -> null
    }

    /**
     * Where an Infinity pick came from; a "for you" pick carries the generator and slot of its [item],
     * a genre or "more like" pick how its pool was ordered ([how]).
     */
    private fun originOf(
        why: InfinityWhy,
        item: QueueItem?,
        how: Served?,
    ): PlayOrigin {
        val radio = PlayOrigin(PlayPlace.INFINITY, CandidateSource.UPSTREAM_RADIO, SlotKind.DISCOVERY, served = how)
        return when (why) {
            InfinityWhy.Familiar -> PlayOrigin(PlayPlace.INFINITY, CandidateSource.LIBRARY, SlotKind.FAMILIAR, "familiar")
            InfinityWhy.ForYou -> PlayOrigin(PlayPlace.INFINITY, item?.source, item?.slot, "foryou")
            is InfinityWhy.Genre -> radio.copy(row = "genre:${why.id}")
            is InfinityWhy.MoreLike -> radio.copy(row = "morelike")
            is InfinityWhy.Seed -> radio.copy(row = "seed")
        }
    }

    /** [PREF_WHY]'s format: one `id<TAB>reason` line per song, the reason as [decodeWhy] reads it. */
    private fun encodeWhy(why: Map<String, InfinityWhy>): String =
        why.entries.joinToString("\n") { (id, reason) ->
            val r =
                when (reason) {
                    InfinityWhy.Familiar -> "familiar"
                    InfinityWhy.ForYou -> "foryou"
                    is InfinityWhy.Genre -> "genre:${reason.id}"
                    // Liked and kept-on seeds apart, so a resumed mix never claims a like.
                    is InfinityWhy.MoreLike -> (if (reason.liked) "moreliked:" else "morekept:") + reason.title.replace('\t', ' ').replace('\n', ' ')
                    is InfinityWhy.Seed -> (if (reason.start) "seedstart:" else "seed:") + reason.title.flat()
                }
            "$id\t$r"
        }

    /** Reads [encodeWhy]'s lines back in order; a malformed line or a genre we no longer offer is skipped. */
    private fun decodeWhy(saved: String?): LinkedHashMap<String, InfinityWhy> {
        val out = LinkedHashMap<String, InfinityWhy>()
        if (saved.isNullOrEmpty()) return out
        for (line in saved.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val r = line.substring(tab + 1)
            out[line.substring(0, tab)] =
                when {
                    r == "familiar" -> InfinityWhy.Familiar
                    r == "foryou" -> InfinityWhy.ForYou
                    r.startsWith("genre:") -> r.removePrefix("genre:").takeIf { InfinityGenres[it] != null || it in categories }?.let { InfinityWhy.Genre(it) } ?: continue
                    r.startsWith("moreliked:") -> InfinityWhy.MoreLike(r.removePrefix("moreliked:"), liked = true)
                    r.startsWith("morekept:") -> InfinityWhy.MoreLike(r.removePrefix("morekept:"), liked = false)
                    // Saved before the flag: liked or only kept on, so no like is claimed.
                    r.startsWith("morelike:") -> InfinityWhy.MoreLike(r.removePrefix("morelike:"), liked = false)
                    r.startsWith("seedstart:") -> InfinityWhy.Seed(r.removePrefix("seedstart:"), start = true)
                    r.startsWith("seed:") -> InfinityWhy.Seed(r.removePrefix("seed:"))
                    else -> continue
                }
        }
        while (out.size > MAX_WHY) out.remove(out.keys.first())
        return out
    }

    /** [servedBy]'s key: a song can sit in two pools (two genres, or a genre and "more like") ordered differently. */
    private fun servedKey(
        pool: String,
        id: String,
    ) = "$pool/$id"

    /**
     * Notes how [song] entered [pool]. While the pool still holds an [earlier] copy, that copy is taken
     * first, so its entry stays; otherwise any entry is a leftover from a copy purged since and is replaced.
     */
    private fun noteServed(
        pool: String,
        song: SongItem,
        how: Served,
        earlier: Boolean,
    ) {
        val key = servedKey(pool, song.id)
        if (earlier) servedBy.getOrPut(key) { how } else servedBy[key] = how
    }

    /** Keeps how a candidate a pass purges was ordered, so its Undo restores the play attribution too. */
    private fun keepServed(
        hold: ArtistHold,
        key: String,
    ) {
        servedBy[key]?.let { hold.served[key] = it }
    }

    /** Puts a restored candidate's entry back in [servedBy], unless the pool holds another copy's. */
    private fun putServedBack(
        hold: ArtistHold,
        key: String,
    ) {
        hold.served[key]?.let { servedBy.getOrPut(key) { it } }
    }

    /** Moves a picked song's entry from [servedBy] to [discoveryPicked]. */
    private fun pickedFrom(
        pool: String,
        song: SongItem,
    ) {
        servedBy.remove(servedKey(pool, song.id))?.let { discoveryPicked[song.id] = it }
    }

    /** Drops [servedBy] entries of songs no longer in any pool (passed, ruled out, dropped genres), so it stays pool-sized. */
    private fun pruneServedBy() {
        val pooled = HashSet<String>()
        for ((g, pool) in pools) pool.forEach { pooled += servedKey(g, it.id) }
        moreLike.forEach { pooled += servedKey(MORE_LIKE_POOL, it.first.id) }
        servedBy.keys.retainAll(pooled)
    }

    /** Songs used up: by id and by recording, so an upload twin of a used song counts as used. */
    private inner class Taken {
        /** Exact upload ids, without the recording match of [contains]. */
        val ids = HashSet<String>()
        private val songs = HashSet<TrackKey>()

        fun add(song: SongItem) = add(song.id, song)

        /** [song] is [id]'s song when known; an id alone still stops that upload. */
        fun add(
            id: String,
            song: SongItem?,
        ) {
            ids += id
            if (song != null) songs += songOf(song)
        }

        fun addAll(other: Taken) {
            ids += other.ids
            songs += other.songs
        }

        fun remove(song: SongItem) {
            ids -= song.id
            songs -= songOf(song)
        }

        fun clear() {
            ids.clear()
            songs.clear()
        }

        operator fun contains(song: SongItem): Boolean = song.id in ids || songOf(song) in songs

        operator fun contains(id: String): Boolean = id in ids
    }

    /**
     * What the listener ruled out, read once per batch: dislikes, "not interested" songs and every
     * upload of them the profile or song cache knows or a response brings ([learn]), muted or blocked
     * artists ([ruled]), and artists passed in this session.
     */
    private inner class Exclusions(
        val ruled: UserControls,
        private val ruledSongs: MutableSet<TrackKey>,
        // The mix's own recording keys under its lock; a private set for a read outside it ([favouriteCount]).
        private val keys: SongKeys = songKeys,
        // Artists passed in this session; none for a read outside the lock, where that set may be changing.
        private val passed: Set<ArtistKey> = passedArtists.keys,
        private val skipArtists: Set<String> = emptySet(),
    ) {
        operator fun contains(song: SongItem): Boolean {
            if (skipArtists.isNotEmpty() && song.artists.any { it.id in skipArtists }) return true
            val meta = song.toTrackMeta()
            if (ruledByVote(song) || keys.of(meta) in ruledSongs) return true
            val artist = meta.artistKey.takeIf { meta.primaryArtist.isNotBlank() } ?: return false
            return artist in ruled.mutedArtists || artist in passed
        }

        /** Notes the recordings of [songs] ruled out by id, so another upload in the same response is caught too. */
        fun learn(songs: List<SongItem>) {
            for (song in songs) if (ruledByVote(song)) ruledSongs += keys.of(song.toTrackMeta())
        }

        private fun ruledByVote(song: SongItem) = votes.isDisliked(song.id) || TrackKey.youtube(song.id) in ruled.lessLikeThisTracks
    }

    /** One batch's view: what is used up, what is ruled out, the profile, and the artists just picked. */
    private inner class Batch(
        val taken: Taken,
        val excluded: Exclusions,
        val profile: TasteProfile?,
    ) {
        val recentArtists = ArrayDeque<ArtistKey>()

        /** Can be picked: neither used up nor ruled out. */
        fun usable(song: SongItem): Boolean = !song.isLive && song !in taken && song !in excluded

        /**
         * New music for the discovery slots: not something the listener already plays a lot, nor another
         * upload of a song they have heard (its plays are recorded under the upload they used).
         */
        fun fresh(song: SongItem): Boolean {
            val stats = profile?.track(TrackKey.youtube(song.id))
            return if (stats != null) stats.plays < 3 else profile?.hasHeard(song.toTrackMeta()) != true
        }

        /** Its artist did not just play. */
        fun spaced(song: SongItem): Boolean = artistOf(song).let { it == null || it !in recentArtists }
    }

    /** The recordings of [ruled]'s "not interested" songs, as far as the profile or the song cache knows them. */
    private suspend fun ruledSongs(
        ruled: UserControls,
        profile: TasteProfile?,
        keys: SongKeys = songKeys,
    ): MutableSet<TrackKey> =
        ruled.lessLikeThisTracks.mapNotNullTo(HashSet()) { key ->
            val meta = profile?.track(key)?.meta ?: if (key.scheme == TrackKey.YOUTUBE) cache.get(key.id)?.toTrackMeta() else null
            meta?.let(keys::of)
        }

    private fun songOf(song: SongItem): TrackKey = songKeys.of(song.toTrackMeta())

    /** The song's artist as the taste engine keys it; null for a song with no artist, which spaces and passes as no one. */
    private fun artistOf(song: SongItem): ArtistKey? = song.toTrackMeta().takeIf { it.primaryArtist.isNotBlank() }?.artistKey

    /** Takes the first usable candidate whose artist did not just play; null when none fits. Unusable ones are dropped. */
    private fun takeSpaced(
        pool: ArrayDeque<SongItem>,
        batch: Batch,
    ): SongItem? = takeSpaced(pool, batch) { it }

    private fun <T> takeSpaced(
        pool: ArrayDeque<T>,
        batch: Batch,
        songOf: (T) -> SongItem,
    ): T? {
        pool.removeAll { !batch.usable(songOf(it)) }
        val i = pool.indexOfFirst { batch.spaced(songOf(it)) }
        return when {
            i >= 0 -> pool.removeAt(i)
            else -> null
        }
    }

    /** The listener's favourites, best first with some shuffle so no two mixes open the same way. */
    private suspend fun familiarCandidates(batch: Batch): List<SongItem> {
        val only = seedArtists
        return favouriteScores(batch.profile, clock.nowMs(), batch.excluded.ruled)
            .entries
            .filter { it.key !in batch.taken && !votes.isDisliked(it.key) }
            // Draw each song's shuffle once: a key that changes between comparisons breaks the sort.
            .map { it.key to it.value * (0.6 + random.nextDouble() * 0.8) }
            .sortedByDescending { it.second }
            .take(FAMILIAR_POOL)
            .mapNotNull { cache.get(it.first) }
            .filter(batch::usable)
            // A seeded mix stays on its seed: only favourites by the seed's artists.
            .filter { only == null || artistOf(it) in only }
    }

    /**
     * Favourite song ids with their weight: profile songs with positive affinity not played in the
     * last few hours, plus liked songs. Shared by the batch and [favouriteCount], so both agree.
     * Songs of a taste cluster [controls] marks Less of this are left out; More of this weighs more.
     */
    private fun favouriteScores(
        profile: TasteProfile?,
        now: Long,
        controls: UserControls,
    ): Map<String, Double> {
        val steered = steeredTracks(profile, controls)
        val scored = HashMap<String, Double>()
        val more = HashSet<String>()
        profile?.tracks?.values?.forEach { t ->
            val id = t.meta.youtubeId ?: return@forEach
            if (t.lessLikeThis || t.affinity <= 0) return@forEach
            val steer = steered[t.meta.key] ?: steered[TrackKey.youtube(id)]
            if (steer == ClusterSteer.LESS) return@forEach
            if (steer == ClusterSteer.MORE) more += id
            // Not something from the last few hours: favourites should feel like a welcome return.
            if (now - t.lastPlayedMs < RECENT_GAP_MS) return@forEach
            scored[id] = t.affinity * (if (t.isLoved) 1.5 else 1.0)
        }
        for (id in votes.liked) {
            when (steered[TrackKey.youtube(id)]) {
                ClusterSteer.LESS -> continue
                ClusterSteer.MORE -> more += id
                else -> {}
            }
            scored[id] = (scored[id] ?: 0.0) + LIKED_BONUS
        }
        for (id in more) scored[id]?.let { scored[id] = it * CLUSTER_BOOST }
        return scored
    }

    /** Member tracks of the profile's clusters the listener steered, with the steer. */
    private fun steeredTracks(
        profile: TasteProfile?,
        controls: UserControls,
    ): Map<TrackKey, ClusterSteer> {
        if (profile == null || (controls.mutedClusters.isEmpty() && controls.boostedClusters.isEmpty())) return emptyMap()
        val steered = HashMap<TrackKey, ClusterSteer>()
        for (c in profile.clusters) {
            val steer = controls.steerOf(c.centroid)
            if (steer == ClusterSteer.NONE) continue
            // Less wins where clusters share a member.
            for (m in c.members) if (steered[m] != ClusterSteer.LESS) steered[m] = steer
        }
        return steered
    }

    /**
     * About how many favourites a new mix could pick from right now, for the dial's explanation: the
     * batch's own checks with nothing used up yet, capped as a batch caps its pool. It takes no lock
     * (a batch holds it across network calls) and draws no random numbers, so it never changes what
     * the next batch picks. An approximation: artist spacing can leave a batch with fewer.
     */
    suspend fun favouriteCount(): Int {
        val profile = orNull { taste.profile() }
        val ruled = taste.controls
        val keys = SongKeys()
        val excluded = Exclusions(ruled, ruledSongs(ruled, profile, keys), keys, emptySet())
        val only = seedArtists
        return favouriteScores(profile, clock.nowMs(), ruled)
            .keys
            .filter { !votes.isDisliked(it) }
            .mapNotNull { cache.get(it) }
            .count { !it.isLive && it !in excluded && (only == null || artistOf(it) in only) }
            .coerceAtMost(FAMILIAR_POOL)
    }

    /**
     * One new song: from a liked song's radio, a picked genre (by tuned weight), or your taste.
     * [local]: only from genre pools already stocked, since a radio or "for you" can reach the network.
     */
    private suspend fun discoveryPick(
        batch: Batch,
        local: Boolean = false,
    ): Pair<SongItem, InfinityWhy>? {
        val genres = _state.value.genres
        seedPick(batch, local)?.let { return it }
        val useMoreLike = !local && likedSeeds.isNotEmpty() && random.nextDouble() < MORE_LIKE_CHANCE
        if (useMoreLike) {
            moreLike.removeAll { !batch.usable(it.first) }
            fillMoreLike(batch)
            moreLike.removeAll { !batch.usable(it.first) }
            val i = moreLike.indexOfFirst { batch.spaced(it.first) }
            if (i >= 0) {
                moreLike.removeAt(i).let { (song, why) ->
                    pickedFrom(MORE_LIKE_POOL, song)
                    return song to why
                }
            }
        }
        if (genres.isNotEmpty()) {
            val order = weightedOrder(genres)
            for (g in order) {
                // Count only usable songs: a pool of ruled-out ones must not stop a refill.
                pools[g]?.removeAll { !batch.usable(it) }
                val stocked = pools[g]?.size ?: 0
                // A stocked pool comes back from fillGenre without a network call; a local batch has no fill budget.
                val pool = if (stocked >= POOL_LOW || fillBudget-- > 0) fillGenre(g, batch) else pools[g] ?: continue
                takeSpaced(pool, batch)?.let {
                    pickedFrom(g, it)
                    return it to InfinityWhy.Genre(g)
                }
            }
        }
        // The engine's "for you" generators can reach the network: a local batch falls back to favourites.
        if (local) return null
        forYou.removeAll { !batch.usable(it.first) }
        if (forYou.isEmpty()) {
            // Read-only picks: refilling never resets the session or Up Next of the queue that is playing.
            val picks = orNull { taste.forYou(FOR_YOU_BATCH) } ?: emptyList()
            forYou =
                picks
                    .mapNotNull { item -> item.track.youtubeId?.let { id -> cache.get(id) }?.let { it to item } }
                    .filter { batch.usable(it.first) }
                    .toCollection(ArrayDeque())
        }
        return takeSpaced(forYou, batch) { it.first }?.let { (song, item) ->
            forYouPicked[song.id] = item
            song to InfinityWhy.ForYou
        }
    }

    /**
     * A new song from the seed's pool: every pick while the seed leads, then most of them. Null when
     * there is no seed, the draw went elsewhere, or the pool has nothing usable.
     */
    private suspend fun seedPick(
        batch: Batch,
        local: Boolean,
    ): Pair<SongItem, InfinityWhy>? {
        val seed = activeSeed ?: return null
        if (seedLead <= 0 && random.nextDouble() >= SEED_CHANCE) return null
        val pool = pools.getOrPut(SEED_POOL) { ArrayDeque() }
        pool.removeAll { !batch.usable(it) }
        // Seed stock-ups have their own budget, so a seed that has run dry does not call YouTube for every slot.
        if (!local && pool.size < POOL_LOW && seedFills-- > 0) fillPool(SEED_POOL, batch) { seedHits(seed) }
        val song =
            takeSpaced(pool, batch) ?: run {
                // A seed with nothing left to give (offline, a dead radio) leads no longer: favourites and genres fill in.
                if (!local && pool.isEmpty()) seedLead = 0
                return null
            }
        pickedFrom(SEED_POOL, song)
        val start = song.id == seed.start?.id
        // The seed song opens the mix; the lead counts the new picks after it.
        if (!start && seedLead > 0) seedLead--
        artistOf(song)?.let { a -> seedArtists = seedArtists.orEmpty() + a }
        return song to InfinityWhy.Seed(seed.title, start)
    }

    /** What stocks the seed's pool: its songs seed radios; a category or phrase brings its own songs first. */
    private suspend fun seedHits(seed: InfinitySeed): List<SongItem> {
        val category = seed.category
        val query = seed.query
        return when {
            seed.songs.isNotEmpty() -> seed.songs
            category != null -> source.category(category.browseId, category.params)
            query != null -> source.search(query)
            else -> emptyList()
        }
    }

    /** Genres in a random order biased by their tuned weight (a like makes a genre come up more). */
    private fun weightedOrder(genres: List<String>): List<String> {
        val weights = _state.value.weights
        return genres.map { g -> g to -kotlin.math.ln(random.nextDouble().coerceAtLeast(1e-9)) / (weights[g] ?: 1.0) }
            .sortedBy { it.second }
            .map { it.first }
    }

    /**
     * Keeps a genre's pool stocked from YouTube Music's top songs for a fixed genre, or from a YouTube
     * category's songs. An id that is neither stocks nothing.
     */
    private suspend fun fillGenre(
        id: String,
        batch: Batch,
    ): ArrayDeque<SongItem> {
        InfinityGenres[id]?.let { genre -> return fillPool(id, batch) { source.search(genre.query) } }
        val c = categories[id] ?: return pools.getOrPut(id) { ArrayDeque() }
        return fillPool(id, batch) {
            source.category(c.browseId, c.params).also { if (it.isEmpty()) TurtleLog.info("infinity: category $id gave no songs") }
        }
    }

    /**
     * Keeps a pool stocked: the songs [load] brings (a genre's top songs, a category's, or the seed's)
     * seed radios, which are then ordered by the taste engine. After a like on one of the pool's picks,
     * the liked song seeds the next refill.
     */
    private suspend fun fillPool(
        id: String,
        batch: Batch,
        load: suspend () -> List<SongItem>,
    ): ArrayDeque<SongItem> {
        val pool = pools.getOrPut(id) { ArrayDeque() }
        if (pool.size >= POOL_LOW) return pool
        try {
            val likedHere =
                likedSeeds.lastOrNull { seed ->
                    val why = _state.value.why[seed.song.id]
                    val here = if (id == SEED_POOL) why is InfinityWhy.Seed else (why as? InfinityWhy.Genre)?.id == id
                    here && seed.song !in batch.excluded
                }?.song
            val seeds = buildList {
                if (likedHere != null) add(likedHere)
                val hits = load()
                cache.putAll(hits)
                batch.excluded.learn(hits)
                // A ruled-out hit neither seeds a radio nor goes in; one already played may still seed.
                val top = hits.filter { !it.isLive && it !in batch.excluded }
                // Search hits are the genre's best-known songs: a couple go straight in, two seed radios.
                addAll(top.shuffled(random).take(SEEDS_PER_FILL - size))
                val pooled = pool.mapTo(HashSet(), ::songOf)
                top
                    .filter { batch.usable(it) && batch.fresh(it) && songOf(it) !in pooled }
                    .distinctBy(::songOf)
                    .shuffled(random)
                    .take(2)
                    .forEach { song ->
                        val earlier = pool.any { it.id == song.id }
                        pool.addLast(song)
                        noteServed(id, song, Served.DIRECT, earlier)
                    }
            }
            // The seeds' radios load together; awaitAll keeps seed order, so a Random seed still gives one batch.
            val radios =
                coroutineScope {
                    seeds
                        .map { seed ->
                            async {
                                try {
                                    source.radio(seed.id)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    emptyList()
                                }
                            }
                        }.awaitAll()
                }.flatten()
                    .filter { !it.isLive }
            cache.putAll(radios)
            batch.excluded.learn(radios)
            // One upload per recording, never the seeds again, nothing already pooled, used or ruled out.
            val skip = seeds.mapTo(HashSet(), ::songOf).apply { pool.mapTo(this, ::songOf) }
            val fresh =
                radios
                    .distinctBy(::songOf)
                    .filter { songOf(it) !in skip && batch.usable(it) && batch.fresh(it) }
            val (ranked, how) = rankByTaste(seeds.firstOrNull(), fresh)
            ranked.forEach { song ->
                val earlier = pool.any { it.id == song.id }
                pool.addLast(song)
                noteServed(id, song, how, earlier)
            }
            TurtleLog.info("infinity: pool $id stocked with ${ranked.size} songs")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("infinity: could not stock pool $id", e)
        }
        return pool
    }

    private suspend fun fillMoreLike(batch: Batch) {
        if (moreLike.size >= POOL_LOW) return
        // A liked song the listener has since ruled out seeds nothing.
        likedSeeds.removeAll { it.song in batch.excluded }
        val seed = likedSeeds.removeLastOrNull() ?: return
        val radio = orNull { source.radio(seed.song.id) } ?: emptyList()
        cache.putAll(radio)
        batch.excluded.learn(radio)
        val skip = moreLike.mapTo(hashSetOf(songOf(seed.song))) { songOf(it.first) }
        val songs = radio.distinctBy(::songOf).filter { songOf(it) !in skip && batch.usable(it) }
        val (ranked, how) = rankByTaste(seed.song, songs)
        ranked.take(MORE_LIKE_TAKE).forEach { song ->
            val earlier = moreLike.any { it.first.id == song.id }
            moreLike.addLast(song to if (seed.starter) InfinityWhy.Seed(seed.song.title) else InfinityWhy.MoreLike(seed.song.title, seed.liked))
            noteServed(MORE_LIKE_POOL, song, how, earlier)
        }
        likedSeeds.addFirst(seed)
    }

    /**
     * Taste order for new candidates, falling back to YouTube's order if ranking takes too long or
     * fails; also says which of those happened, for the songs' play attribution.
     */
    private suspend fun rankByTaste(
        seed: SongItem?,
        songs: List<SongItem>,
    ): Pair<List<SongItem>, Served> {
        if (seed == null || songs.size < 2) return songs to Served.PROVIDER
        val byId = songs.associateBy { it.id }
        var failed = false
        val ranked = withTimeoutOrNull(RANK_TIMEOUT_MS) {
            // The timeout cancels a suspended ranking with a CancellationException: that is a timeout, not a failure.
            // The mix's occurrence while it is live; after the listener left, the engine's session is not moved back to it.
            val station = if (live()) stationKey(mixGen) else null
            runCatching { taste.rankExternal(seed.toTrackMeta(), songs.map { it.toTrackMeta() }, station = station) }
                .onFailure { failed = it !is CancellationException }
                .getOrNull()
        } ?: return songs to if (failed) Served.FAILED else Served.TIMEOUT
        return ranked.mapNotNull { it.track.youtubeId?.let(byId::get) } to Served.RANKED
    }

    private companion object {
        const val PREF_GENRES = "infinity_genres"
        const val PREF_WEIGHTS = "infinity_weights"
        const val PREF_LIKES = "infinity_likes"
        const val PREF_PASSES = "infinity_passes"
        const val PREF_WHY = "infinity_why"
        const val PREF_CATEGORIES = "infinity_categories"
        const val PREF_SEED = "infinity_seed"
        // Songs a mix opens with, played at once while the rest of its first batch is built.
        const val OPENING = 2
        // Songs from Home whose radios stock a mix that had nothing else to go on.
        const val STARTER_SEEDS = 3
        const val FAMILIAR_POOL = 80
        const val LIKED_BONUS = 1.0
        // A favourite in a taste cluster marked More of this.
        const val CLUSTER_BOOST = 1.5
        const val RECENT_GAP_MS = 3 * 60 * 60 * 1000L
        const val ARTIST_SPACING = 3
        const val POOL_LOW = 4
        const val SEEDS_PER_FILL = 2
        const val FILLS_PER_BATCH = 2
        const val SEED_FILLS_PER_BATCH = 2
        // Share of new picks the seed takes once its lead has played.
        const val SEED_CHANCE = 0.6
        const val MORE_LIKE_CHANCE = 0.35
        const val MORE_LIKE_TAKE = 12
        const val LIKE_STEP = 0.2
        const val FINISH_STEP = 0.03
        const val KEEP_STEP = 0.06
        const val KEEP_MS = 60_000L
        /** Saved genres after Start fresh: not configured, so Play opens the picker again. */
        const val UNSET = "~"
        const val PASS_FACTOR = 0.75
        const val SKIP_FACTOR = 0.92
        const val MIN_WEIGHT = 0.15
        const val MAX_WEIGHT = 3.0
        const val MAX_WHY = 400

        // Mix songs kept after the playing one when the listener re-steers.
        const val RESTEER_KEEP = 2
        const val BATCH_TIMEOUT_MS = 20_000L
        const val RANK_TIMEOUT_MS = 1_500L
        const val FOR_YOU_BATCH = 20

        /** [servedKey]'s pool name for "more like" songs; genre ids never take it. */
        const val MORE_LIKE_POOL = "morelike"

        /** The seed's pool in [pools]; no genre or category id takes it. */
        const val SEED_POOL = "seed"
    }
}
