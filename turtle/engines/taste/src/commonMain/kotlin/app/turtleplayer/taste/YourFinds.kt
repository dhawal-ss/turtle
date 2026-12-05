package app.turtleplayer.taste

import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.TrackFeedback
import app.turtleplayer.events.TrackFeedbackKind

/** The Turtle suggestion a find was first heard through. Home mixes are grouped by shelf kind. */
enum class FindSource { UP_NEXT, INFINITY, RADIO, SMART_SHUFFLE, DAILY_MIX, MORE_LIKE, WEEKLY_DISCOVERY, FRESH_FOR_YOU, HOME_MIX }

/**
 * A song new to the listener that Turtle played them first. [saved]: liked, or saved to the library
 * or a playlist afterwards; [replayed]: played again on purpose. [heardPlays] counts the listener's
 * own heard plays of it, the first one included.
 */
data class Find(
    val identity: TrackKey,
    val track: TrackMeta,
    val source: FindSource,
    val firstHeardAtMs: Long,
    val saved: Boolean,
    val replayed: Boolean,
    val heardPlays: Int,
) {
    val kept: Boolean get() = saved || replayed
}

/** Of [tried] new songs from one source, [kept] were saved or played again. */
data class FindTally(val tried: Int, val kept: Int)

/**
 * The songs first heard through Turtle at or after [fromMs] that the listener kept, most played
 * first, out of [tried] new songs Turtle played them.
 */
data class FindsReport(
    val fromMs: Long,
    val kept: List<Find>,
    val tried: Int,
    val bySource: Map<FindSource, FindTally>,
)

/** Which Turtle suggestion an origin tag names, or null when the listener or YouTube chose the song. */
object FindSources {
    fun of(origin: PlayOrigin?): FindSource? {
        if (origin == null || origin.source == CandidateSource.LIBRARY) return null
        return when (origin.place) {
            PlayPlace.ENGINE -> FindSource.UP_NEXT
            PlayPlace.INFINITY -> FindSource.INFINITY
            // Unranked radio is YouTube's own order.
            PlayPlace.RADIO -> FindSource.RADIO.takeIf { origin.served == Served.RANKED }
            // The playlist's own songs carry no generator; only Smart Shuffle's additions do.
            PlayPlace.SMART_SHUFFLE -> FindSource.SMART_SHUFFLE.takeIf { origin.source != null }
            PlayPlace.HOME_TURTLE -> homeMix(origin.row)
            PlayPlace.SEARCH, PlayPlace.HOME_GRID, PlayPlace.HOME_RECENT, PlayPlace.HOME_YOUTUBE, PlayPlace.PLAYLIST -> null
        }
    }

    /** Shelf ids are `<shelf kind, lowercase>:<suffix>`. */
    private fun homeMix(row: String?): FindSource {
        val prefix = row?.substringBefore(':') ?: return FindSource.HOME_MIX
        return when (ShelfKind.entries.firstOrNull { it.name.lowercase() == prefix }) {
            ShelfKind.DAILY_MIX -> FindSource.DAILY_MIX
            ShelfKind.MORE_LIKE -> FindSource.MORE_LIKE
            ShelfKind.WEEKLY_DISCOVERY -> FindSource.WEEKLY_DISCOVERY
            ShelfKind.FRESH_FOR_YOU -> FindSource.FRESH_FOR_YOU
            else -> FindSource.HOME_MIX
        }
    }
}

/**
 * Counts the songs Turtle found that the listener kept, fed a page of plays at a time so a long
 * history never sits in memory at once.
 *
 * A song is one identity across uploads and imports ([SongKeys]). It is a find when its first event
 * in all of history (imports, earlier saves and the [library] snapshot included) is the listener's
 * own heard play from a Turtle suggestion ([FindSources]) at or after [fromMs], and the listener then
 * liked or saved it ([saves] of kind SAVED or ADDED_TO_PLAYLIST recorded here, or a play flagged
 * liked or added to a playlist), or played it again on purpose: a tap or Previous after the first
 * play, or a play flagged replayed (seek to start, repeat one). A surface serving it again on its own
 * does not count. A local play of 0 ms was never heard and changes nothing.
 *
 * A library entry only marks its song as known from its save time; one with no known time marks it
 * known from the start, so the count errs low rather than claiming songs Turtle did not find.
 *
 * Pages must come in start order, as `SqlitePlayEventStore.playsAfter` returns them.
 */
class YourFindsBuilder(
    private val fromMs: Long,
    saves: List<TrackFeedback>,
    library: List<SavedTrack> = emptyList(),
) {
    private class Mark(val atMs: Long, val track: TrackMeta, val evidence: Boolean)

    private class Tally(
        var track: TrackMeta,
        val source: FindSource,
        val firstHeardAtMs: Long,
        var saved: Boolean,
        var replayed: Boolean,
        var heardPlays: Int,
    )

    private val keys = SongKeys()
    private val marks: List<Mark> =
        (
            saves.filter { it.kind in SAVE_KINDS }.map { Mark(it.atMs, it.track, evidence = it.source == EventSource.LOCAL) } +
                library.map { Mark(if (it.atMs > 0) it.atMs else Long.MIN_VALUE, it.meta, evidence = false) }
        ).sortedWith(compareBy<Mark>({ it.atMs }, { it.track.key.value }))
    private var next = 0
    private val seenSongs = HashSet<TrackKey>()
    private val candidates = LinkedHashMap<TrackKey, Tally>()

    fun add(page: List<PlayEvent>): YourFindsBuilder {
        for (e in page) one(e)
        return this
    }

    fun build(): FindsReport {
        drain(null)
        val all =
            candidates.map { (identity, t) ->
                Find(identity, t.track, t.source, t.firstHeardAtMs, t.saved, t.replayed, t.heardPlays)
            }
        val kept =
            all
                .filter { it.kept }
                .sortedWith(compareByDescending<Find> { it.heardPlays }.thenByDescending { it.firstHeardAtMs }.thenBy { it.identity.value })
        val bySource = all.groupBy { it.source }.mapValues { (_, finds) -> FindTally(finds.size, finds.count { it.kept }) }
        return FindsReport(fromMs, kept, all.size, bySource)
    }

    private fun one(e: PlayEvent) {
        // A save at the same millisecond as a play comes after it.
        drain(e.startedAtMs)
        val local = e.source == EventSource.LOCAL
        if (local && e.msPlayed <= 0) return
        val identity = keys.of(e.track)
        val found = candidates[identity]
        if (found != null) {
            if (!local) return
            found.heardPlays++
            if (e.liked || e.addedToPlaylist) found.saved = true
            if (e.replayed || (e.startReason in DELIBERATE_REPLAYS && e.startedAtMs > found.firstHeardAtMs)) found.replayed = true
            if (found.track.youtubeId == null && e.track.youtubeId != null) found.track = e.track
            return
        }
        if (!seenSongs.add(identity)) return
        if (!local || e.startedAtMs < fromMs) return
        val source = FindSources.of(SurfaceTag.parse(e.surfaceDetail)) ?: return
        candidates[identity] = Tally(e.track, source, e.startedAtMs, saved = e.liked || e.addedToPlaylist, replayed = e.replayed, heardPlays = 1)
    }

    /** Applies the saves before [beforeMs], or all that are left when null. */
    private fun drain(beforeMs: Long?) {
        while (next < marks.size && (beforeMs == null || marks[next].atMs < beforeMs)) {
            val mark = marks[next++]
            val identity = keys.of(mark.track)
            seenSongs += identity
            if (mark.evidence) candidates[identity]?.saved = true
        }
    }

    private companion object {
        val SAVE_KINDS = setOf(TrackFeedbackKind.SAVED, TrackFeedbackKind.ADDED_TO_PLAYLIST)
        val DELIBERATE_REPLAYS = setOf(StartReason.TAPPED, StartReason.USER_PREVIOUS)
    }
}

/** [YourFindsBuilder] over a history held in memory, in any order. */
object YourFinds {
    fun report(
        events: List<PlayEvent>,
        feedback: List<TrackFeedback>,
        library: List<SavedTrack> = emptyList(),
        fromMs: Long = 0,
    ): FindsReport =
        YourFindsBuilder(fromMs, feedback, library)
            .add(events.sortedWith(compareBy<PlayEvent>({ it.startedAtMs }, { it.id })))
            .build()
}
