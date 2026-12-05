package app.turtleplayer.taste

import app.turtleplayer.core.TrackKey

/**
 * What Weekly Discovery showed in recent weeks, so a song the listener skimmed past and never played
 * does not come back the next Monday. [shown] maps a song identity ([SongKeys.of], so every upload
 * matches) to the week it was last shown in: the Monday's local day, as Home's weekly period.
 * [heldBack] is how many such songs the build in [heldBackPeriod] left out.
 *
 * Pure: callers pass the period. Kept on the device in [TasteState] with the other taste state.
 */
data class WeeklyShown(
    val shown: Map<TrackKey, Long> = emptyMap(),
    val heldBackPeriod: Long? = null,
    val heldBack: Int = 0,
) {
    /** Songs shown in the [holdWeeks] weeks before [period] (never [period] itself), with the week each was shown. */
    fun heldIn(period: Long, holdWeeks: Int): Map<TrackKey, Long> =
        shown.filterValues { p -> p < period && p >= period - 7L * holdWeeks }

    /**
     * [songs] shown in [period], and [heldBack] songs that build left out. Entries older than
     * [keepWeeks] weeks are dropped, and past [cap] the oldest weeks go first.
     */
    fun record(
        period: Long,
        songs: Collection<TrackKey>,
        heldBack: Int,
        keepWeeks: Int = KEEP_WEEKS,
        cap: Int = CAP,
    ): WeeklyShown {
        val next = HashMap<TrackKey, Long>(shown.size + songs.size)
        val oldest = period - 7L * keepWeeks
        for ((k, p) in shown) if (p >= oldest) next[k] = p
        for (k in songs) next[k] = maxOf(next[k] ?: Long.MIN_VALUE, period)
        return WeeklyShown(trimmed(next, cap), period, heldBack)
    }

    /** [heldBack] when this week's shelf was built here, else 0. */
    fun heldBackIn(period: Long): Int = if (heldBackPeriod == period) heldBack else 0

    /** Both memories: each song at its later week, and the newer held-back count (this one's on a tie). */
    fun merge(other: WeeklyShown, cap: Int = CAP): WeeklyShown {
        val next = HashMap(shown)
        for ((k, p) in other.shown) next[k] = maxOf(next[k] ?: Long.MIN_VALUE, p)
        val mine = heldBackPeriod
        val theirs = other.heldBackPeriod
        val keepMine = theirs == null || (mine != null && mine >= theirs)
        return WeeklyShown(
            trimmed(next, cap),
            if (keepMine) mine else theirs,
            if (keepMine) heldBack else other.heldBack,
        )
    }

    companion object {
        /** Weeks a shown song is remembered (one longer than Home holds it back). */
        const val KEEP_WEEKS = 4

        /** Songs remembered at most. */
        const val CAP = 400

        private fun trimmed(entries: Map<TrackKey, Long>, cap: Int): Map<TrackKey, Long> {
            val ordered = entries.entries.sortedWith(compareByDescending<Map.Entry<TrackKey, Long>> { it.value }.thenBy { it.key.value })
            return ordered.take(cap.coerceAtLeast(0)).associate { it.key to it.value }
        }
    }
}
