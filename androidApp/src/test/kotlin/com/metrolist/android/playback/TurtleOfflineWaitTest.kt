package com.metrolist.android.playback

import com.metrolist.shared.turtle.TurtleConnectionWait
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A song that can't start without a connection waits for one, unless the listener pauses (HOOKS.md #103). */
@OptIn(ExperimentalCoroutinesApi::class)
class TurtleOfflineWaitTest {
    private val wanted = MutableStateFlow(true)
    private val connected = MutableStateFlow(false)

    @Test
    fun goesOnWhenTheConnectionReturns() =
        runTest {
            val result = async { TurtleOfflineWait.connectionReturned(wanted, connected) }
            advanceTimeBy(90_000)
            assertFalse(result.isCompleted)
            connected.value = true
            runCurrent()
            assertTrue(result.await())
            assertEquals(90_000L, currentTime)
        }

    @Test
    fun aPauseEndsTheWaitAndTheConnectionDoesNotUndoIt() =
        runTest {
            val result = async { TurtleOfflineWait.connectionReturned(wanted, connected) }
            advanceTimeBy(5_000)
            wanted.value = false
            runCurrent()
            assertTrue(result.isCompleted)
            connected.value = true
            assertFalse(result.await())
        }

    @Test
    fun aPauseWinsWhenTheConnectionReturnsAtTheSameMoment() =
        runTest {
            val result = async { TurtleOfflineWait.connectionReturned(wanted, connected) }
            advanceTimeBy(5_000)
            connected.value = true
            wanted.value = false
            assertFalse(result.await())
        }

    @Test
    fun musicDoesNotStartByItselfLongAfterwards() =
        runTest {
            val result = async { TurtleOfflineWait.connectionReturned(wanted, connected) }
            assertFalse(result.await())
            assertEquals(TurtleOfflineWait.LIMIT_MS, currentTime)
        }

    /** A network can be there a while before it works, so the song's new try may fail and wait again. */
    @Test
    fun aTryThatFailsAgainWaitsALittleLongerEachTime() =
        runTest {
            val wait = TurtleOfflineWait()
            connected.value = true
            val triedAt = mutableListOf<Long>()
            for (request in 1L..4L) {
                assertTrue(wait.connectionReturned(request, wanted, connected, lookUpFailed = request > 1))
                triedAt += currentTime
                assertFalse(wait.isRetry(request + 1))
                wait.retriesAs(request + 1)
                assertTrue(wait.isRetry(request + 1))
            }
            assertEquals(listOf(0L, 500L, 1_500L, 3_500L), triedAt)
        }

    @Test
    fun anotherSongStartsItsOwnWait() =
        runTest {
            val wait = TurtleOfflineWait()
            connected.value = true
            assertTrue(wait.connectionReturned(1, wanted, connected))
            wait.retriesAs(2)
            assertTrue(wait.connectionReturned(2, wanted, connected, lookUpFailed = true))
            wait.retriesAs(3)
            assertFalse(wait.isRetry(4))
            val before = currentTime
            assertTrue(wait.connectionReturned(4, wanted, connected, lookUpFailed = true))
            assertEquals(500L, currentTime - before)
        }

    /** The song was found in time, but the phone slept before it could start: HOOKS.md #103. */
    @Test
    fun aSongThatIsReadyTooLateDoesNotStart() =
        runTest {
            var slept = 0L
            val wait = TurtleOfflineWait { TurtleConnectionWait(elapsedMs = { currentTime + slept }) }
            connected.value = true
            assertTrue(wait.connectionReturned(1, wanted, connected))
            wait.retriesAs(2)
            slept = TurtleOfflineWait.LIMIT_MS - 1
            assertFalse(wait.isTooLate(2))
            slept = 3 * 3_600_000L
            assertTrue(wait.isTooLate(2))
            assertFalse("another song is not late", wait.isTooLate(3))
            // Play asks for the song again, which is a request of its own.
            assertTrue(wait.connectionReturned(4, wanted, connected))
            wait.retriesAs(5)
            assertFalse(wait.isTooLate(5))
        }
}
