package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.DAY_MS
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.PlayContext
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * How much each signal moves affinity. Affinity is a sum of signals, each decayed with a
 * [halfLifeDays] half-life, so a song loved last year counts half as much as one loved today.
 */
data class AffinityWeights(
    val finished: Double = 1.0,
    /** Heard at least 30 s but neither finished nor skipped (stopped, error). */
    val partialListen: Double = 0.3,
    val liked: Double = 2.0,
    val replayed: Double = 1.5,
    val addedToPlaylist: Double = 1.5,
    /**
     * A new song that held the listener 60 s on its first play but was not finished: a new find, worth
     * nearly a finish instead of a [lateSkip] (a finish already scores [finished]).
     */
    val newFind: Double = 0.7,
    /** Skipped after the first 30 s: mild disinterest. */
    val lateSkip: Double = -0.3,
    /** Skipped within 30 s: the strongest negative implicit signal. */
    val quickSkip: Double = -1.0,
    val lessLikeThis: Double = -4.0,
    /** A song liked in the library (YouTube Music likes included), whether or not it was played here. */
    val savedLiked: Double = 2.0,
    /** A song added to the library without a like. */
    val savedToLibrary: Double = 1.0,
    val halfLifeDays: Double = 90.0,
    /** Half-life of [TrackStats.recentFinishes], which ranks "On repeat". */
    val recentHalfLifeDays: Double = 14.0,
    /**
     * ISO weekdays (1 = Monday .. 7 = Sunday) that count as the weekend in [ContextMix]. Defaults to
     * the ISO 8601 weekend; the bridge passes the listener's own weekend where it differs.
     */
    val weekendDays: Set<Int> = setOf(6, 7),
) {
    fun signal(e: PlayEvent): Double {
        var s = when {
            e.isQuickSkip -> quickSkip
            e.endReason.isSkip -> lateSkip
            e.isFinished -> finished
            e.isListen -> partialListen
            else -> 0.0
        }
        if (e.liked) s += liked
        if (e.replayed) s += replayed
        if (e.addedToPlaylist) s += addedToPlaylist
        if (e.lessLikeThis) s += lessLikeThis
        return s
    }

    /** Multiplier for a signal [ageMs] old. */
    fun decay(ageMs: Long): Double = decay(ageMs, halfLifeDays)

    /** Multiplier for a finished play [ageMs] old in [TrackStats.recentFinishes]. */
    fun recentDecay(ageMs: Long): Double = decay(ageMs, recentHalfLifeDays)

    private fun decay(ageMs: Long, halfLife: Double) = exp(-ln(2.0) * ageMs.coerceAtLeast(0) / (halfLife * DAY_MS))

    companion object {
        /** A minute in: past the intro, the listener chose to stay. */
        const val ENGAGED_MS = 60_000L
    }
}

/** Plays and quick skips, with a smoothed rate so three plays do not make a 100% skip rate. */
data class SkipStats(val plays: Int = 0, val quickSkips: Int = 0) {
    fun rate(prior: Double = 0.2, priorWeight: Double = 4.0): Double = (quickSkips + prior * priorWeight) / (plays + priorWeight)

    operator fun plus(o: SkipStats) = SkipStats(plays + o.plays, quickSkips + o.quickSkips)
}

data class TrackStats(
    val meta: TrackMeta,
    /** Decayed affinity at the profile's `asOfMs`; positive = liked, negative = disliked. */
    val affinity: Double,
    val plays: Int,
    val finishes: Int,
    val quickSkips: Int,
    val likes: Int,
    val replays: Int,
    val lessLikeThis: Boolean,
    val firstPlayedMs: Long,
    val lastPlayedMs: Long,
    /**
     * Finished plays decayed with [AffinityWeights.recentHalfLifeDays] (14 days by default), i.e.
     * "finished plays lately": one finish today is 1.0, one finish 28 days ago is 0.25.
     */
    val recentFinishes: Double = 0.0,
    /** When the listener found this song: its first play held them [AffinityWeights.ENGAGED_MS]. Null if never. */
    val foundMs: Long? = null,
    /** Liked or in their library ([SavedTrack]); such a song is known to them even with no plays here. */
    val saved: Boolean = false,
) {
    val key: TrackKey get() = meta.key
    val skips: SkipStats get() = SkipStats(plays, quickSkips)

    /** "Loved": a clear positive history, the bar for Rediscover and familiar picks. */
    val isLoved: Boolean get() = !lessLikeThis && affinity > 0 && (likes > 0 || replays > 0 || finishes >= 3)
}

data class ArtistStats(
    val artist: ArtistKey,
    val affinity: Double,
    val plays: Int,
    val finishes: Int,
    val quickSkips: Int,
    val lastPlayedMs: Long,
    /** Songs of theirs the listener saved ([SavedTrack]). */
    val savedTracks: Int = 0,
    /** When the listener enjoys this artist: positive affinity by time of day and weekday vs weekend. */
    val context: ContextMix = ContextMix.EMPTY,
) {
    val skips: SkipStats get() = SkipStats(plays, quickSkips)
}

enum class SavedKind { LIKED, LIBRARY }

/**
 * A song the listener saved outside of listening here: liked (on YouTube Music too) or added to the
 * library at [atMs]. Their own words, so it counts toward taste from the first launch.
 */
data class SavedTrack(val meta: TrackMeta, val kind: SavedKind, val atMs: Long)

/**
 * Decayed positive affinity split by when it was earned: the four [PlayContext.hourBucket]s, and
 * weekday vs weekend ([AffinityWeights.weekendDays]). Each play counts once in each split, so both
 * sum to [total]. Plays without a known context do not count, so [total] can be below affinity.
 */
class ContextMix internal constructor(private val values: DoubleArray) {
    fun hourBucket(bucket: Int): Double = values[bucket]

    val weekday: Double get() = values[WEEKDAY]
    val weekend: Double get() = values[WEEKEND]
    val total: Double get() = weekday + weekend

    fun dayType(weekend: Boolean): Double = if (weekend) this.weekend else weekday

    override fun equals(other: Any?): Boolean = other is ContextMix && values.contentEquals(other.values)

    override fun hashCode(): Int = values.contentHashCode()

    override fun toString(): String = "ContextMix(hours=${values.take(HOUR_BUCKETS)}, weekday=$weekday, weekend=$weekend)"

    companion object {
        const val HOUR_BUCKETS = 4
        internal const val WEEKDAY = HOUR_BUCKETS
        internal const val WEEKEND = HOUR_BUCKETS + 1
        internal const val SIZE = HOUR_BUCKETS + 2

        val EMPTY = ContextMix(DoubleArray(SIZE))
    }
}

/** One recent play, kept for fatigue features and album caps. */
data class RecentPlay(
    val track: TrackKey,
    val artist: ArtistKey,
    val album: String?,
    val startedAtMs: Long,
    val quickSkip: Boolean,
    /** Song identity ([SongKeys]), so another upload of a just-played song is not queued either. */
    val song: TrackKey? = null,
)

/** One long-term taste cluster. [id] is the rank by weight (0 = biggest) and may change between rebuilds. */
class TasteCluster(
    val id: Int,
    val centroid: FloatArray,
    /** Share of positive affinity in this cluster, 0..1. */
    val weight: Double,
    /** Member tracks, highest affinity first. */
    val members: List<TrackKey>,
    val topArtists: List<ArtistKey>,
    val skips: SkipStats,
)

/** Immutable snapshot of a listener's taste. Built by [TasteProfileBuilder]. */
class TasteProfile(
    val asOfMs: Long,
    val tracks: Map<TrackKey, TrackStats>,
    val artists: Map<ArtistKey, ArtistStats>,
    val sources: Map<CandidateSource, SkipStats>,
    /** Plays in the 24 h before [asOfMs], oldest first. */
    val recentPlays: List<RecentPlay>,
    val clusters: List<TasteCluster>,
    /** Affinity-weighted mean direction of liked tracks. */
    val longTermVector: FloatArray?,
    /** Weighted mean direction of disliked tracks (quick skips, less like this). */
    val dislikeVector: FloatArray?,
    /** Undecayed count of finished plays; drives cold-start blending. */
    val finishedPlays: Int,
    /** The listener's whole [ContextMix]: the baseline an artist's own mix is compared against. */
    val context: ContextMix = ContextMix.EMPTY,
    /** ISO weekdays that count as the weekend, from [AffinityWeights.weekendDays]. */
    val weekendDays: Set<Int> = AffinityWeights().weekendDays,
    /** Song identities ([SongKeys]) of every track played or saved, whichever upload it was. */
    val heardSongs: Set<TrackKey> = emptySet(),
    private val songKey: (TrackMeta) -> TrackKey = { it.songIdentity },
) {
    fun track(key: TrackKey): TrackStats? = tracks[key]

    fun artist(key: ArtistKey): ArtistStats? = artists[key]

    /** Played here, or saved: either way not news to the listener. */
    fun hasHeard(key: TrackKey): Boolean = tracks[key]?.let { it.plays > 0 || it.saved } ?: false

    /** [hasHeard], also when they heard the same song as another upload (video vs. audio). */
    fun hasHeard(track: TrackMeta): Boolean = hasHeard(track.key) || songKey(track) in heardSongs

    fun hasHeardArtist(key: ArtistKey): Boolean = artists[key]?.let { it.plays > 0 || it.savedTracks > 0 } ?: false

    /** Nearest cluster and its similarity, or null with no clusters. */
    fun nearestCluster(vector: FloatArray): Pair<TasteCluster, Float>? =
        clusters.maxByOrNull { it.centroid.cosine(vector) }?.let { it to it.centroid.cosine(vector) }

    /** Artists by affinity, best first, positive only. */
    fun topArtists(limit: Int): List<ArtistStats> =
        artists.values.filter { it.affinity > 0 }.sortedWith(compareByDescending<ArtistStats> { it.affinity }.thenBy { it.artist.value }).take(limit)

    fun copy(clusters: List<TasteCluster> = this.clusters, longTermVector: FloatArray? = this.longTermVector): TasteProfile =
        TasteProfile(asOfMs, tracks, artists, sources, recentPlays, clusters, longTermVector, dislikeVector, finishedPlays, context, weekendDays, heardSongs, songKey)

    companion object {
        fun empty(nowMs: Long = 0) = TasteProfile(nowMs, emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyList(), null, null, 0)
    }
}

data class ClusteringConfig(
    /** Fixed seed: the same history always yields the same clusters. */
    val seed: Int = 0x7A57E,
    val maxPoints: Int = 2000,
    val iterations: Int = 25,
)

/**
 * Accumulates play events into decayed affinities. Events may arrive in any order (history imports
 * land after live plays): each accumulator stores its value at a reference time and decays toward
 * whichever time is later.
 *
 * A like counts once per song, whether it arrives as a saved like ([addSaved]) or on a play, in either
 * order. [currentLikes], when known, is every song liked now: a like recorded on a play of a song not
 * in it was taken back by an unlike and no longer counts. Null keeps every play's like.
 */
class TasteProfileBuilder(
    val weights: AffinityWeights = AffinityWeights(),
    private val songs: SongKeys = SongKeys(),
    private val currentLikes: Set<TrackKey>? = null,
) {
    /** [recent] decays with [AffinityWeights.recentHalfLifeDays] instead of [AffinityWeights.halfLifeDays]. */
    private class Decayed(private val recent: Boolean = false) {
        var value = 0.0
        var refMs = Long.MIN_VALUE

        private fun decay(ageMs: Long, w: AffinityWeights) = if (recent) w.recentDecay(ageMs) else w.decay(ageMs)

        fun add(s: Double, atMs: Long, w: AffinityWeights) {
            if (refMs == Long.MIN_VALUE) {
                value = s
                refMs = atMs
            } else if (atMs >= refMs) {
                value = value * decay(atMs - refMs, w) + s
                refMs = atMs
            } else {
                value += s * decay(refMs - atMs, w)
            }
        }

        fun at(nowMs: Long, w: AffinityWeights) = if (refMs == Long.MIN_VALUE) 0.0 else value * decay(nowMs - refMs, w)
    }

    /** [ContextMix] counterpart of [Decayed]: one reference time for all its values. */
    private class DecayedMix {
        val values = DoubleArray(ContextMix.SIZE)
        var refMs = Long.MIN_VALUE

        fun add(s: Double, atMs: Long, context: PlayContext, w: AffinityWeights) {
            var scale = 1.0
            if (refMs == Long.MIN_VALUE) {
                refMs = atMs
            } else if (atMs >= refMs) {
                val d = w.decay(atMs - refMs)
                for (i in values.indices) values[i] *= d
                refMs = atMs
            } else {
                scale = w.decay(refMs - atMs)
            }
            values[context.hourBucket] += s * scale
            values[if (context.weekday in w.weekendDays) ContextMix.WEEKEND else ContextMix.WEEKDAY] += s * scale
        }

        fun at(nowMs: Long, w: AffinityWeights): ContextMix {
            if (refMs == Long.MIN_VALUE) return ContextMix.EMPTY
            val d = w.decay(nowMs - refMs)
            return ContextMix(DoubleArray(values.size) { values[it] * d })
        }
    }

    private class TrackAcc(var meta: TrackMeta) {
        val affinity = Decayed()
        val recentFinishes = Decayed(recent = true)
        var plays = 0
        var finishes = 0
        var quickSkips = 0
        var likes = 0
        // The like counted is a saved one not yet matched by a liked play: that play's like is the same like.
        var likeFromSaved = false
        var replays = 0
        // "Not interested" marks (play-level and feedback), and the latest undo: marks at or before it are taken back.
        val lessMarks = ArrayList<Long>()
        var undoneAt = Long.MIN_VALUE
        var first = Long.MAX_VALUE
        // The earliest play, whatever order events arrive in: decides whether the song was a new find.
        var firstEvent: PlayEvent? = null
        var last = Long.MIN_VALUE
        var savedAt: Long? = null
        // Earliest and latest feedback, dating a track known only from feedback (no plays, not saved).
        var feedbackFirst = Long.MAX_VALUE
        var feedbackLast = Long.MIN_VALUE
    }

    private class ArtistAcc {
        val affinity = Decayed()
        var context: DecayedMix? = null
        var plays = 0
        var finishes = 0
        var quickSkips = 0
        var last = Long.MIN_VALUE
        var saved = 0
    }

    private val tracks = LinkedHashMap<TrackKey, TrackAcc>()
    private val artists = LinkedHashMap<ArtistKey, ArtistAcc>()
    private val sources = HashMap<CandidateSource, SkipStats>()
    private val recent = ArrayList<RecentPlay>()
    private val context = DecayedMix()
    private var finished = 0
    private var latestMs = Long.MIN_VALUE

    // Stored feedback already counted: the app hands each one to the engine live, and a profile
    // rebuild between storing it and handing it in has already read it.
    private val feedbackIds = HashSet<Long>()

    val eventCount: Int get() = tracks.values.sumOf { it.plays }

    /** When "not interested" on [key] was last undone; [Long.MIN_VALUE] if never. */
    fun undoneAt(key: TrackKey): Long = tracks[key]?.undoneAt ?: Long.MIN_VALUE

    /**
     * Whether the listener knew [track]'s song before [atMs]: a play of any upload of it that started
     * earlier, or a save or playlist add dated earlier (a save of unknown date, 0, always is). The
     * "was it new when played" test for discovery credit. Time-based rather than
     * [TasteProfile.hasHeard], which counts the very play being judged once it is added, and a like
     * made during that play: both would drop exactly the success the posterior should learn.
     */
    fun knewBefore(track: TrackMeta, atMs: Long): Boolean {
        fun known(t: TrackAcc) = t.first < atMs || (t.savedAt ?: Long.MAX_VALUE) < atMs
        if (tracks[track.key]?.let { known(it) } == true) return true
        val song = songs.of(track)
        return tracks.entries.any { (k, t) -> k != track.key && known(t) && songs.of(t.meta) == song }
    }

    fun addAll(events: Iterable<PlayEvent>) = events.forEach(::add)

    /**
     * Adds a saved song. A like already recorded on a play event is not counted twice, and a liked play
     * added after a saved like does not count its like again.
     * Saved songs raise affinity but are not plays, so skip rates and "On repeat" are unaffected.
     */
    fun addSaved(saved: SavedTrack) {
        val t = tracks.getOrPut(saved.meta.key) { TrackAcc(saved.meta) }
        if (t.savedAt != null) return
        t.savedAt = saved.atMs
        val weight = when (saved.kind) {
            SavedKind.LIKED -> if (t.likes > 0) {
                0.0
            } else {
                t.likes++
                t.likeFromSaved = true
                weights.savedLiked
            }
            SavedKind.LIBRARY -> weights.savedToLibrary
        }
        if (weight != 0.0) t.affinity.add(weight, saved.atMs, weights)
        val a = artists.getOrPut(saved.meta.artistKey) { ArtistAcc() }
        a.saved++
        if (weight != 0.0) a.affinity.add(weight, saved.atMs, weights)
    }

    /**
     * A non-play feedback event. Order-independent with plays: marks and undos compare by time.
     * An add to a playlist raises affinity and makes the song known, but is not a play; "not
     * interested" is a mark like a play-level one; an undo takes back every mark made before it.
     * A stored event (id > 0) counts once, however often it is handed in.
     */
    fun addFeedback(f: TrackFeedback) {
        // A save is recorded for measurement only: taste reads saves from the library itself.
        if (f.kind == TrackFeedbackKind.SAVED) return
        if (f.id > 0 && !feedbackIds.add(f.id)) return
        val t = tracks.getOrPut(f.track.key) { TrackAcc(f.track) }
        val a = artists.getOrPut(f.track.artistKey) { ArtistAcc() }
        t.feedbackFirst = minOf(t.feedbackFirst, f.atMs)
        t.feedbackLast = maxOf(t.feedbackLast, f.atMs)
        when (f.kind) {
            TrackFeedbackKind.ADDED_TO_PLAYLIST -> {
                if (t.savedAt == null) t.savedAt = f.atMs
                t.affinity.add(weights.addedToPlaylist, f.atMs, weights)
                a.affinity.add(weights.addedToPlaylist, f.atMs, weights)
            }
            TrackFeedbackKind.NOT_INTERESTED -> {
                t.lessMarks += f.atMs
                t.affinity.add(weights.lessLikeThis, f.atMs, weights)
                a.affinity.add(weights.lessLikeThis, f.atMs, weights)
            }
            TrackFeedbackKind.UNDO_NOT_INTERESTED -> t.undoneAt = maxOf(t.undoneAt, f.atMs)
            TrackFeedbackKind.SAVED -> Unit
        }
    }

    fun add(e: PlayEvent) {
        val t = tracks.getOrPut(e.trackKey) { TrackAcc(e.track) }
        // Unliked since this play, or already counted as a saved like: the play's like adds nothing.
        val staleLike = e.liked && currentLikes != null && e.trackKey !in currentLikes
        val alreadyLiked = e.liked && !staleLike && t.likeFromSaved
        val s = weights.signal(e) - if (staleLike || alreadyLiked) weights.liked else 0.0
        // Matched once: a second liked play counts its like as it always has.
        if (alreadyLiked) t.likeFromSaved = false
        if (t.firstEvent.let { it == null || e.startedAtMs < it.startedAtMs }) t.firstEvent = e
        if (e.startedAtMs >= t.last) t.meta = e.track // keep the freshest metadata
        t.affinity.add(s, e.startedAtMs, weights)
        t.plays++
        if (e.isFinished) {
            t.finishes++
            t.recentFinishes.add(1.0, e.startedAtMs, weights)
        }
        if (e.isQuickSkip) t.quickSkips++
        if (e.liked && !staleLike && !alreadyLiked) t.likes++
        if (e.replayed) t.replays++
        if (e.lessLikeThis) t.lessMarks += e.startedAtMs
        t.first = minOf(t.first, e.startedAtMs)
        t.last = maxOf(t.last, e.startedAtMs)

        val a = artists.getOrPut(e.artistKey) { ArtistAcc() }
        a.affinity.add(s, e.startedAtMs, weights)
        a.plays++
        if (e.isFinished) a.finishes++
        if (e.isQuickSkip) a.quickSkips++
        a.last = maxOf(a.last, e.startedAtMs)
        // Only enjoyment counts: a skip says nothing about when the listener likes the artist.
        val ctx = e.context
        if (ctx != null && s > 0) {
            (a.context ?: DecayedMix().also { a.context = it }).add(s, e.startedAtMs, ctx, weights)
            context.add(s, e.startedAtMs, ctx, weights)
        }

        SurfaceTag.parse(e.surfaceDetail)?.source?.let { source ->
            sources[source] = (sources[source] ?: SkipStats()) + SkipStats(1, if (e.isQuickSkip) 1 else 0)
        }
        if (e.isFinished) finished++

        latestMs = maxOf(latestMs, e.startedAtMs)
        recent += RecentPlay(e.trackKey, e.artistKey, e.track.albumKey, e.startedAtMs, e.isQuickSkip, songs.of(e.track))
        if (recent.size > 2 * RECENT_CAP) pruneRecent()
    }

    private fun pruneRecent() {
        val cutoff = latestMs - 2 * DAY_MS
        recent.removeAll { it.startedAtMs < cutoff }
        if (recent.size > RECENT_CAP) {
            recent.sortBy { it.startedAtMs }
            val drop = recent.size - RECENT_CAP
            repeat(drop) { recent.removeAt(0) }
        }
    }

    /**
     * Cheap snapshot that reuses existing [clusters] (no k-means). Use after each live event; call
     * [build] periodically (daily, or after imports) to recompute clusters.
     */
    fun snapshot(nowMs: Long, representation: TrackRepresentation?, clusters: List<TasteCluster> = emptyList()): TasteProfile {
        val trackStats = LinkedHashMap<TrackKey, TrackStats>(tracks.size * 2)
        // What undone "not interested" marks took from each artist, given back below.
        val artistRefund = HashMap<ArtistKey, Double>()
        for ((k, t) in tracks) {
            var refund = 0.0
            for (mark in t.lessMarks) if (mark <= t.undoneAt) refund -= weights.lessLikeThis * weights.decay(nowMs - mark)
            if (refund != 0.0) artistRefund[t.meta.artistKey] = (artistRefund[t.meta.artistKey] ?: 0.0) + refund
            // A track known only from feedback is dated by it.
            val known = t.savedAt ?: t.feedbackFirst.takeIf { it != Long.MAX_VALUE }
            val knownLast = t.savedAt ?: t.feedbackLast.takeIf { it != Long.MIN_VALUE }
            // A first play that held a minute is a new find: it scores nearly a finish (instead of a late
            // skip) and seeds "More like" picks. Skipping it before halfway is not a find, however long the intro.
            val fe = t.firstEvent
            val found = fe != null && !fe.isQuickSkip && !fe.lessLikeThis && fe.msPlayed >= AffinityWeights.ENGAGED_MS &&
                (!fe.endReason.isSkip || (fe.completion ?: 0f) >= 0.5f)
            val bonus = if (found && !fe.isFinished) {
                (weights.newFind - weights.signal(fe.copy(liked = false, replayed = false, addedToPlaylist = false))) * weights.decay(nowMs - fe.startedAtMs)
            } else 0.0
            trackStats[k] = TrackStats(
                meta = t.meta, affinity = t.affinity.at(nowMs, weights) + bonus + refund, plays = t.plays, finishes = t.finishes,
                quickSkips = t.quickSkips, likes = t.likes, replays = t.replays, lessLikeThis = t.lessMarks.any { it > t.undoneAt },
                // A saved song never played here dates from when it was saved (Rediscover, days-since features).
                firstPlayedMs = if (t.plays > 0) t.first else known ?: t.first,
                lastPlayedMs = if (t.plays > 0) t.last else knownLast ?: t.last,
                recentFinishes = t.recentFinishes.at(nowMs, weights), foundMs = if (found) fe.startedAtMs else null,
                saved = t.savedAt != null,
            )
        }
        val artistStats = LinkedHashMap<ArtistKey, ArtistStats>(artists.size * 2)
        for ((k, a) in artists) {
            artistStats[k] = ArtistStats(
                k, a.affinity.at(nowMs, weights) + (artistRefund[k] ?: 0.0), a.plays, a.finishes, a.quickSkips, a.last, a.saved,
                a.context?.at(nowMs, weights) ?: ContextMix.EMPTY,
            )
        }
        val recentPlays = recent.filter { it.startedAtMs in (nowMs - DAY_MS)..nowMs }.sortedBy { it.startedAtMs }

        var longTerm: FloatArray? = null
        var dislike: FloatArray? = null
        if (representation != null) {
            val positive = trackStats.values.filter { it.affinity > 0 }.sortedByDescending { it.affinity }.take(500)
            val posVecs = positive.mapNotNull { s -> representation.vectorFor(s.meta)?.let { it to s.affinity } }
            longTerm = weightedMeanDirection(posVecs.map { it.first }, posVecs.map { it.second }, representation.dim)
            val negative = trackStats.values.filter { it.affinity < 0 }.sortedBy { it.affinity }.take(500)
            val negVecs = negative.mapNotNull { s -> representation.vectorFor(s.meta)?.let { it to -s.affinity } }
            dislike = weightedMeanDirection(negVecs.map { it.first }, negVecs.map { it.second }, representation.dim)
        }
        return TasteProfile(
            nowMs, trackStats, artistStats, sources.toMap(), recentPlays, clusters, longTerm, dislike, finished,
            context.at(nowMs, weights), weights.weekendDays,
            tracks.values.filter { it.plays > 0 || it.savedAt != null }.mapTo(HashSet()) { songs.of(it.meta) }, { it.songIdentity },
        )
    }

    /** Full rebuild: snapshot plus 1..8 taste clusters over affinity-weighted track vectors. */
    fun build(nowMs: Long, representation: TrackRepresentation, config: ClusteringConfig = ClusteringConfig()): TasteProfile {
        val base = snapshot(nowMs, representation)
        val clusters = computeClusters(base, representation, config)
        return TasteProfile(
            base.asOfMs, base.tracks, base.artists, base.sources, base.recentPlays, clusters,
            base.longTermVector, base.dislikeVector, base.finishedPlays, base.context, base.weekendDays, base.heardSongs, { it.songIdentity },
        )
    }

    companion object {
        private const val RECENT_CAP = 2000

        fun computeClusters(profile: TasteProfile, representation: TrackRepresentation, config: ClusteringConfig = ClusteringConfig()): List<TasteCluster> {
            // Sorted by key so the result does not depend on event order.
            val positive = profile.tracks.values.filter { it.affinity > 0 && !it.lessLikeThis }
                .sortedWith(compareByDescending<TrackStats> { it.affinity }.thenBy { it.key.value })
                .take(config.maxPoints)
                .mapNotNull { s -> representation.vectorFor(s.meta)?.let { Triple(s, it, s.affinity) } }
                .sortedBy { it.first.key.value }
            val k = SphericalKMeans.chooseK(positive.size)
            if (k == 0) return emptyList()
            val result = SphericalKMeans.cluster(
                positive.map { it.second }, DoubleArray(positive.size) { positive[it].third }, k, Random(config.seed), config.iterations,
            )
            val totalWeight = positive.sumOf { it.third }
            // Skip stats per cluster use every played track with a vector, including disliked ones.
            val clusterSkips = Array(result.centroids.size) { SkipStats() }
            if (result.centroids.isNotEmpty()) {
                for (s in profile.tracks.values) {
                    val v = representation.vectorFor(s.meta) ?: continue
                    val c = SphericalKMeans.nearest(v, result.centroids)
                    clusterSkips[c] = clusterSkips[c] + s.skips
                }
            }
            val raw = result.centroids.indices.map { c ->
                val members = positive.indices.filter { result.assignments[it] == c }.map { positive[it] }
                    .sortedWith(compareByDescending<Triple<TrackStats, FloatArray, Double>> { it.third }.thenBy { it.first.key.value })
                val artistWeight = LinkedHashMap<ArtistKey, Double>()
                for (m in members) artistWeight[m.first.meta.artistKey] = (artistWeight[m.first.meta.artistKey] ?: 0.0) + m.third
                val topArtists = artistWeight.entries.sortedWith(compareByDescending<Map.Entry<ArtistKey, Double>> { it.value }.thenBy { it.key.value })
                    .take(5).map { it.key }
                Triple(c, members, topArtists)
            }
            return raw.sortedWith(compareByDescending<Triple<Int, List<Triple<TrackStats, FloatArray, Double>>, List<ArtistKey>>> { r -> r.second.sumOf { it.third } }
                .thenBy { it.third.firstOrNull()?.value.orEmpty() })
                .mapIndexed { id, (c, members, topArtists) ->
                    TasteCluster(
                        id = id,
                        centroid = result.centroids[c],
                        weight = if (totalWeight > 0) members.sumOf { it.third } / totalWeight else 0.0,
                        members = members.map { it.first.key },
                        topArtists = topArtists,
                        skips = clusterSkips[c],
                    )
                }
        }
    }
}
