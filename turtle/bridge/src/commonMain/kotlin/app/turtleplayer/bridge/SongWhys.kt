package app.turtleplayer.bridge

import app.turtleplayer.core.DAY_MS
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.QueueItem
import app.turtleplayer.taste.RadioSeed
import app.turtleplayer.taste.Reason
import app.turtleplayer.taste.Served
import app.turtleplayer.taste.Shelf
import app.turtleplayer.taste.TasteEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Why Turtle put one song in the current queue, outside the Infinity Mix (which explains its own).
 * [place] is SMART_SHUFFLE, RADIO or HOME_TURTLE. [reason] is the honest reason: for Smart Shuffle the
 * radio of the playlist song that surfaced it, for radio the station's song, for a Home mix the
 * engine's own item reason. [subject] is the display name the reason needs (a song or artist name;
 * data, not UI text). [newToYou]: the profile has no plays of it (null when not read). [served]: who
 * ordered a radio song. [sinceDays]: days since the last play, for Rediscover. [canDismiss]: "Not for
 * this reason" has a visible effect on it.
 */
data class SongWhy(
    val place: PlayPlace,
    val reason: Reason?,
    val subject: String?,
    val newToYou: Boolean? = null,
    val served: Served? = null,
    val sinceDays: Int? = null,
    val canDismiss: Boolean,
)

/** Song id to [SongWhy] for queue occurrence [occurrence] (-1: none yet). */
class SongWhyMap(
    internal val occurrence: Long = -1,
    val byId: Map<String, SongWhy> = emptyMap(),
) {
    operator fun get(id: String): SongWhy? = byId[id]
}

/** Module-level, like the Infinity state, so Shell can collect it before Koin is up. */
internal val songWhysFlow = MutableStateFlow(SongWhyMap())

/**
 * Keeps the [SongWhy]s of the current queue occurrence. A reason never outlives its queue: the map
 * is replaced whenever a new occurrence begins, and entries written for an earlier one are dropped.
 */
class SongWhys(
    private val observer: PlayerObserver,
    private val flow: MutableStateFlow<SongWhyMap> = songWhysFlow,
) {
    /** Adds [entries] for occurrence [gen]; dropped when that occurrence has already ended. */
    fun put(
        gen: Long,
        entries: Map<String, SongWhy>,
    ) {
        if (entries.isEmpty()) return
        flow.update { cur ->
            if (gen != observer.occurrence()) return@update cur
            val merged = LinkedHashMap<String, SongWhy>(if (cur.occurrence == gen) cur.byId else emptyMap())
            for ((id, why) in entries) {
                // Last again: the newest reason for a song is the one kept longest.
                merged.remove(id)
                merged[id] = why
            }
            while (merged.size > MAX) merged.remove(merged.keys.first())
            SongWhyMap(gen, merged)
        }
    }

    /** Occurrence [occ] began: the last queue's reasons go. A late call for an occurrence already over does nothing. */
    fun onOccurrence(occ: Long) {
        flow.update { cur -> if (cur.occurrence == occ || occ != observer.occurrence()) cur else SongWhyMap(occ) }
    }

    private companion object {
        const val MAX = 2_000
    }
}

/** The name [reason] needs to be said ("Because you replayed X"); null when unknown or shelf-level. */
internal suspend fun TasteEngine.subjectOf(reason: Reason): String? =
    when (reason) {
        is Reason.BecauseYouReplayed -> displayName(reason.track)
        is Reason.BecauseYouLiked -> displayName(reason.track)
        is Reason.BecauseYouListened -> displayName(reason.track)
        is Reason.Rediscover -> displayName(reason.track)
        is Reason.SimilarTo -> displayName(reason.artist)
        is Reason.ListenersAlsoPlay -> displayName(reason.artist)
        is Reason.FreshFrom -> displayName(reason.artist)
        is Reason.BecauseYouPicked -> displayName(reason.artist)
        is Reason.FromYourTaste -> reason.topArtists.firstOrNull()?.let { displayName(it) }
        is Reason.RadioFrom ->
            when (val seed = reason.seed) {
                is RadioSeed.Track -> displayName(seed.track.key) ?: seed.track.title.takeIf { it.isNotBlank() }
                is RadioSeed.Artist -> displayName(seed.artist)
            }
        is Reason.UpstreamRadio -> reason.seed?.let { displayName(it) }
        is Reason.DailyMix, is Reason.RightNow, Reason.OnRepeat, Reason.NewForYou, Reason.FreshForYou, Reason.RediscoverShelf, Reason.UpNext -> null
    }

/**
 * Why each of [songIds] is in Turtle's mix [shelf]: the engine's own item reason, never a stronger one,
 * with the name it needs. A song whose reason describes only the whole mix, or whose name is unknown,
 * gets none.
 */
internal suspend fun homeWhys(
    shelf: Shelf,
    songIds: List<String>,
    taste: TasteEngine,
    nowMs: Long,
): Map<String, SongWhy> {
    val byId = HashMap<String, QueueItem>()
    for (item in shelf.items) item.track.youtubeId?.let { if (it !in byId) byId[it] = item }
    val out = LinkedHashMap<String, SongWhy>()
    for (id in songIds) {
        val reason = byId[id]?.reason ?: continue
        if (reason.shelfLevel) continue
        val subject = taste.subjectOf(reason)
        if (subject == null && reason.needsSubject) continue
        val sinceDays = (reason as? Reason.Rediscover)?.let { ((nowMs - it.lastPlayedMs) / DAY_MS).toInt().coerceAtLeast(0) }
        out[id] = SongWhy(PlayPlace.HOME_TURTLE, reason, subject, sinceDays = sinceDays, canDismiss = true)
    }
    return out
}

/** False for the reasons that can be said without a name ("From your taste", "Not played in N days"). */
internal val Reason.needsSubject: Boolean
    get() = this !is Reason.FromYourTaste && this !is Reason.Rediscover

/** Shelf-level reasons describe a whole mix, never one song in it. */
internal val Reason.shelfLevel: Boolean
    get() =
        when (this) {
            is Reason.DailyMix, is Reason.RightNow, Reason.OnRepeat, Reason.NewForYou, Reason.FreshForYou, Reason.RediscoverShelf, Reason.UpNext -> true
            else -> false
        }
