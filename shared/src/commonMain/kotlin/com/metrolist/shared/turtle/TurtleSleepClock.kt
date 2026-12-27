package com.metrolist.shared.turtle

import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Time that also passes while the device sleeps. For limits that are about the listener ("no music by itself after two
 * minutes"), not about the app: timers stand still in deep sleep, and on some systems the monotonic clock does too. The
 * wall clock doesn't, but it can be set back, so the larger of the two counts. It can also be put right by the network
 * that a song waits for, which would end the wait, so where the system has a clock for this, that one counts.
 */
object TurtleSleepClock : TimeSource {
    /** Milliseconds since the device started, sleep included. */
    @Volatile var sinceStart: (() -> Long)? = null

    override fun markNow(): TimeMark {
        sinceStart?.let { now ->
            val start = now()
            return object : TimeMark {
                override fun elapsedNow(): Duration = (now() - start).milliseconds
            }
        }
        val monotonic = TimeSource.Monotonic.markNow()
        val wall = Clock.System.now()
        return object : TimeMark {
            override fun elapsedNow(): Duration = maxOf(monotonic.elapsedNow(), Clock.System.now() - wall)
        }
    }
}
