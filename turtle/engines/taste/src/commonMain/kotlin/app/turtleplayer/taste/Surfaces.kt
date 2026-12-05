package app.turtleplayer.taste

/** Home and player surfaces. The UI maps each kind and [Reason] to localized text. Persisted by name in [TasteState]; never rename. */
enum class ShelfKind {
    /** Autoplay / Up Next: session model, re-ranked on every play event. */
    UP_NEXT,
    /**
     * One per taste cluster, about 70% familiar. Without vectors (no clusters): up to three artist
     * mixes ([Reason.DailyMix.seedArtist] set), about 60% familiar. Refresh daily.
     */
    DAILY_MIX,
    /**
     * "Because you replayed / liked / listened to X": tracks like one they keep coming back to.
     * Without a vector for X it is built from X's upstream radio plus their own tracks. Refresh daily.
     */
    MORE_LIKE,
    /**
     * Never-heard tracks only, collaborative filtering plus sound; without vectors, from the upstream
     * radios of their top tracks, never-heard artists first. Refresh Mondays.
     */
    WEEKLY_DISCOVERY,
    /** New releases from affinity artists. Refresh daily. */
    FRESH_FOR_YOU,
    /** Loved but unheard for 60+ days. Refresh daily. */
    REDISCOVER,
    /** Radio from any seed track or artist. On demand. */
    RADIO,
    /** Their most-finished tracks of the last 30 days, all familiar ([Reason.OnRepeat]). Needs no vectors. Refresh daily. */
    ON_REPEAT,
    /**
     * Artists the listener plays more at this time of day and kind of day than at other times
     * ([Reason.RightNow]). Familiar-led, about 30% unheard tracks by the same artists. Kept per day
     * part (local day x hour bucket), not saved; hidden when too few artists clear the bar.
     */
    RIGHT_NOW,
}

/**
 * A coarse time of week: [app.turtleplayer.events.PlayContext.hourBucket] (0 night 0-5 h, 1 morning
 * 6-11 h, 2 afternoon 12-17 h, 3 evening 18-23 h) and weekday or weekend ([AffinityWeights.weekendDays]).
 */
data class DayPart(val hourBucket: Int, val weekend: Boolean)

/**
 * A shelf of recommendations with its typed reason ("Because you replayed X"). Every item carries
 * its own reason too. Pass [lessLikeThis] (or an item's) to [TasteEngine.lessLikeThis].
 */
data class Shelf(
    /** Stable within a refresh, e.g. `daily_mix:0`; use for UI keys and caching. */
    val id: String,
    val kind: ShelfKind,
    val reason: Reason,
    val items: List<QueueItem>,
) {
    val lessLikeThis: LessLikeThis get() = LessLikeThis.ForReason(reason)
}

val QueueItem.lessLikeThis: LessLikeThis get() = LessLikeThis.Track(key, track.artistKey)

/**
 * How long a home shelf stays as built, as in Spotify: mixes are the day's mixes, discovery is the
 * week's. Kept shelves still drop tracks the listener marks "less like this" or artists they mute.
 * On repeat is not listed: it follows the listening live. Persisted by name in [TasteState]; never
 * rename.
 */
enum class ShelfCadence(val weekly: Boolean) {
    /** Daily Mixes (artist mixes without vectors). */
    DAILY(false),
    DAILY_MORE_LIKE(false),
    DAILY_FRESH(false),
    DAILY_REDISCOVER(false),
    /** Weekly Discovery, Monday to Sunday in the listener's time zone. */
    WEEKLY(true),
}
