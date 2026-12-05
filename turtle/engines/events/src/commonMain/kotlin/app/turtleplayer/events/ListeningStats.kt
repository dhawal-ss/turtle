package app.turtleplayer.events

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta

/**
 * How far back a listening summary reaches, as a rolling window ending now. [days] is 0 for
 * everything stored.
 */
enum class ListeningWindow(val days: Int) {
    WEEK(7),
    FOUR_WEEKS(28),
    SIX_MONTHS(182),
    YEAR(365),
    ALL(0),
    ;

    /** The earliest play start this window covers. */
    fun startMs(nowMs: Long): Long = if (days == 0) 0L else (nowMs - days * DAY_MS).coerceAtLeast(0L)

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/**
 * One song in a summary: [listens] counts the times it was really heard ([PlayEvent.isListen]), not
 * the times it started. [track] is the representative play's metadata; see [ListeningStatsBuilder].
 * [identity] is the [listeningIdentity] its plays were grouped under, so a delete reaches all of them;
 * [storedKeys] are the stored track keys grouped there, so a delete takes exactly those.
 */
data class ListeningTrack(
    val track: TrackMeta,
    val listens: Int,
    val msPlayed: Long,
    val identity: String = listeningIdentity(track),
    val storedKeys: Set<String> = setOf(track.key.value),
)

/**
 * The identity a song is grouped under on the listening page: a `yt:` play and an imported play of
 * the same song share it, so they count as one song and are removed as one.
 */
fun listeningIdentity(meta: TrackMeta): String =
    if (meta.key.scheme == TrackKey.META) meta.key.value else TrackKey.fromMeta(meta.primaryArtist, meta.title).value

/**
 * [sampleYoutubeId] is the YouTube id of one of the artist's songs, from the stored key heard most,
 * so the bridge can find the artist's page; null when only imported plays without an id name them.
 */
data class ListeningArtist(
    val key: ArtistKey,
    val name: String,
    val listens: Int,
    val msPlayed: Long,
    val tracks: Int,
    val sampleYoutubeId: String? = null,
)

/** [sampleYoutubeId] as for [ListeningArtist]: a song of this album, for finding the album's page. */
data class ListeningAlbum(
    val key: String,
    val album: String,
    val artist: String,
    val listens: Int,
    val msPlayed: Long,
    val sampleYoutubeId: String? = null,
)

/**
 * What the listener played over one [ListeningPeriod]. Counts cover every stored play, this device's
 * and imported history alike; the end-reason figures ([labelledPlays] and below) cover only plays
 * this device recorded under the current labelling, because nothing else carries a reason we trust.
 */
data class ListeningStats(
    val period: ListeningPeriod,
    /** Every stored play that started inside the period, however briefly it played. */
    val plays: Int,
    /** Plays that count as a listen ([PlayEvent.isListen]); every count below is of these. */
    val listens: Int,
    /** Time played, including the parts of songs that were skipped. */
    val msPlayed: Long,
    val tracks: Int,
    val artists: Int,
    val albums: Int,
    val topTracks: List<ListeningTrack>,
    val topArtists: List<ListeningArtist>,
    val topAlbums: List<ListeningAlbum>,
    /** Plays per local hour, index 0..23. */
    val byHour: List<Int>,
    /** Plays per ISO weekday, index 0 = Monday. */
    val byWeekday: List<Int>,
    /** Plays per surface, largest first. */
    val bySurface: List<Pair<Surface, Int>>,
    /** Local days with at least one play. */
    val daysListened: Int,
    /**
     * Days in a row with a listen, counting back from today; 0 once a day has been missed, and 0 for
     * a calendar period that does not include today.
     */
    val streakDays: Int,
    /**
     * True when the streak runs back to the start of the window and so cannot be measured from it:
     * the real streak is at least [streakDays] and may be far longer. The UI leaves it out rather
     * than showing a number the window decided.
     */
    val streakCapped: Boolean,
    /** The listening time of the longest session in the window. */
    val longestSessionMs: Long,
    /** Plays of a song the listener had already played in the same session. */
    val repeats: Int,
    /** Plays recorded on this device under the current end-reason labelling. */
    val labelledPlays: Int,
    val skips: Int,
    val quickSkips: Int,
    val finished: Int,
    /**
     * Artists heard for the first time inside the window, across all stored history; null when it
     * was not asked for (it needs history from before the window).
     */
    val newArtists: Int?,
    val firstPlayMs: Long?,
    val lastPlayMs: Long?,
) {
    val isEmpty: Boolean get() = plays == 0

    /** Share of labelled plays that were skipped, or null without enough of them to mean anything. */
    val skipRate: Float? get() = if (labelledPlays >= MIN_LABELLED) skips.toFloat() / labelledPlays else null

    /** Share of labelled plays heard to the end, or null without enough of them. */
    val finishRate: Float? get() = if (labelledPlays >= MIN_LABELLED) finished.toFloat() / labelledPlays else null

    companion object {
        /** Below this many labelled plays, a rate says more about the sample than about the listener. */
        const val MIN_LABELLED = 20
    }
}

/**
 * Builds a [ListeningStats] from plays fed in any number of batches, so a long history can be read
 * out of storage a page at a time instead of all at once.
 *
 * Songs are grouped by name-based identity ([TrackKey.fromMeta]), not by the stored key: the same
 * song is `yt:…` when this device played it and `spotify:…` or `meta:…` when it came from an import,
 * and a split would push both halves down the ranking. The representative metadata is the one with a
 * YouTube id where there is one, so a top song stays playable; failing that, the most played.
 *
 * [dayOf] maps an epoch time to a local day number and [time] to local hour and weekday, both
 * supplied by the bridge for the device's time zone. Plays outside [fromMs] (inclusive) to [untilMs]
 * (exclusive) are ignored, so feeding a wider range than asked for is safe.
 */
class ListeningStatsBuilder(
    private val period: ListeningPeriod,
    private val fromMs: Long,
    private val untilMs: Long,
    private val nowMs: Long,
    private val dayOf: (Long) -> Long,
    private val time: LocalTimeResolver = LocalTimeResolver.fixedOffset(),
    private val topLimit: Int = DEFAULT_TOP,
) {
    /** A rolling [window] ending now. */
    constructor(
        window: ListeningWindow,
        nowMs: Long,
        dayOf: (Long) -> Long,
        time: LocalTimeResolver = LocalTimeResolver.fixedOffset(),
        topLimit: Int = DEFAULT_TOP,
    ) : this(ListeningPeriod.Rolling(window), window.startMs(nowMs), Long.MAX_VALUE, nowMs, dayOf, time, topLimit)

    private class TrackTally(var track: TrackMeta) {
        var listens = 0
        var msPlayed = 0L
        val storedKeys = HashSet<String>()
        private var hasYoutubeId = track.youtubeId != null
        private var keyListens = 0

        /** A play with a YouTube id wins; among equals, the metadata of the most played stored key. */
        fun consider(next: TrackMeta, listensOfKey: Int) {
            val offered = next.youtubeId != null
            val better = if (offered != hasYoutubeId) offered else listensOfKey > keyListens
            if (!better) return
            track = next
            hasYoutubeId = offered
            keyListens = listensOfKey
        }
    }

    /** The YouTube id of the stored key with the most listens among those that have one. */
    private class Sample {
        var id: String? = null
        private var keyListens = 0

        fun consider(
            youtubeId: String?,
            listensOfKey: Int,
        ) {
            if (youtubeId == null || listensOfKey <= keyListens) return
            id = youtubeId
            keyListens = listensOfKey
        }
    }

    private class ArtistTally(
        var name: String,
        var namePlays: Int = 0,
        var listens: Int = 0,
        var msPlayed: Long = 0L,
        val tracks: MutableSet<String> = HashSet(),
        val sample: Sample = Sample(),
    )

    private class AlbumTally(
        val album: String,
        val artist: String,
        var listens: Int = 0,
        var msPlayed: Long = 0L,
        val sample: Sample = Sample(),
    )
    private val trackTallies = HashMap<String, TrackTally>()
    private val storedKeyListens = HashMap<String, Int>()

    // Every row read from the log is a fresh TrackMeta, and each of these keys costs a regex and a
    // full Unicode normalization, so they are computed once per stored key instead of once per play.
    private val groupKeys = HashMap<String, String>()
    private val artistKeys = HashMap<String, String>()
    private val albumKeys = HashMap<String, String>()
    private val artistTallies = HashMap<String, ArtistTally>()
    private val albumTallies = HashMap<String, AlbumTally>()
    private val sessionMs = HashMap<String, Long>()
    private val days = HashSet<Long>()
    private val hours = IntArray(HOURS)
    private val weekdays = IntArray(WEEKDAYS)
    private val surfaces = HashMap<Surface, Int>()
    private val sessionTracks = HashMap<String, MutableSet<String>>()

    private var plays = 0
    private var listens = 0
    private var msPlayed = 0L
    private var repeats = 0
    private var labelledPlays = 0
    private var skips = 0
    private var quickSkips = 0
    private var finished = 0
    private var firstPlayMs: Long? = null
    private var lastPlayMs: Long? = null

    /** Adds one page of plays, in any order. */
    fun add(events: List<PlayEvent>): ListeningStatsBuilder {
        for (event in events) if (event.startedAtMs >= fromMs && event.startedAtMs < untilMs) one(event)
        return this
    }

    private fun one(event: PlayEvent) {
        plays++
        msPlayed += event.msPlayed
        firstPlayMs = firstPlayMs?.let { minOf(it, event.startedAtMs) } ?: event.startedAtMs
        lastPlayMs = lastPlayMs?.let { maxOf(it, event.startedAtMs) } ?: event.startedAtMs

        if (event.source == EventSource.LOCAL && event.labelVersion != null) {
            labelledPlays++
            if (event.endReason.isSkip) skips++
            if (event.isQuickSkip) quickSkips++
            if (event.endReason == EndReason.COMPLETED) finished++
        }

        // Everything below counts listens, not attempts: a song skipped after five seconds says what
        // the listener did not want. Ranking it as a play would put whatever autoplay keeps serving,
        // and the listener keeps skipping, at the top of their own top songs.
        if (!event.isListen) return
        listens++

        val meta = event.track
        val storedKey = meta.key.value
        val groupKey = groupKeys.getOrPut(storedKey) { listeningIdentity(meta) }
        val keyListens = (storedKeyListens[storedKey] ?: 0) + 1
        storedKeyListens[storedKey] = keyListens
        val tally = trackTallies.getOrPut(groupKey) { TrackTally(meta) }
        tally.consider(meta, keyListens)
        tally.storedKeys += storedKey
        tally.listens++
        tally.msPlayed += event.msPlayed

        val artist = artistTallies.getOrPut(artistKeys.getOrPut(storedKey) { event.artistKey.value }) { ArtistTally(meta.primaryArtist) }
        artist.listens++
        artist.msPlayed += event.msPlayed
        artist.tracks += groupKey
        artist.sample.consider(meta.youtubeId, keyListens)
        if (artist.listens > artist.namePlays && meta.primaryArtist.isNotBlank()) {
            artist.name = meta.primaryArtist
            artist.namePlays = artist.listens
        }

        val albumKey = albumKeys.getOrPut(storedKey) { meta.albumKey ?: "" }.takeIf { it.isNotEmpty() }
        val albumName = meta.album
        if (albumKey != null && albumName != null) {
            val album = albumTallies.getOrPut(albumKey) { AlbumTally(albumName, meta.primaryArtist) }
            album.listens++
            album.msPlayed += event.msPlayed
            album.sample.consider(meta.youtubeId, keyListens)
        }

        sessionMs[event.sessionId] = (sessionMs[event.sessionId] ?: 0L) + event.msPlayed
        // A replay inside one sitting, whether the player flagged it or the song simply came round again.
        val heard = sessionTracks.getOrPut(event.sessionId) { HashSet() }
        if (!heard.add(groupKey) || event.replayed) repeats++

        days += dayOf(event.startedAtMs)
        val (hour, weekday) = event.context?.let { it.hour to it.weekday } ?: time.hourAndWeekday(event.startedAtMs)
        if (hour in 0 until HOURS) hours[hour]++
        if (weekday in 1..WEEKDAYS) weekdays[weekday - 1]++
        surfaces[event.surface] = (surfaces[event.surface] ?: 0) + 1
    }

    /**
     * The summary of everything added. [newArtists] comes from the bridge, which can see all history;
     * so does [historyBeforeWindow], which says whether anything was played before the period began
     * and therefore whether a streak reaching its start is really that short.
     */
    fun build(newArtists: Int? = null, historyBeforeWindow: Boolean = false): ListeningStats {
        val rolling = (period as? ListeningPeriod.Rolling)?.window
        // A calendar period that has ended, or not begun, has no streak running into today.
        val run = if (rolling != null || nowMs in ListeningRange(fromMs, untilMs)) streak() else null
        val streak = run?.first ?: 0
        val streakCapped =
            if (rolling != null) {
                rolling.days > 0 && historyBeforeWindow && streak >= rolling.days
            } else {
                // The run reaches the period's first day and plays came before it: the period cannot measure it.
                run != null && historyBeforeWindow && run.second <= dayOf(fromMs)
            }
        return ListeningStats(
            period = period,
            plays = plays,
            listens = listens,
            msPlayed = msPlayed,
            tracks = trackTallies.size,
            artists = artistTallies.size,
            albums = albumTallies.size,
            topTracks = trackTallies.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, TrackTally>> { it.value.listens }
                        .thenByDescending { it.value.msPlayed }
                        .thenBy { it.value.track.title },
                ).take(topLimit)
                // The group key, not one recomputed from the representative metadata.
                .map { ListeningTrack(it.value.track, it.value.listens, it.value.msPlayed, identity = it.key, storedKeys = it.value.storedKeys.toSet()) },
            topArtists = artistTallies.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, ArtistTally>> { it.value.listens }
                        .thenByDescending { it.value.msPlayed }
                        .thenBy { it.value.name },
                ).take(topLimit)
                .map {
                    ListeningArtist(ArtistKey(it.key), it.value.name, it.value.listens, it.value.msPlayed, it.value.tracks.size, it.value.sample.id)
                },
            topAlbums = albumTallies.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, AlbumTally>> { it.value.listens }
                        .thenByDescending { it.value.msPlayed }
                        .thenBy { it.value.album },
                ).take(topLimit)
                .map { ListeningAlbum(it.key, it.value.album, it.value.artist, it.value.listens, it.value.msPlayed, it.value.sample.id) },
            byHour = hours.toList(),
            byWeekday = weekdays.toList(),
            bySurface = surfaces.entries.sortedWith(compareByDescending<Map.Entry<Surface, Int>> { it.value }.thenBy { it.key.name })
                .map { it.key to it.value },
            daysListened = days.size,
            streakDays = streak,
            streakCapped = streakCapped,
            longestSessionMs = sessionMs.values.maxOrNull() ?: 0L,
            repeats = repeats,
            labelledPlays = labelledPlays,
            skips = skips,
            quickSkips = quickSkips,
            finished = finished,
            newArtists = newArtists,
            firstPlayMs = firstPlayMs,
            lastPlayMs = lastPlayMs,
        )
    }

    /**
     * Days in a row ending today, with the local day the run began; null without one. Yesterday still
     * counts as the end of a live streak, so a streak is not reported as broken before the day's
     * first play; a gap before that ends it.
     */
    private fun streak(): Pair<Int, Long>? {
        if (days.isEmpty()) return null
        val today = dayOf(nowMs)
        var day = if (today in days) today else if (today - 1 in days) today - 1 else return null
        var count = 0
        while (day in days) {
            count++
            day--
        }
        return count to day + 1
    }

    companion object {
        const val DEFAULT_TOP = 50
        private const val HOURS = 24
        private const val WEEKDAYS = 7
    }
}
