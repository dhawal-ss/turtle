package app.turtleplayer.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** When each current like was first seen, in our pref table: see [LikeTimes]. */
const val PREF_LIKE_TIMES = "like_times_v1"

/**
 * When each liked song was liked, kept on the device. Upstream's like state keeps no times, and an
 * undated like would decay to nothing in taste. A like gets the song table's like date when it has
 * one, otherwise the time Turtle first sees it (so the first run stamps existing likes, and a like
 * made while the app was closed is dated when it is next opened). An unliked song is forgotten, so a
 * re-like is fresh.
 */
@OptIn(ExperimentalTime::class)
class LikeTimes(
    private val read: suspend () -> String?,
    private val write: suspend (String) -> Unit,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val lock = Mutex()
    private var times: MutableMap<String, Long>? = null

    // Set when the stored times could not be read: they are never written over this run.
    private var readOnly = false

    /** The like time of every id in [liked]; [knownDates] are the song table's like dates. */
    suspend fun observe(
        liked: Collection<String>,
        knownDates: Map<String, Long>,
    ): Map<String, Long> =
        lock.withLock {
            val map = times ?: load().also { times = it }
            val ids = liked.toHashSet()
            var changed = map.keys.retainAll(ids)
            var now: Long? = null
            for (id in ids) {
                if (id in map) continue
                map[id] = knownDates[id] ?: (now ?: nowMs().also { now = it })
                if (storable(id)) changed = true
            }
            if (changed && !readOnly) {
                try {
                    write(encode(map))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TurtleLog.error("likes: could not save like times", e)
                }
            }
            ids.associateWith { map.getValue(it) }
        }

    private suspend fun load(): MutableMap<String, Long> {
        val text =
            try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("likes: could not read like times; kept in memory this run", e)
                readOnly = true
                null
            }
        return decode(text)
    }

    internal companion object {
        private const val HEADER = "turtle-like-times 1"

        fun encode(times: Map<String, Long>): String =
            buildString {
                append(HEADER)
                for ((id, ms) in times) {
                    if (!storable(id)) continue
                    append('\n')
                    append(id)
                    append('\t')
                    append(ms)
                }
            }

        fun decode(text: String?): MutableMap<String, Long> {
            val out = LinkedHashMap<String, Long>()
            val lines = text?.split('\n') ?: return out
            if (lines.firstOrNull() != HEADER) return out
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != 2 || f[0].isEmpty()) continue
                out[f[0]] = f[1].toLongOrNull() ?: continue
            }
            return out
        }

        /** An id that would break a line is timed in memory but never saved. */
        private fun storable(id: String) = id.isNotBlank() && '\t' !in id && '\n' !in id && '\r' !in id
    }
}
