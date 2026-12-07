package app.turtleplayer.bridge

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TvAwakeTest {
    private class FakeLock : ScreenLock {
        var held = false
        var holds = 0

        override fun hold(forMs: Long) {
            assertTrue(forMs > TvAwake.RENEW_MS, "a hold outlasts the time to its renewal")
            held = true
            holds++
        }

        override fun letGo() {
            held = false
        }
    }

    @Test
    fun holdsTheScreenOnlyWhilePlaying() = runTest {
        val playing = MutableStateFlow(false)
        val lock = FakeLock()
        val job = launch { TvAwake.whilePlaying(playing, lock) }
        runCurrent()
        assertFalse(lock.held, "nothing playing")

        playing.value = true
        runCurrent()
        assertTrue(lock.held, "playing")

        playing.value = false
        runCurrent()
        assertFalse(lock.held, "paused: the TV's own timer takes over")
        job.cancel()
    }

    @Test
    fun renewsTheHoldThroughALongListen() = runTest {
        val playing = MutableStateFlow(true)
        val lock = FakeLock()
        val job = launch { TvAwake.whilePlaying(playing, lock) }
        runCurrent()
        advanceTimeBy(3 * 60 * 60_000L)
        runCurrent()
        assertTrue(lock.held)
        assertEquals(1 + (3 * 60 * 60_000L / TvAwake.RENEW_MS).toInt(), lock.holds, "renewed every ten minutes for three hours")
        job.cancel()
    }

    @Test
    fun letsGoWhenThePlayerGoesAway() = runTest {
        val playing = MutableStateFlow(true)
        val lock = FakeLock()
        val job = launch { TvAwake.whilePlaying(playing, lock) }
        runCurrent()
        job.cancel()
        runCurrent()
        assertFalse(lock.held)
    }
}
