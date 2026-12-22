package app.turtleplayer.events

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter

/**
 * How taste reads stored history, without ever changing or deleting it. Turning an option off restores
 * the previous reading exactly.
 *
 * - [repairLegacySkips]: a LOCAL play labelled before label versioning ([PlayEvent.labelVersion] null)
 *   that ended SKIPPED, and whose next play started for a reason the player could not classify (or is
 *   missing), is read as UNKNOWN. Older builds labelled a replaced queue or an unclassified change as a
 *   skip of the track before it; today's tracker records such a change as UNKNOWN.
 * - [ignoreThroughId]: plays with a row id up to and including this one are left out (a taste reset).
 *   Plays added later count, including imports made after the reset.
 * - [excludedSongs]: every play of these songs is left out, from any source. Values are
 *   [listeningIdentity]s, so other uploads and imported plays of the same song go with it.
 * - [excludedPlaylists]: plays tagged as started from these playlists ([playlistOf]) are left out.
 *
 * [encode] stores only the repair and the reset; the exclusions are stored apart, with what the
 * settings show of them.
 */
data class HistoryLens(
    val repairLegacySkips: Boolean = false,
    val ignoreThroughId: Long? = null,
    val excludedSongs: Set<String> = emptySet(),
    val excludedPlaylists: Set<String> = emptySet(),
) {
    val isDefault: Boolean get() = this == HistoryLens()

    /** True when some stored rows are left out, not only read differently. */
    val dropsRows: Boolean get() = ignoreThroughId != null || excludedSongs.isNotEmpty() || excludedPlaylists.isNotEmpty()

    /** Whether taste reads [e] at all. [identityOf] gives a play's song identity (see [excludedSongs]). */
    fun admits(
        e: PlayEvent,
        identityOf: (TrackMeta) -> String = ::listeningIdentity,
    ): Boolean {
        if (ignoreThroughId != null && e.id <= ignoreThroughId) return false
        if (excludedPlaylists.isNotEmpty() && playlistOf(e.surfaceDetail)?.let { it in excludedPlaylists } == true) return false
        if (excludedSongs.isNotEmpty() && identityOf(e.track) in excludedSongs) return false
        return true
    }

    /**
     * The first [count] of [events] (oldest first, as [PlayEventStore.since] returns them) as taste
     * should read them. Rows after [count] are only looked at, as successors of the rows before.
     */
    fun read(events: List<PlayEvent>, count: Int = events.size): List<PlayEvent> {
        val n = count.coerceIn(0, events.size)
        if (isDefault) return if (n == events.size) events else events.subList(0, n).toList()
        val suspect = if (repairLegacySkips) suspectLegacySkips(events) else emptySet()
        val identity = identities()
        val out = ArrayList<PlayEvent>(n)
        for (i in 0 until n) {
            val e = events[i]
            if (!admits(e, identity)) continue
            out += if (i in suspect) e.copy(endReason = EndReason.UNKNOWN) else e
        }
        return out
    }

    /** How many of [events] [read] reads as neutral instead of a skip; 0 with [repairLegacySkips] off. */
    fun repairedCount(events: List<PlayEvent>): Int =
        if (!repairLegacySkips) {
            0
        } else {
            val identity = identities()
            suspectLegacySkips(events).count { admits(events[it], identity) }
        }

    /**
     * How many of [events] each exclusion covers, keyed by the excluded song identity or playlist id.
     * A reset is not applied: the count is everything the exclusion leaves out of stored history.
     */
    fun excludedCounts(events: List<PlayEvent>): Map<String, Int> {
        if (excludedSongs.isEmpty() && excludedPlaylists.isEmpty()) return emptyMap()
        val identity = identities()
        val out = HashMap<String, Int>()
        for (e in events) {
            if (excludedPlaylists.isNotEmpty()) {
                playlistOf(e.surfaceDetail)?.takeIf { it in excludedPlaylists }?.let { out[it] = (out[it] ?: 0) + 1 }
            }
            if (excludedSongs.isNotEmpty()) {
                identity(e.track).takeIf { it in excludedSongs }?.let { out[it] = (out[it] ?: 0) + 1 }
            }
        }
        return out
    }

    // Song identities for one pass over history: a name-based identity runs the title canonicalizer, and
    // history can hold 100k rows of a few thousand songs.
    private fun identities(): (TrackMeta) -> String {
        if (excludedSongs.isEmpty()) return ::listeningIdentity
        val memo = HashMap<String, String>()
        return { meta ->
            val k = if (meta.key.scheme == TrackKey.META) meta.key.value else "${meta.key.value}\n${meta.primaryArtist}\n${meta.title}"
            memo.getOrPut(k) { listeningIdentity(meta) }
        }
    }

    /** A compact stored form of the repair and the reset; [decode] reads it back. Exclusions are not in it. */
    fun encode(): String = "repair=${if (repairLegacySkips) 1 else 0};ignoreThrough=${ignoreThroughId ?: ""}"

    companion object {
        /** The row prefix of a play started from a playlist page; see [playlistRow]. */
        const val PLAYLIST_ROW_PREFIX = "pl:"

        /** The surface-tag row for plays started from playlist [id]. */
        fun playlistRow(id: String): String = "$PLAYLIST_ROW_PREFIX$id"

        /**
         * The playlist named by the row of a play's [PlayEvent.surfaceDetail] (`<head>/<source>/<slot>/pl:<id>`);
         * null for other rows, legacy tags and untagged plays.
         */
        fun playlistOf(detail: String?): String? {
            if (detail.isNullOrEmpty()) return null
            var slash = -1
            repeat(3) {
                slash = detail.indexOf('/', slash + 1)
                if (slash < 0) return null
            }
            if (!detail.startsWith(PLAYLIST_ROW_PREFIX, slash + 1)) return null
            return detail.substring(slash + 1 + PLAYLIST_ROW_PREFIX.length).takeIf { it.isNotEmpty() }
        }

        /** The lens stored as [encode]; the default lens for null or unreadable text. */
        fun decode(text: String?): HistoryLens {
            if (text.isNullOrBlank()) return HistoryLens()
            val fields = text.split(';').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq) to part.substring(eq + 1)
            }.toMap()
            return HistoryLens(
                repairLegacySkips = fields["repair"] == "1",
                ignoreThroughId = fields["ignoreThrough"]?.toLongOrNull(),
            )
        }

        /** How many of [events] a lens with [repairLegacySkips] on would read as neutral. */
        fun legacySkipCount(events: List<PlayEvent>): Int = suspectLegacySkips(events).size

        /** Indices into [events] of legacy SKIPPED plays that are likely mislabelled (see [HistoryLens]). */
        private fun suspectLegacySkips(events: List<PlayEvent>): Set<Int> {
            val local = events.indices.filter { events[it].source == EventSource.LOCAL }
            if (local.isEmpty()) return emptySet()
            val bySlot = HashMap<Pair<String, Int>, Int>(local.size * 2)
            for (i in local) {
                val slot = events[i].sessionId to events[i].position
                if (slot !in bySlot) bySlot[slot] = i
            }
            // LOCAL plays in (startedAtMs, id) order, for successors that opened a new session.
            val ordered = local.sortedWith(compareBy({ events[it].startedAtMs }, { events[it].id }))
            val rank = HashMap<Int, Int>(ordered.size * 2).also { m -> ordered.forEachIndexed { r, i -> m[i] = r } }
            val out = HashSet<Int>()
            for (i in local) {
                val e = events[i]
                if (e.labelVersion != null || e.endReason != EndReason.SKIPPED) continue
                val next = bySlot[e.sessionId to e.position + 1]
                    ?: ordered.getOrNull(rank.getValue(i) + 1)?.takeIf { events[it].position == 0 }
                if (next == null || events[next].startReason == StartReason.UNKNOWN) out += i
            }
            return out
        }
    }
}

/**
 * [PlayEventStore] that reads history through a [HistoryLens] in [since], the read every taste, search
 * and Home signal uses, and in [newEvents], so plays the lens leaves out are not learned live either
 * (new plays are labelled now, so only the exclusions matter there). Writes and feedback pass straight
 * through; [forTrack] and [forArtist] read the stored rows as they are.
 */
class LensedPlayEventStore(
    private val inner: PlayEventStore,
    private val lens: suspend () -> HistoryLens,
) : PlayEventStore by inner {
    override suspend fun listenCounts(sinceMs: Long) =
        if (lens().isDefault) inner.listenCounts(sinceMs) else null

    override val newEvents: Flow<PlayEvent> = inner.newEvents.filter { lens().admits(it) }

    override suspend fun since(sinceMs: Long, limit: Int): List<PlayEvent> {
        val l = lens()
        if (l.isDefault) return inner.since(sinceMs, limit)
        if (limit == Int.MAX_VALUE) return l.read(inner.since(sinceMs))
        // A reset or an exclusion leaves rows out by id or song, not time, so the first [limit] stored rows
        // may all be left out while later ones count: read the whole range, then take the first [limit] that count.
        if (l.dropsRows) return l.read(inner.since(sinceMs)).take(limit)
        // One more row, so the last play's successor is visible to the repair.
        val rows = inner.since(sinceMs, limit + 1)
        return l.read(rows, count = limit)
    }

    override suspend fun forTrack(key: TrackKey, limit: Int): List<PlayEvent> = inner.forTrack(key, limit)

    override suspend fun forArtist(artist: ArtistKey, limit: Int): List<PlayEvent> = inner.forArtist(artist, limit)
}
