package app.turtleplayer.bridge

import com.metrolist.shared.youtube.playback.PlaybackEventLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * A playback flight recorder kept on the device: upstream's playback events, our own log lines and
 * the platform's signals (screen, charger, Bluetooth and audio devices, network, why the app last
 * exited). Problems that happen away from a computer, like music stopping in the car, can then be
 * read back afterwards. The file is capped and rotated and stays on the device: on Android it lives
 * in `no_backup/`, so backups and device transfer leave it out. Nothing is written while listening
 * history is paused, and Settings > Privacy shows its size and clears it.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object DriveLog {
    private val lines = Channel<String>(capacity = BUFFERED_LINES, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val started = AtomicBoolean(false)
    private val writer = AtomicReference<DriveLogWriter?>(null)
    private val _bytes = MutableStateFlow<Long?>(null)

    /** The log's size on disk in bytes; null where this platform keeps no log (and before [start]). */
    val bytes: StateFlow<Long?> = _bytes.asStateFlow()

    /** Records one line; never throws and never blocks. Lines before [start] are kept until it runs. */
    fun line(source: String, message: String) {
        if (!supportsPlaybackDiagnostics) return
        lines.trySend("${Clock.System.now()} $source $message")
    }

    /**
     * Starts writing (idempotent): upstream's playback events, platform signals, and every line.
     * While [paused] (listening history paused) lines are dropped at the point they would be written.
     */
    fun start(
        scope: CoroutineScope,
        paused: () -> Boolean = ::listenHistoryPaused,
    ) {
        if (!started.compareAndSet(expectedValue = false, newValue = true)) return
        val sink = driveLogSink() ?: return
        val w = DriveLogWriter(sink, paused, onSize = { _bytes.value = it })
        writer.store(w)
        guarded { _bytes.value = sink.size() }
        scope.launch { w.run(lines) }
        scope.launch {
            // From the start of the buffer: the events of the service starting up matter too.
            var lastId = 0L
            var positionSamples = 0
            PlaybackEventLog.events.updates.collect { events ->
                for (event in events) {
                    if (event.id <= lastId) continue
                    lastId = event.id
                    // Upstream samples the audio position every 5 s; one in six is enough to see it move.
                    if (event.message.startsWith(POSITION_SAMPLE) && positionSamples++ % POSITION_SAMPLE_EVERY != 0) continue
                    lines.trySend(event.toLogLine().clipEvent())
                }
            }
        }
        guarded { startPlatformSignals(scope) }
        line("turtle", "drive log started")
    }

    /** Deletes the log and the lines not yet written. False where no log is kept; throws when deleting fails. */
    suspend fun clear(): Boolean {
        val w = writer.load() ?: return false
        w.clear(lines)
        return true
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("[Turtle] ERROR drive log: ${e.message}")
        }
    }

    /**
     * Stream resolutions carry kilobytes of details, so an event is clipped — but from the middle, not
     * the end. Upstream builds an event's details as its own ~37 standard keys plus the caller's, so
     * the keys that name *why* something happened come last: `outputRecoverySignal`, which says which
     * Bluetooth reason rebuilt the audio sink, was being cut off entirely, leaving a drive log that
     * could not tell an output rebuild from data starvation. The head keeps the standard keys
     * (`playerState`, `playbackPositionMs`, `bufferedPositionMs` among them) and the tail keeps the
     * caller's.
     */
    private fun String.clipEvent(): String =
        if (length <= MAX_EVENT_CHARS) this else take(MAX_EVENT_CHARS - EVENT_TAIL_CHARS) + " …… " + takeLast(EVENT_TAIL_CHARS)

    private const val BUFFERED_LINES = 2_000
    private const val POSITION_SAMPLE = "Android audio position sample"
    private const val POSITION_SAMPLE_EVERY = 6
    private const val MAX_EVENT_CHARS = 1_500
    private const val EVENT_TAIL_CHARS = 500
}

/**
 * Writes [DriveLog]'s lines in batches. While listening history is paused it writes only one marker
 * line, with no song or device in it, and a second marker when writing resumes. A [paused] that
 * throws counts as paused.
 */
@OptIn(ExperimentalTime::class)
internal class DriveLogWriter(
    private val sink: DriveLogSink,
    private val paused: () -> Boolean,
    private val clock: Clock = Clock.System,
    private val onSize: (Long) -> Unit,
) {
    private val lock = Mutex()
    private var wasPaused = false

    // Bumped by [clear] under the lock. A batch whose receive began before a clear is dropped rather
    // than written after it: a line handed to a waiting receiver is out of the channel clear drains.
    // The cost is at most the first batch after a clear.
    @Volatile private var clears = 0

    /** Writes every line received from [lines] until cancelled. */
    suspend fun run(lines: ReceiveChannel<String>) {
        val batch = ArrayList<String>()
        while (true) {
            val received = clears
            batch += lines.receive()
            while (true) batch += lines.tryReceive().getOrNull() ?: break
            val nowPaused =
                try {
                    paused()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    true
                }
            lock.withLock {
                if (received != clears) return@withLock
                try {
                    when {
                        !nowPaused -> {
                            if (wasPaused) sink.append(listOf("${clock.now()} turtle drive log resumed"))
                            sink.append(batch)
                        }
                        !wasPaused -> sink.append(listOf("${clock.now()} turtle listening history paused; drive log stopped"))
                    }
                    onSize(sink.size())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    println("[Turtle] ERROR drive log: ${e.message}")
                }
                wasPaused = nowPaused
            }
            batch.clear()
        }
    }

    /** Deletes the log and drops the lines [lines] still holds; exceptions reach the caller. */
    suspend fun clear(lines: ReceiveChannel<String>) {
        lock.withLock {
            clears++
            while (lines.tryReceive().isSuccess) {}
            sink.clear()
            onSize(sink.size())
        }
    }
}

/** Where [DriveLog] writes; null where there is nothing worth keeping (desktop has its own logs). */
internal interface DriveLogSink {
    fun append(lines: List<String>)

    /** Bytes on disk, the rotated file included. */
    fun size(): Long

    /** Deletes the current and the rotated file. */
    fun clear()
}

internal expect val supportsPlaybackDiagnostics: Boolean

internal expect fun driveLogSink(): DriveLogSink?

/** Registers for the platform's screen, power, audio device and network signals. */
internal expect fun startPlatformSignals(scope: CoroutineScope)
