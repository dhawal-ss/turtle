package com.metrolist.shared.playback

import com.metrolist.shared.turtle.TurtleSleepClock
import com.metrolist.shared.turtle.TurtleStalledSong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class TurtleStalledSongTest {
    private val stalled = MutableStateFlow(false)
    private val connected = MutableStateFlow(true)
    private val wentOn = mutableListOf<Long>()

    /** Extra time the device slept: its timers didn't run, its clock did. */
    private var slept = Duration.ZERO

    @Test
    fun silenceWithoutAConnectionGoesOn() =
        watched {
            connected.value = false
            wait(60_000)
            assertEquals(emptyList(), wentOn, "still playing from its buffer")
            stalled.value = true
            wait(PATIENCE - 1)
            assertEquals(emptyList(), wentOn)
            wait(1)
            assertEquals(listOf(60_000 + PATIENCE), wentOn)
        }

    @Test
    fun aShortGapIsWaitedFor() =
        watched {
            repeat(5) {
                connected.value = false
                stalled.value = true
                wait(PATIENCE - 500)
                connected.value = true
                stalled.value = false
                wait(5_000)
            }
            assertEquals(emptyList(), wentOn)
        }

    @Test
    fun aSongOnItsWayIsNotLeft() =
        watched {
            stalled.value = true
            connected.value = false
            wait(PATIENCE - 500)
            connected.value = true
            wait(10_000)
            assertEquals(emptyList(), wentOn, "there is a connection")
            connected.value = false
            wait(1)
            assertEquals(1, wentOn.size, "gone again, and it has been silent long enough")
        }

    @Test
    fun itLooksAgainWhenThereWasNothingToGoOnTo() =
        watched {
            connected.value = false
            stalled.value = true
            wait(PATIENCE + 2 * TurtleStalledSong.LOOK_AGAIN_MS)
            assertEquals(3, wentOn.size)
            stalled.value = false
            wait(60_000)
            assertEquals(3, wentOn.size, "paused, or another song")
        }

    /** A laptop closed on a train: when it wakes up, the song has been silent for hours, not for ten seconds. */
    @Test
    fun wakingUpHoursLaterStartsNothing() =
        watched {
            connected.value = false
            stalled.value = true
            wait(5_000)
            slept += 3.hours
            wait(60_000)
            assertEquals(emptyList(), wentOn)
            stalled.value = false
            wait(1)
            stalled.value = true
            wait(PATIENCE)
            assertEquals(1, wentOn.size, "the next song that goes silent counts from its own start")
        }

    /** Awake with a connection that goes away again later: still hours late. */
    @Test
    fun aConnectionLostAgainAfterTheSleepStartsNothing() =
        watched {
            stalled.value = true
            wait(PATIENCE)
            slept += 3.hours
            connected.value = false
            wait(60_000)
            assertEquals(emptyList(), wentOn)
        }

    @Test
    fun silenceIsCountedFromWhenItBegan() {
        val clock = TestTimeSource()
        val silence = TurtleStalledSong.Silence(clock)
        clock += 3.hours
        assertFalse(silence.isTooLong, "it was playing")
        silence.onStalled(true)
        clock += 119.seconds
        silence.onStalled(true)
        assertFalse(silence.isTooLong)
        clock += 1.seconds
        assertTrue(silence.isTooLong)
        silence.onStalled(false)
        assertFalse(silence.isTooLong)
    }

    /** A network that comes back can put the phone's date right, which is no time spent waiting. */
    @Test
    fun theSystemsOwnClockCountsWhereThereIsOne() {
        var sinceStart = 5_000L
        TurtleSleepClock.sinceStart = { sinceStart }
        try {
            val silence = TurtleStalledSong.Silence().apply { onStalled(true) }
            sinceStart += 119_999
            assertFalse(silence.isTooLong)
            sinceStart += 1
            assertTrue(silence.isTooLong)
        } finally {
            TurtleSleepClock.sinceStart = null
        }
    }

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun watched(block: suspend TestScope.() -> Unit) =
        runTest {
            val clock =
                object : TimeSource {
                    override fun markNow(): TimeMark {
                        val start = currentTime.milliseconds + slept
                        return object : TimeMark {
                            override fun elapsedNow() = currentTime.milliseconds + slept - start
                        }
                    }
                }
            backgroundScope.launch { TurtleStalledSong.watch(stalled, connected, clock) { wentOn += currentTime } }
            runCurrent()
            block()
        }

    private companion object {
        const val PATIENCE = TurtleStalledSong.PATIENCE_MS
    }
}
