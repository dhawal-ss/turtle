package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey

/**
 * Bounds on the share of discovery slots. Thompson sampling picks the share per refresh; the dial
 * only clamps it, so the listener stays in control.
 */
data class DiscoveryDial(val minShare: Double, val maxShare: Double) {
    init {
        require(minShare in 0.0..1.0 && maxShare in 0.0..1.0 && minShare <= maxShare) { "Bad dial $minShare..$maxShare" }
    }

    fun clamp(share: Double): Double = share.coerceIn(minShare, maxShare)

    companion object {
        val FAMILIAR = DiscoveryDial(0.02, 0.20)
        val BALANCED = DiscoveryDial(0.10, 0.50)
        val ADVENTUROUS = DiscoveryDial(0.35, 0.80)

        /** Continuous dial position 0 (familiar) .. 0.5 (balanced) .. 1 (adventurous), linear between presets. */
        fun fromPosition(position: Double): DiscoveryDial {
            val p = position.coerceIn(0.0, 1.0)
            val (a, b, t) = if (p <= 0.5) Triple(FAMILIAR, BALANCED, p / 0.5) else Triple(BALANCED, ADVENTUROUS, (p - 0.5) / 0.5)
            if (t >= 1.0) return b
            return DiscoveryDial(a.minShare + (b.minShare - a.minShare) * t, a.maxShare + (b.maxShare - a.maxShare) * t)
        }
    }
}

/**
 * A taste cluster the listener muted or boosted. Cluster ids change when clusters are recomputed,
 * so we remember the centroid and match by similarity instead.
 */
data class ClusterAnchor(val centroid: List<Float>) {
    fun similarity(vector: FloatArray): Float =
        if (vector.size != centroid.size) 0f else centroid.toFloatArray().cosine(vector)

    companion object {
        fun of(vector: FloatArray) = ClusterAnchor(vector.normalized().toList())
    }
}

/** What the listener told us directly. Plain data so the app can persist it however it likes. */
data class UserControls(
    val discoveryDial: DiscoveryDial = DiscoveryDial.BALANCED,
    val mutedArtists: Set<ArtistKey> = emptySet(),
    val boostedArtists: Set<ArtistKey> = emptySet(),
    val mutedClusters: List<ClusterAnchor> = emptyList(),
    val boostedClusters: List<ClusterAnchor> = emptyList(),
    /** Tracks marked "less like this": never recommended again. */
    val lessLikeThisTracks: Set<TrackKey> = emptySet(),
    /** Artists marked "less like this": one mark per marked track, two per artist mark; each lowers their score further. */
    val lessLikeThisArtists: Map<ArtistKey, Int> = emptyMap(),
    /** The artist each marked track's mark went to. Tracks marked by older builds may be missing. */
    val lessLikeThisTrackArtists: Map<TrackKey, ArtistKey> = emptyMap(),
    /** [Reason.key]s of shelves or reasons the listener dismissed. */
    val suppressedReasons: Set<String> = emptySet(),
    /** Favourite artists from onboarding; carry recommendations until history exists. */
    val onboardingArtists: List<ArtistKey> = emptyList(),
) {
    /** Above this similarity to a muted/boosted anchor, a vector counts as inside that cluster. */
    fun isInMutedCluster(vector: FloatArray?, threshold: Float = CLUSTER_MATCH): Boolean =
        vector != null && mutedClusters.any { it.similarity(vector) >= threshold }

    fun isInBoostedCluster(vector: FloatArray?, threshold: Float = CLUSTER_MATCH): Boolean =
        vector != null && boostedClusters.any { it.similarity(vector) >= threshold }

    companion object {
        const val CLUSTER_MATCH = 0.75f
    }
}

/** How the listener steers one taste cluster: More of this, Less of this, or neither. */
enum class ClusterSteer { MORE, LESS, NONE }

/** The steer on the cluster at [centroid]; Less wins when both kinds of anchor match. */
fun UserControls.steerOf(centroid: FloatArray): ClusterSteer = when {
    isInMutedCluster(centroid) -> ClusterSteer.LESS
    isInBoostedCluster(centroid) -> ClusterSteer.MORE
    else -> ClusterSteer.NONE
}

/**
 * Sets the steer on the cluster at [centroid]: every muted or boosted anchor matching it goes, then
 * one anchor is added for [to] (none for [ClusterSteer.NONE]). More and Less so cancel each other.
 */
fun UserControls.steer(centroid: FloatArray, to: ClusterSteer): UserControls {
    val muted = mutedClusters.filterNot { it.similarity(centroid) >= UserControls.CLUSTER_MATCH }
    val boosted = boostedClusters.filterNot { it.similarity(centroid) >= UserControls.CLUSTER_MATCH }
    return copy(
        mutedClusters = if (to == ClusterSteer.LESS) muted + ClusterAnchor.of(centroid) else muted,
        boostedClusters = if (to == ClusterSteer.MORE) boosted + ClusterAnchor.of(centroid) else boosted,
    )
}

/** Target of a "less like this" action. */
sealed interface LessLikeThis {
    data class Track(val track: TrackKey, val artist: ArtistKey) : LessLikeThis
    data class Artist(val artist: ArtistKey) : LessLikeThis
    /** Dismiss a whole shelf or reason, e.g. "Because you replayed X". */
    data class ForReason(val reason: Reason) : LessLikeThis
}

/**
 * Marking a track that is already marked changes nothing, so one tap (the instant apply plus its
 * marked play when it closes) adds exactly one artist mark, and [undo] of that track takes it back.
 */
fun UserControls.apply(feedback: LessLikeThis): UserControls = when (feedback) {
    is LessLikeThis.Track -> if (feedback.track in lessLikeThisTracks) {
        this
    } else {
        copy(
            lessLikeThisTracks = lessLikeThisTracks + feedback.track,
            lessLikeThisArtists = lessLikeThisArtists + (feedback.artist to (lessLikeThisArtists[feedback.artist] ?: 0) + 1),
            lessLikeThisTrackArtists = lessLikeThisTrackArtists + (feedback.track to feedback.artist),
        )
    }
    is LessLikeThis.Artist -> copy(
        lessLikeThisArtists = lessLikeThisArtists + (feedback.artist to (lessLikeThisArtists[feedback.artist] ?: 0) + 2),
    )
    is LessLikeThis.ForReason -> copy(suppressedReasons = suppressedReasons + feedback.reason.key)
}

/** One thing the listener ruled out, as the engine keeps it. */
sealed interface Hidden {
    /** A song marked "not interested"; [artist] null when unknown (no mark count to take back). */
    data class Track(val track: TrackKey, val artist: ArtistKey?) : Hidden

    /** A muted artist. */
    data class Artist(val artist: ArtistKey) : Hidden

    /** A dismissed shelf or mix ([Reason.key]). */
    data class Shelf(val reasonKey: String) : Hidden

    /** A taste cluster marked Less of this. */
    data class Cluster(val anchor: ClusterAnchor) : Hidden
}

/**
 * What is hidden: tracks (artist null), then muted artists, then dismissed shelves, then taste
 * clusters marked Less of this, each in insertion order.
 */
fun UserControls.hidden(): List<Hidden> =
    lessLikeThisTracks.map { Hidden.Track(it, null) } +
        mutedArtists.map { Hidden.Artist(it) } +
        suppressedReasons.map { Hidden.Shelf(it) } +
        mutedClusters.map { Hidden.Cluster(it) }

/**
 * Takes one back: the track leaves lessLikeThisTracks and the mark count of the artist its mark went
 * to (else [Hidden.Track.artist]) drops by one (removed at 0); an artist is unmuted; a shelf reason
 * is no longer suppressed; a muted cluster anchor is dropped. Undoing a track that is not marked changes nothing, so a repeated undo
 * cannot take a mark another track added.
 */
fun UserControls.undo(target: Hidden): UserControls = when (target) {
    is Hidden.Track -> if (target.track !in lessLikeThisTracks) {
        this
    } else {
        val artist = lessLikeThisTrackArtists[target.track] ?: target.artist
        val marks = artist?.let { lessLikeThisArtists[it] }
        copy(
            lessLikeThisTracks = lessLikeThisTracks - target.track,
            lessLikeThisTrackArtists = lessLikeThisTrackArtists - target.track,
            lessLikeThisArtists = when {
                artist == null || marks == null -> lessLikeThisArtists
                marks <= 1 -> lessLikeThisArtists - artist
                else -> lessLikeThisArtists + (artist to marks - 1)
            },
        )
    }
    is Hidden.Artist -> copy(mutedArtists = mutedArtists - target.artist)
    is Hidden.Shelf -> copy(suppressedReasons = suppressedReasons - target.reasonKey)
    is Hidden.Cluster -> copy(mutedClusters = mutedClusters - target.anchor)
}

/**
 * Caps each artist's mark count at their marked tracks, repairing counts saved when one tap counted
 * twice. A track's artist is the one its mark went to, else [artistOf]'s, which is then recorded.
 * A track neither knows (null) may be any one artist's: those tracks keep marks only while they can
 * account for every mark the known tracks do not; otherwise each artist keeps its known tracks' marks.
 * Marks from [LessLikeThis.Artist] (unused by the app) do not survive it.
 */
fun UserControls.capArtistMarks(artistOf: (TrackKey) -> ArtistKey?): UserControls {
    if (lessLikeThisArtists.isEmpty()) return this
    var unknown = 0
    val known = HashMap<ArtistKey, Int>()
    val trackArtists = LinkedHashMap<TrackKey, ArtistKey>()
    for (t in lessLikeThisTracks) {
        val a = lessLikeThisTrackArtists[t] ?: artistOf(t)
        if (a == null) {
            unknown++
        } else {
            known[a] = (known[a] ?: 0) + 1
            trackArtists[t] = a
        }
    }
    var excess = 0
    for ((a, n) in lessLikeThisArtists) excess += maxOf(0, n - (known[a] ?: 0))
    val capped = LinkedHashMap<ArtistKey, Int>()
    for ((a, n) in lessLikeThisArtists) {
        val m = if (unknown >= excess) n else minOf(n, known[a] ?: 0)
        if (m > 0) capped[a] = m
    }
    return if (capped == lessLikeThisArtists && trackArtists == lessLikeThisTrackArtists) {
        this
    } else {
        copy(lessLikeThisArtists = capped, lessLikeThisTrackArtists = trackArtists)
    }
}
