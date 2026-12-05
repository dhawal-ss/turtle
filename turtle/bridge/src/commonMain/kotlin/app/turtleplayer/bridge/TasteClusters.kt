package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.taste.ClusterAnchor
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.TasteCluster
import app.turtleplayer.taste.TasteProfile
import app.turtleplayer.taste.UserControls
import app.turtleplayer.taste.steerOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

/** Why the Your taste page shows what it shows. */
enum class TasteClustersStatus {
    /** Not read yet. */
    LOADING,

    /** Learned clusters to show. */
    READY,

    /** Fewer finished plays than taste needs; no learned clusters. */
    FEW_PLAYS,

    /** Enough plays, but no co-listening vectors to group them by yet. */
    NO_LINKS,

    /** Our runtime is not available, or reading failed. */
    UNAVAILABLE,
}

/** One sample song of a cluster. [id]: its YouTube id, when it has one. */
data class TasteSample(
    val id: String?,
    val title: String,
    val artist: String?,
    val thumbnail: String?,
)

/**
 * One learned taste cluster, as the page shows it. [key] names it for [TurtleBridge.steerCluster] until
 * the page is read again; [sharePercent] is its share of the listener's positive affinity.
 */
data class TasteClusterUi(
    val key: String,
    val artists: List<String>,
    val sharePercent: Int,
    val samples: List<TasteSample>,
    val steer: ClusterSteer,
)

/** The Your taste page. [finishedPlays] of [playsNeeded]: how far cold start has come. */
data class TasteClustersState(
    val status: TasteClustersStatus = TasteClustersStatus.LOADING,
    val clusters: List<TasteClusterUi> = emptyList(),
    val finishedPlays: Int = 0,
    val playsNeeded: Int = 0,
) {
    /** Still under the cold-start threshold: the clusters are early. */
    val learning: Boolean get() = finishedPlays < playsNeeded
}

/** The Your taste page's state; published by the runtime. */
internal val tasteClustersState = MutableStateFlow(TasteClustersState())

/** At most this many clusters are shown, biggest first. */
internal const val MAX_CLUSTERS = 6

/**
 * Maps [profile]'s learned clusters to the page, and each shown key to its cluster. Cold start's
 * pseudo-clusters (the onboarding picks, without members) are not learned taste and are left out.
 */
internal suspend fun tasteClustersOf(
    profile: TasteProfile,
    controls: UserControls,
    playsNeeded: Int,
    artistName: suspend (ArtistKey) -> String,
    sample: suspend (TrackKey) -> TasteSample?,
): Pair<TasteClustersState, Map<String, TasteCluster>> {
    val real = profile.clusters.filter { it.members.isNotEmpty() }.take(MAX_CLUSTERS)
    val byKey = LinkedHashMap<String, TasteCluster>()
    val shown =
        real.map { c ->
            val key = "${c.id}:${c.topArtists.firstOrNull()?.value}"
            byKey[key] = c
            TasteClusterUi(
                key = key,
                artists = c.topArtists.take(3).map { artistName(it) },
                sharePercent = sharePercent(c.weight),
                samples = c.members.take(3).mapNotNull { sample(it) },
                steer = controls.steerOf(c.centroid),
            )
        }
    val status =
        when {
            shown.isNotEmpty() -> TasteClustersStatus.READY
            profile.finishedPlays < playsNeeded -> TasteClustersStatus.FEW_PLAYS
            else -> TasteClustersStatus.NO_LINKS
        }
    return TasteClustersState(status, shown, profile.finishedPlays, playsNeeded) to byKey
}

/** Rounded percent of [weight] (0..1); a share strictly between 0 and 1 never shows as 0% or 100%. */
internal fun sharePercent(weight: Double): Int =
    when {
        weight.isNaN() || weight <= 0.0 -> 0
        weight >= 1.0 -> 100
        else -> (weight * 100).roundToInt().coerceIn(1, 99)
    }

/** A muted anchor's key on the Hidden page, in the taste state's own anchor format. */
internal fun ClusterAnchor.hiddenKey(): String = centroid.joinToString(",")

/** Reads [hiddenKey] back; null when any part is not a finite number. */
internal fun clusterAnchorOf(key: String): ClusterAnchor? {
    if (key.isEmpty()) return null
    val parts = key.split(',').map { it.toFloatOrNull() }
    if (parts.any { it == null || !it.isFinite() }) return null
    return ClusterAnchor(parts.filterNotNull())
}
