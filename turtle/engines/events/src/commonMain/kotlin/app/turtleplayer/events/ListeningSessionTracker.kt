package app.turtleplayer.events

import app.turtleplayer.core.Clock
import app.turtleplayer.core.MINUTE_MS
import app.turtleplayer.core.TrackMeta
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Low-level facts reported by the player through the bridge. Timestamps come from [Clock]. */
sealed interface PlaybackSignal {
    data class TrackStarted(
        val track: TrackMeta,
        val reason: StartReason,
        val surface: Surface,
        val surfaceDetail: String? = null,
        val durationMs: Long? = track.durationMs,
        val shuffle: Boolean? = null,
        /**
         * Whether audio is playing when the track starts. False for a track restored paused at launch
         * or selected while paused: its clock starts at the first [PlayingChanged] (true), so idle time
         * is never counted as listening.
         */
        val playing: Boolean = true,
    ) : PlaybackSignal

    data class PlayingChanged(val playing: Boolean) : PlaybackSignal

    data class Seeked(val fromMs: Long, val toMs: Long) : PlaybackSignal

    data class DurationKnown(val durationMs: Long) : PlaybackSignal

    data class Feedback(val kind: FeedbackKind) : PlaybackSignal

    data class TrackEnded(val reason: EndReason) : PlaybackSignal

    data class ContextChanged(val device: DeviceType, val network: NetworkType) : PlaybackSignal
}

enum class FeedbackKind { LIKED, UNLIKED, ADDED_TO_PLAYLIST, LESS_LIKE_THIS }

/**
 * Where the play in progress is saved while it runs, so it survives the app being killed. The bridge
 * implements it on its database; [ListeningSessionTracker.recover] appends what was saved at startup.
 */
interface OpenPlayCheckpoint {
    /** Replaces the saved play; null clears it. */
    suspend fun save(play: PlayEvent?)

    /** The saved play, if any, and clears it. */
    suspend fun take(): PlayEvent?
}

/**
 * A checkpoint kept in the same database as the plays, so storing a play and clearing its checkpoint
 * commit together: a crash between the two can neither lose the play nor store it twice.
 */
interface AtomicPlayCheckpoint : OpenPlayCheckpoint {
    /** Stores [event] (null: nothing to store) and clears the saved play, as one write. */
    suspend fun finishPlay(event: PlayEvent?)

    /** Stores what [transform] makes of the saved play (null drops it) and clears it, as one write. */
    suspend fun recoverPlay(transform: (PlayEvent) -> PlayEvent?): PlayEvent?
}

/** Resolves local hour and ISO weekday for an epoch time; the bridge supplies the device time zone. */
fun interface LocalTimeResolver {
    fun hourAndWeekday(epochMs: Long): Pair<Int, Int>

    companion object {
        /** UTC with a fixed offset; adequate for imports where the zone is unknown. */
        fun fixedOffset(offsetMs: Long = 0): LocalTimeResolver = LocalTimeResolver { epochMs ->
            val local = epochMs + offsetMs
            val day = local.floorDiv(86_400_000L)
            val hour = (local.mod(86_400_000L) / 3_600_000L).toInt()
            // 1970-01-01 was a Thursday (ISO 4).
            val weekday = ((day + 3).mod(7L) + 1).toInt()
            hour to weekday
        }
    }
}

/**
 * Turns the player's signal stream into one [PlayEvent] per play.
 *
 * Plays are measured in wall-clock listening time (pauses excluded), so seeking forward does not
 * inflate `msPlayed`. A new session starts after [sessionGapMs] without playback, including a long
 * pause in the middle of a track. When a track starts while another is still open, the previous one
 * is closed with a reason inferred from how the new one started: autoplay = completed, next button =
 * skipped, picking something else (tapped) = stopped, which is neutral rather than a skip. A change
 * the player could not classify is unknown, never a skip.
 *
 * A track that never actually played (restored paused, then replaced) records nothing. Plays are
 * followed but stored only when [recording] stays true for the whole play: once history is paused at
 * any point (seen through [onHistoryPaused], a signal or a checkpoint), the open play is dropped and its
 * checkpoint cleared, even if history resumes before it ends. Explicit votes (likes, playlist adds,
 * Not interested) are stored separately by the app and are not affected.
 */
class ListeningSessionTracker(
    private val store: PlayEventStore,
    private val clock: Clock = Clock.System,
    private val time: LocalTimeResolver = LocalTimeResolver.fixedOffset(),
    private val sessionGapMs: Long = 30 * MINUTE_MS,
    private val checkpoint: OpenPlayCheckpoint? = null,
    /** False while the listener paused listening history: plays are followed but never stored. */
    private val recording: () -> Boolean = { true },
) {
    private class Open(
        val start: PlaybackSignal.TrackStarted,
        val startedAtMs: Long,
        val position: Int,
        val sessionId: String,
        var durationMs: Long?,
        /** False once history was paused at any point during the play; it is then never stored. */
        var recordable: Boolean,
        var playingSinceMs: Long? = null,
        var accumulatedMs: Long = 0,
        var seeks: Int = 0,
        var replayed: Boolean = false,
        var liked: Boolean = false,
        var addedToPlaylist: Boolean = false,
        var lessLikeThis: Boolean = false,
        var everPlayed: Boolean = false,
    ) {
        fun playedMs(now: Long): Long = accumulatedMs + (playingSinceMs?.let { now - it } ?: 0)
    }

    /** A play [handle] closed; [event] is null when it is not stored (never heard, or history paused). */
    private class Closed(val event: PlayEvent?)

    private val mutex = Mutex()

    /**
     * Serializes [checkpoint] end to end, including the save, so a stale snapshot can never land after a
     * newer one (which could resurrect a dropped play or make [recover] append a closed play twice).
     * Lock order is always [checkpointLock], then [mutex].
     */
    private val checkpointLock = Mutex()
    private var open: Open? = null
    private var sessionId: String? = null
    private var sessionPosition = 0
    private var lastActivityMs = Long.MIN_VALUE
    private var lastTrackKey: String? = null
    private var device = DeviceType.UNKNOWN
    private var network = NetworkType.UNKNOWN

    private var lastSaved: PlayEvent? = null
    private val writes = Mutex()

    /** Serialize clears with the entire close, including a possibly suspended append. */
    suspend fun forget(matching: (TrackMeta) -> Boolean): Int = writes.withLock {
        checkpointLock.withLock {
            val affected = mutex.withLock {
                open?.takeIf { matching(it.start.track) }?.also { it.recordable = false } != null
            }
            val count = store.deleteTracks(matching)
            if (affected) {
                if (checkpoint !is AtomicPlayCheckpoint) checkpoint?.save(null)
                lastSaved = null
            }
            count
        }
    }

    suspend fun clearHistory(): Int = writes.withLock {
        checkpointLock.withLock {
            mutex.withLock { open?.recordable = false }
            val count = store.deleteAllPlays()
            if (checkpoint !is AtomicPlayCheckpoint) checkpoint?.save(null)
            lastSaved = null
            count
        }
    }

    suspend fun onSignal(signal: PlaybackSignal) {
        writes.withLock {
            val closed = mutex.withLock { handle(signal, clock.nowMs()) } ?: return
            if (checkpoint is AtomicPlayCheckpoint) {
                checkpointLock.withLock {
                    checkpoint.finishPlay(closed.event)
                    lastSaved = null
                }
            } else {
                closed.event?.let { store.append(it) }
                checkpointLock.withLock {
                    checkpoint?.save(null)
                    lastSaved = null
                }
            }
        }
    }

    /** Saves the play in progress (if it has been heard) through [checkpoint]; call every few seconds. */
    suspend fun checkpoint() {
        val cp = checkpoint ?: return
        checkpointLock.withLock {
            val provisional = mutex.withLock {
                val o = open ?: return@withLock null
                val now = clock.nowMs()
                if (!recording()) o.recordable = false
                if (o.recordable && o.playedMs(now) >= MIN_CHECKPOINT_MS) event(o, EndReason.STOPPED, now) else null
            }
            if (provisional != lastSaved) {
                cp.save(provisional)
                lastSaved = provisional
            }
        }
    }

    /**
     * Listening history was paused: the open play is never stored, even if history resumes before it
     * ends, and its saved checkpoint is cleared right away.
     */
    suspend fun onHistoryPaused() {
        writes.withLock {
            checkpointLock.withLock {
                mutex.withLock { open?.recordable = false }
                // A privacy action clears even a checkpoint left by a previous process.
                checkpoint?.save(null)
                lastSaved = null
            }
        }
    }

    /**
     * Appends the play that was in progress when the app last stopped (saved by [checkpoint]) as
     * STOPPED, or COMPLETED when it had been heard nearly to the end. Call once at startup. Dropped
     * (but still cleared) when listening history is paused by then.
     */
    suspend fun recover(): PlayEvent? = writes.withLock {
        checkpointLock.withLock {
            fun restored(saved: PlayEvent): PlayEvent? {
                if (!recording()) return null
                val finished = (saved.completion ?: 0f) >= COMPLETED_SHARE
                return saved.copy(endReason = if (finished) EndReason.COMPLETED else EndReason.STOPPED)
            }
            lastSaved = null
            if (checkpoint is AtomicPlayCheckpoint) checkpoint.recoverPlay(::restored)
            else checkpoint?.take()?.let(::restored)?.also { store.append(it) }
        }
    }

    /** Closes the open play, e.g. when the app is shutting down. */
    suspend fun flush(reason: EndReason = EndReason.STOPPED) = onSignal(PlaybackSignal.TrackEnded(reason))

    private fun handle(signal: PlaybackSignal, now: Long): Closed? {
        val current = open
        // Any signal seen while history is paused latches the drop of the open play.
        if (!recording()) current?.recordable = false
        return when (signal) {
            is PlaybackSignal.TrackStarted -> {
                val closed = current?.let { close(it, inferEnd(it, signal.reason, now), now) }
                if (sessionId == null || now - lastActivityMs > sessionGapMs) {
                    sessionId = "s$now"
                    sessionPosition = 0
                    lastTrackKey = null
                }
                val o = Open(
                    signal, now, sessionPosition++, sessionId!!, signal.durationMs,
                    recordable = recording(),
                    playingSinceMs = if (signal.playing) now else null,
                    everPlayed = signal.playing,
                )
                o.replayed = lastTrackKey == signal.track.key.value
                open = o
                lastActivityMs = now
                closed
            }
            is PlaybackSignal.PlayingChanged -> {
                // Resuming after a long pause starts a new session with the next track.
                if (signal.playing && lastActivityMs != Long.MIN_VALUE && now - lastActivityMs > sessionGapMs) sessionId = null
                if (current != null) {
                    if (signal.playing && current.playingSinceMs == null) {
                        current.everPlayed = true
                        current.playingSinceMs = now
                    } else if (!signal.playing && current.playingSinceMs != null) {
                        current.accumulatedMs += now - current.playingSinceMs!!
                        current.playingSinceMs = null
                    }
                }
                lastActivityMs = now
                null
            }
            is PlaybackSignal.Seeked -> {
                current?.let {
                    it.seeks++
                    // Jumping back to the start of a track that was mostly heard is a replay.
                    val dur = it.durationMs
                    if (signal.toMs < 5_000 && dur != null && signal.fromMs > dur / 2) it.replayed = true
                }
                null
            }
            is PlaybackSignal.DurationKnown -> {
                current?.durationMs = signal.durationMs
                null
            }
            is PlaybackSignal.Feedback -> {
                current?.let {
                    when (signal.kind) {
                        FeedbackKind.LIKED -> it.liked = true
                        FeedbackKind.UNLIKED -> it.liked = false
                        FeedbackKind.ADDED_TO_PLAYLIST -> it.addedToPlaylist = true
                        FeedbackKind.LESS_LIKE_THIS -> it.lessLikeThis = true
                    }
                }
                null
            }
            is PlaybackSignal.TrackEnded -> {
                lastActivityMs = now
                current?.let { close(it, signal.reason, now) }
            }
            is PlaybackSignal.ContextChanged -> {
                device = signal.device
                network = signal.network
                null
            }
        }
    }

    private fun inferEnd(o: Open, nextReason: StartReason, now: Long): EndReason {
        val dur = o.durationMs
        val nearlyDone = dur != null && o.playedMs(now) >= dur * COMPLETED_SHARE
        return when (nextReason) {
            StartReason.AUTOPLAY -> EndReason.COMPLETED
            StartReason.USER_NEXT -> if (nearlyDone) EndReason.COMPLETED else EndReason.SKIPPED
            StartReason.USER_PREVIOUS -> EndReason.SKIPPED_BACK
            // Choosing something else to play is a change of plan, not a verdict on this track.
            StartReason.TAPPED, StartReason.REMOTE, StartReason.RESUMED -> if (nearlyDone) EndReason.COMPLETED else EndReason.STOPPED
            // Without the queue, a jump elsewhere looks the same as the next button: not evidence of a skip.
            StartReason.UNKNOWN -> if (nearlyDone) EndReason.COMPLETED else EndReason.UNKNOWN
        }
    }

    /**
     * Closes [o]. Nothing is stored when it never actually played, which is not a listening event, or
     * when history was paused at any point the tracker saw during the play.
     */
    private fun close(o: Open, reason: EndReason, now: Long): Closed {
        open = null
        if (!o.everPlayed && reason != EndReason.COMPLETED) return Closed(null)
        val stored = o.recordable && recording()
        // A play dropped while history was paused must not make the next stored play of it a replay.
        lastTrackKey = if (stored) o.start.track.key.value else null
        return Closed(if (stored) event(o, reason, now) else null)
    }

    private fun event(o: Open, reason: EndReason, now: Long): PlayEvent {
        val (hour, weekday) = time.hourAndWeekday(o.startedAtMs)
        val played = o.playedMs(now).coerceAtLeast(0)
        return PlayEvent(
            track = o.start.track,
            sessionId = o.sessionId,
            position = o.position,
            surface = o.start.surface,
            startReason = o.start.reason,
            endReason = reason,
            startedAtMs = o.startedAtMs,
            msPlayed = o.durationMs?.let { played.coerceAtMost(it) } ?: played,
            durationMs = o.durationMs,
            seeks = o.seeks,
            replayed = o.replayed,
            shuffle = o.start.shuffle,
            liked = o.liked,
            addedToPlaylist = o.addedToPlaylist,
            lessLikeThis = o.lessLikeThis,
            context = PlayContext(hour, weekday, device, network),
            surfaceDetail = o.start.surfaceDetail,
            labelVersion = PlayEvent.LABEL_VERSION,
        )
    }

    private companion object {
        /** Heard this much of a track counts as finishing it (outros are often skipped). */
        const val COMPLETED_SHARE = 0.9

        /** Less heard than this is not worth recovering after a restart. */
        const val MIN_CHECKPOINT_MS = 1_000L
    }
}
