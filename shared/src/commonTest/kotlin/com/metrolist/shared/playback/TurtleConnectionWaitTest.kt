package com.metrolist.shared.playback

import com.metrolist.shared.turtle.TurtleConnectionWait
import com.metrolist.shared.turtle.TurtleConnectionWait.End
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/** A song that can't start without a connection waits for one, as long as the listener wants it (HOOKS.md #100, #103). */
@OptIn(ExperimentalCoroutinesApi::class)
class TurtleConnectionWaitTest {
    private val wanted = MutableStateFlow(true)
    private val connected = MutableStateFlow(false)
    private var lookUps = 0

    /** Extra time the device slept: its timers didn't run, its clock did. */
    private var sleptMs = 0L

    private fun TestScope.wait() = TurtleConnectionWait(elapsedMs = { currentTime + sleptMs })

    private fun TestScope.find(
        wait: TurtleConnectionWait = wait(),
        lookUp: suspend () -> End<String>? = { End.Found("song") },
    ) = async {
        wait.find(wanted, connected) {
            lookUps++
            lookUp()
        }
    }

    @Test
    fun startsOnceWhenTheConnectionIsBack() =
        runTest {
            val end = find()
            advanceTimeBy(60_000)
            assertFalse(end.isCompleted)
            assertEquals(0, lookUps, "looked it up with no connection")
            connected.value = true
            runCurrent()
            assertEquals("song", assertIs<End.Found<String>>(end.await()).value)
            assertEquals(1, lookUps)
        }

    @Test
    fun aPauseWinsBeforeDuringAndTogetherWithTheConnection() =
        runTest {
            val before = find()
            advanceTimeBy(1_000)
            wanted.value = false
            runCurrent()
            connected.value = true
            assertIs<End.NotWanted>(before.await())

            wanted.value = true
            connected.value = false
            val together = find()
            advanceTimeBy(1_000)
            connected.value = true
            wanted.value = false
            assertIs<End.NotWanted>(together.await())
            assertEquals(0, lookUps)

            wanted.value = true
            val answer = CompletableDeferred<End<String>>()
            val during = find { answer.await() }
            runCurrent()
            assertEquals(1, lookUps)
            wanted.value = false
            runCurrent()
            answer.complete(End.Found("too late"))
            assertIs<End.NotWanted>(during.await())
        }

    @Test
    fun aConnectionThatComesAndGoesDoesNotStretchTheWait() =
        runTest {
            // Each time it is back only long enough for a lookup to fail.
            val end = find { null }
            var endedAt = 0L
            end.invokeOnCompletion { endedAt = currentTime }
            while (!end.isCompleted) {
                connected.value = true
                advanceTimeBy(3_000)
                connected.value = false
                advanceTimeBy(12_000)
            }
            assertIs<End.GaveUp>(end.await())
            assertEquals(TurtleConnectionWait.LIMIT_MS, endedAt)
        }

    @Test
    fun oneWaitKeepsItsLimitOverSeveralTries() =
        runTest {
            val wait = wait()
            connected.value = true
            assertIs<End.Found<String>>(find(wait).await())
            connected.value = false
            advanceTimeBy(100_000)
            assertIs<End.GaveUp>(find(wait).await())
            assertEquals(TurtleConnectionWait.LIMIT_MS, currentTime)
        }

    @Test
    fun aLookupTheConnectionFailedGetsAnotherTurn() =
        runTest {
            connected.value = true
            val end = find { if (lookUps < 3) null else End.Found("third") }
            assertEquals("third", assertIs<End.Found<String>>(end.await()).value)
        }

    @Test
    fun aSongThatCannotBeHadEndsTheWaitAtOnce() =
        runTest {
            connected.value = true
            assertIs<End.GaveUp>(find { End.GaveUp }.await())
            assertEquals(0L, currentTime)
        }

    @Test
    fun aLookupThatHangsEndsWithTheWait() =
        runTest {
            connected.value = true
            assertIs<End.GaveUp>(find { CompletableDeferred<End<String>>().await() }.await())
            assertEquals(TurtleConnectionWait.LIMIT_MS, currentTime)
        }

    /** A laptop closed on a train: the timer didn't run, but two minutes are long gone when it wakes up connected. */
    @Test
    fun wakingUpHoursLaterStartsNothing() =
        runTest {
            val end = find()
            advanceTimeBy(10_000)
            sleptMs = 3 * 3_600_000L
            connected.value = true
            assertIs<End.GaveUp>(end.await())
            assertEquals(0, lookUps)
        }

    /** The same, but the song was already being looked up: the answer is as late as the connection would have been. */
    @Test
    fun anAnswerThatComesAfterTheLimitStartsNothing() =
        runTest {
            connected.value = true
            for ((slept, inTime) in listOf(LIMIT - 1 to true, LIMIT to false, 3 * 3_600_000L to false)) {
                sleptMs = 0
                val wait = wait()
                val answer = CompletableDeferred<End<String>>()
                val end = find(wait) { answer.await() }
                runCurrent()
                sleptMs = slept
                answer.complete(End.Found("song"))
                if (inTime) assertIs<End.Found<String>>(end.await()) else assertIs<End.GaveUp>(end.await(), "after $slept ms")
            }
        }

    /** A pause during the sleep is still a pause, not a wait that ran out. */
    @Test
    fun aPauseWinsOverALateAnswer() =
        runTest {
            connected.value = true
            val answer = CompletableDeferred<End<String>>()
            val end = find { answer.await() }
            runCurrent()
            sleptMs = LIMIT
            wanted.value = false
            answer.complete(End.Found("song"))
            assertIs<End.NotWanted>(end.await())
        }

    private companion object {
        const val LIMIT = TurtleConnectionWait.LIMIT_MS
    }
}
