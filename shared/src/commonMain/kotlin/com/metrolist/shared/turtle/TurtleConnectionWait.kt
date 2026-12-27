package com.metrolist.shared.turtle

import com.metrolist.shared.turtle.TurtleConnectionWait.Companion.LIMIT_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * One wait for the connection, for a song that can't start without it (HOOKS.md #100 on desktop, #103 on Android).
 *
 * The listener comes first: once they don't want the song any more, the wait is over and the connection changes nothing.
 * It lasts [LIMIT_MS] from the first [find], however often the connection comes and goes, so music doesn't start by
 * itself long afterwards.
 */
class TurtleConnectionWait(
    private val limitMs: Long = LIMIT_MS,
    private val elapsedMs: () -> Long = clockThatRunsInSleep(),
) {
    sealed interface End<out T> {
        /** The song can start now. */
        class Found<T>(val value: T) : End<T>

        /** Paused, or the music belongs to another device now. */
        data object NotWanted : End<Nothing>

        /** Too late, or the connection is back and the song still can't be had. */
        data object GaveUp : End<Nothing>
    }

    private var startedAt: Long? = null
    private var pauseMs = FIRST_PAUSE_MS

    private fun leftMs(): Long {
        val now = elapsedMs()
        return limitMs - (now - (startedAt ?: now.also { startedAt = it }))
    }

    /**
     * Runs [lookUp] once there is a connection. Null from it means the connection failed it again, so it gets another
     * turn, a little later each time.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun <T> find(
        wanted: Flow<Boolean>,
        connected: Flow<Boolean>,
        lookUp: suspend () -> End<T>?,
    ): End<T> =
        withTimeoutOrNull(leftMs()) {
            // A pause during a lookup ends that too: Play starts a new one.
            wanted.distinctUntilChanged().mapLatest { if (it) search(wanted, connected, lookUp) else End.NotWanted }.first()
        } ?: End.GaveUp

    private suspend fun <T> search(
        wanted: Flow<Boolean>,
        connected: Flow<Boolean>,
        lookUp: suspend () -> End<T>?,
    ): End<T> {
        while (true) {
            // A pause counts first, also when both change at the same time.
            val online = combine(wanted, connected) { want, on -> if (want) on.takeIf { it } else false }.first { it != null }
            if (online != true) return End.NotWanted
            // Timers stand still while a device sleeps, so the time is checked again when it wakes up.
            if (leftMs() <= 0L) return End.GaveUp
            lookUp()?.let { return it }
            delay(pauseMs)
            pauseMs = (pauseMs * 2).coerceAtMost(LONGEST_PAUSE_MS)
        }
    }

    companion object {
        /** As long as `PlaybackNetworkRecovery` waits for a song that loses its connection halfway. */
        const val LIMIT_MS = 120_000L
        private const val FIRST_PAUSE_MS = 500L
        private const val LONGEST_PAUSE_MS = 8_000L

        /** The monotonic clock stops in deep sleep on some systems and the wall clock can be set back; the larger of the two does neither. */
        private fun clockThatRunsInSleep(): () -> Long {
            val monotonic = TimeSource.Monotonic.markNow()
            val wall = Clock.System.now()
            return { maxOf(monotonic.elapsedNow(), Clock.System.now() - wall).inWholeMilliseconds }
        }
    }
}
