package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey

/**
 * What the engine learned outside the play log and must keep across restarts: the listener's
 * direct controls ("less like this", mutes, dismissed shelves, onboarding), the exploration
 * posterior, the recently recommended tracks, Home's kept shelves ([KeptShelves]) and what Weekly
 * Discovery showed in recent weeks ([WeeklyShown]). The discovery dial is persisted by the app on
 * its own and is not part of this state.
 *
 * [encode] produces a small line-based text that the app stores as it likes; [decode] never throws
 * and returns null for text it cannot read, so a damaged value costs the state, not the app. Kept
 * shelves follow the other lines under their own payload version, so unreadable shelves cost only
 * the shelves, and builds that predate them still read the rest.
 */
data class TasteState(
    val controls: UserControls = UserControls(),
    val exploration: ExplorationState = ExplorationState(),
    val recent: List<TrackKey> = emptyList(),
    val kept: List<KeptShelves> = emptyList(),
    val weeklyShown: WeeklyShown = WeeklyShown(),
) {
    fun encode(): String = buildString {
        append(VERSION)
        line("muted", controls.mutedArtists.map { it.value })
        line("boosted", controls.boostedArtists.map { it.value })
        line("lessTracks", controls.lessLikeThisTracks.map { it.value })
        line("lessArtists", controls.lessLikeThisArtists.filterKeys { PAIR !in it.value }.map { (a, n) -> "${a.value}$PAIR$n" })
        line(
            "lessTrackArtists",
            controls.lessLikeThisTrackArtists.filter { (t, a) -> PAIR !in t.value && PAIR !in a.value }.map { (t, a) -> "${t.value}$PAIR${a.value}" },
        )
        line("suppressed", controls.suppressedReasons.toList())
        line("onboarding", controls.onboardingArtists.map { it.value })
        line("mutedClusters", controls.mutedClusters.map { a -> a.centroid.joinToString(",") })
        line("boostedClusters", controls.boostedClusters.map { a -> a.centroid.joinToString(",") })
        line("exploration", listOf(exploration.alpha.toString(), exploration.beta.toString()))
        line("recent", recent.map { it.value })
        // Older builds read fields by name and skip these two.
        line("weeklyShown", weeklyShown.shown.filterKeys { PAIR !in it.value }.map { (k, p) -> "${k.value}$PAIR$p" })
        line("weeklyHeldBack", listOfNotNull(weeklyShown.heldBackPeriod?.let { "$it$PAIR${weeklyShown.heldBack}" }))
        KeptShelvesCodec.encode(kept).forEach { append('\n').append(it) }
    }

    private fun StringBuilder.line(key: String, items: List<String>) {
        append('\n').append(key).append('\t')
        items.filter { it.none { ch -> ch == '\n' || ch == '\t' || ch == ITEM } }.joinTo(this, ITEM.toString())
    }

    companion object {
        private const val VERSION = "turtle-taste-state 1"
        private const val ITEM = '\u001f'
        private const val PAIR = '\u001d'

        fun decode(text: String): TasteState? = runCatching {
            val lines = text.split('\n')
            if (lines.firstOrNull() != VERSION) return null
            val fields = lines.drop(1).associate { l ->
                val tab = l.indexOf('\t')
                if (tab < 0) l to emptyList() else l.substring(0, tab) to l.substring(tab + 1).split(ITEM).filter { it.isNotEmpty() }
            }
            fun items(key: String) = fields[key].orEmpty()
            // Each field is read on its own, so one unreadable value costs that value and not every
            // control the listener ever set. Before, a single bad float or a missing pair separator
            // threw out of the whole decode: every mute, every "less like this", every dismissed shelf
            // and the exploration posterior went at once, and the next play wrote the empty state back
            // over the stored text, which made one damaged character permanent.
            fun anchors(key: String) = items(key).mapNotNull { a ->
                val parts = a.split(',').map { it.toFloatOrNull() }
                if (parts.isEmpty() || parts.any { it == null || !it.isFinite() }) null else ClusterAnchor(parts.filterNotNull())
            }
            // A key without its scheme would throw in TrackKey's init and cost the whole state.
            val lessTracks = items("lessTracks").mapNotNullTo(LinkedHashSet()) { TrackKey.parseOrNull(it) }
            val controls = UserControls(
                mutedArtists = items("muted").mapTo(LinkedHashSet(), ::ArtistKey),
                boostedArtists = items("boosted").mapTo(LinkedHashSet(), ::ArtistKey),
                lessLikeThisTracks = lessTracks,
                lessLikeThisArtists = items("lessArtists").mapNotNull { p ->
                    p.split(PAIR).takeIf { it.size == 2 }?.let { (a, n) -> n.toIntOrNull()?.let { ArtistKey(a) to it } }
                }.toMap(),
                // Absent in state from older builds; only marked tracks keep an entry.
                lessLikeThisTrackArtists = items("lessTrackArtists").mapNotNull { p ->
                    p.split(PAIR).takeIf { it.size == 2 }?.let { (t, a) -> TrackKey.parseOrNull(t)?.takeIf { it in lessTracks }?.let { it to ArtistKey(a) } }
                }.toMap(),
                suppressedReasons = items("suppressed").toSet(),
                onboardingArtists = items("onboarding").map(::ArtistKey),
                mutedClusters = anchors("mutedClusters"),
                boostedClusters = anchors("boostedClusters"),
            )
            val exploration = items("exploration").takeIf { it.size == 2 }
                ?.let { (a, b) -> ExplorationState(a.toDoubleOrNull() ?: return@let null, b.toDoubleOrNull() ?: return@let null) }
                // NaN, infinite, zero or negative parameters would make every Thompson draw throw.
                ?.takeIf { it.isUsable }
                ?: ExplorationState()
            val kept = runCatching { KeptShelvesCodec.decode(lines.drop(1)) }.getOrDefault(emptyList())
            // Absent in state from older builds; an entry that cannot be read is dropped on its own.
            val shown = items("weeklyShown").mapNotNull { p ->
                p.split(PAIR).takeIf { it.size == 2 }?.let { (k, period) ->
                    val key = TrackKey.parseOrNull(k) ?: return@let null
                    period.toLongOrNull()?.let { key to it }
                }
            }.toMap()
            val heldBack = items("weeklyHeldBack").firstOrNull()?.split(PAIR)?.takeIf { it.size == 2 }
                ?.let { (period, n) -> period.toLongOrNull()?.let { p -> n.toIntOrNull()?.let { p to it } } }
            val weeklyShown = WeeklyShown(shown, heldBack?.first, heldBack?.second ?: 0)
            TasteState(controls, exploration, items("recent").mapNotNull { TrackKey.parseOrNull(it) }, kept, weeklyShown)
        }.getOrNull()
    }
}
