package app.turtleplayer.bridge

import androidx.room3.RoomRawQuery
import app.turtleplayer.core.Clock
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.imports.PastPlay
import app.turtleplayer.events.imports.PlayerHistoryImporter
import app.turtleplayer.events.imports.commit
import app.turtleplayer.events.imports.toReport
import app.turtleplayer.events.listeningIdentity
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.isPodcast
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Brings the listening history from upstream's own database (plays from before Turtle, and plays
 * synced from the YouTube Music account) into our event log. Upstream keeps recording its history
 * beside ours, so only plays before our first recorded play are imported. That cutoff is saved the
 * first time it is known, so deleting plays never moves it. It imports again whenever upstream gains
 * or loses plays from before Turtle (a Metrolist backup restored later), and replaces the previous
 * import when it does, leaving out songs the listener removed ([forget]) and, after a [clear],
 * everything. Upstream stores its times as UTC wall time.
 */
class MetrolistHistoryImport(
    private val database: () -> MusicDatabase,
    private val store: SqlitePlayEventStore,
    private val importer: PlayerHistoryImporter,
    private val clock: Clock = Clock.System,
    /** The zone upstream's history sync dates its buckets in. */
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
    /** True when history was imported now; false when upstream is unchanged since the last run or has nothing to import. */
    @OptIn(ExperimentalTime::class)
    suspend fun runOnce(): Boolean {
        val cutoff = cutoff()
        val before = cutoff ?: clock.nowMs()
        // Cleared history stays cleared: [clear] saves a cutoff at or before its own time.
        val clearedAt = store.pref(PREF_CLEARED)?.toLongOrNull()
        if (clearedAt != null && clearedAt >= before) return false
        val db = database()
        val (count, maxId) = upstreamMark(db, before)
        // Nothing stored either, so a backup restored later still triggers a run.
        if (count == 0L) return false
        val mark = "$count:$maxId"
        val stored = store.pref(PREF_MARK)
        if (stored == mark) return false
        val forgotten = forgotten().toHashSet()
        val forgottenKeys = forgottenKeys().toHashSet()
        // Only once Turtle has played something: before that no synced row can hold a Turtle play.
        val synced = cutoff?.let { syncedRowsFrom(it) }
        val plays = db.dao().events().first().mapNotNull { row ->
            val song = row.song.toSongItem().takeUnless { it.isPodcast } ?: return@mapNotNull null
            val atMs = row.event.timestamp.toInstant(TimeZone.UTC).toEpochMilliseconds()
            if (clearedAt != null && atMs <= clearedAt) return@mapNotNull null
            if (row.event.source == "YOUTUBE" && synced != null && (atMs >= synced.first || atMs == synced.second)) return@mapNotNull null
            val track = song.toTrackMeta()
            // By the removed keys too: upstream may have renamed the song since.
            if (track.key.value in forgottenKeys || listeningIdentity(track) in forgotten) return@mapNotNull null
            PastPlay(
                track = track,
                atMs = atMs,
                playedMs = row.event.playTime.takeIf { row.event.playTimeKnown && it > 0 },
            )
        }
        val staged = importer.stage(plays, before)
        val p = staged.preview
        // Upstream's own table is the source, and the mark changed, so it replaces the import even
        // when the range reads as shrinking (a second, older backup). Nothing to import keeps it.
        val report = if (p.canCommit) store.commit(staged) else p.toReport(committed = false)
        // Only after the run decided: a failure or cancellation before this retries on the next start.
        store.setPref(PREF_MARK, mark)
        TurtleLog.info("history: imported ${if (report.committed) report.plays else 0} earlier plays (${report.distinctTracks} songs, mark $mark)")
        return report.committed && report.plays > 0
    }

    /**
     * "Remove from your listening", before the song's plays are deleted: saves the cutoff while
     * Turtle's first play is still there, and keeps [identity] and the stored keys [keys] out of every
     * later import.
     */
    suspend fun forget(
        identity: String,
        keys: Set<String> = emptySet(),
    ) {
        cutoff()
        val ids = forgotten()
        if (identity !in ids) store.setPref(PREF_FORGOTTEN, Json.encodeToString(IDS, ids + identity))
        val saved = forgottenKeys()
        val added = keys.filterNot { it in saved }
        if (added.isNotEmpty()) store.setPref(PREF_FORGOTTEN_KEYS, Json.encodeToString(IDS, saved + added))
    }

    /** "Clear listening history", before the plays are deleted: nothing from before now is imported again. */
    suspend fun clear() {
        val now = clock.nowMs()
        if (cutoff() == null) store.setPref(PREF_CUTOFF, now.toString())
        store.setPref(PREF_CLEARED, now.toString())
    }

    /** The saved cutoff, saving Turtle's first play as it when there is one; null before Turtle has played anything. */
    private suspend fun cutoff(): Long? =
        store.pref(PREF_CUTOFF)?.toLongOrNull()
            ?: store.firstStartedAt(EventSource.LOCAL)?.also { store.setPref(PREF_CUTOFF, it.toString()) }

    private suspend fun forgotten(): List<String> =
        store.pref(PREF_FORGOTTEN)?.let { runCatching { Json.decodeFromString(IDS, it) }.getOrNull() }.orEmpty()

    private suspend fun forgottenKeys(): List<String> =
        store.pref(PREF_FORGOTTEN_KEYS)?.let { runCatching { Json.decodeFromString(IDS, it) }.getOrNull() }.orEmpty()

    /**
     * Where synced rows that may hold plays from Turtle's own time start. History sync dates a row at
     * the start of its day, week, month or year bucket, so a bucket holding [cutoff] can be dated
     * before it: any week start up to six days back (the first weekday depends on the locale), the
     * month's first day, or the year's. Returns the earliest of the first three, and the year's start.
     */
    @OptIn(ExperimentalTime::class)
    private fun syncedRowsFrom(cutoff: Long): Pair<Long, Long> {
        val tz = zone()
        val day = Instant.fromEpochMilliseconds(cutoff).toLocalDateTime(tz).date
        val from = minOf(day.minus(DatePeriod(days = 6)), LocalDate(day.year, day.month, 1))
        return from.atStartOfDayIn(tz).toEpochMilliseconds() to LocalDate(day.year, Month.JANUARY, 1).atStartOfDayIn(tz).toEpochMilliseconds()
    }

    /**
     * How many upstream plays from before [before] there are, and the newest one's id. YouTube-synced
     * rows are left out: history sync re-dates them to their date bucket's start, which would change
     * the mark on every sync and drag Turtle-era plays below the cutoff.
     */
    private suspend fun upstreamMark(db: MusicDatabase, before: Long): Pair<Long, Long> {
        val dao = db.dao()
        val count = dao.historyIds(RoomRawQuery("SELECT COUNT(*) FROM event WHERE source <> 'YOUTUBE' AND timestamp < ?") { it.bindLong(1, before) }).single()
        val maxId = dao.historyIds(RoomRawQuery("SELECT COALESCE(MAX(id), 0) FROM event WHERE source <> 'YOUTUBE' AND timestamp < ?") { it.bindLong(1, before) }).single()
        return count to maxId
    }

    private companion object {
        // Replaces "metrolist_history_imported_before", so every install runs once more: restored
        // backups that the old flag skipped come in, and earlier imports get their UTC times.
        const val PREF_MARK = "metrolist_history_mark_v2"

        /** Turtle's first play, saved once; the import never reads plays from after it. */
        const val PREF_CUTOFF = "metrolist_history_cutoff"

        /** When the listener cleared their listening history: nothing from before it comes back. */
        const val PREF_CLEARED = "metrolist_history_cleared_at"

        /** The listening identities of songs the listener removed, as a JSON array. */
        const val PREF_FORGOTTEN = "metrolist_history_forgotten"

        /** The stored track keys removed with those songs, as a JSON array; older installs saved identities only. */
        const val PREF_FORGOTTEN_KEYS = "metrolist_history_forgotten_keys"

        val IDS = ListSerializer(String.serializer())
    }
}
