package com.metrolist.shared.playback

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

@OptIn(ExperimentalCoroutinesApi::class)
class TurtleStalledSongTest {
    private val stalled = MutableStateFlow(false)
    private val connected = MutableStateFlow(true)
    private val wentOn = mutableListOf<Long>()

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

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun watched(block: suspend TestScope.() -> Unit) =
        runTest {
            backgroundScope.launch { TurtleStalledSong.watch(stalled, connected) { wentOn += currentTime } }
            runCurrent()
            block()
        }

    private companion object {
        const val PATIENCE = TurtleStalledSong.PATIENCE_MS
    }
}
