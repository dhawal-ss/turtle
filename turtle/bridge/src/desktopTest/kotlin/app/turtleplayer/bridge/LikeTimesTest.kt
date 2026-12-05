package app.turtleplayer.bridge

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LikeTimesTest {
    private var stored: String? = null
    private var writes = 0
    private var now = 1_000L

    private fun times() =
        LikeTimes(
            read = { stored },
            write = {
                writes++
                stored = it
            },
            nowMs = { now },
        )

    @Test
    fun existingLikesKeepTheirKnownDateAndTheRestAreDatedNow() =
        runBlocking {
            val t = times()
            assertEquals(mapOf("a" to 500L, "b" to 1_000L), t.observe(listOf("a", "b"), mapOf("a" to 500L)))
        }

    @Test
    fun onlyNewLikesGetTheNewTime() =
        runBlocking {
            val t = times()
            t.observe(listOf("a"), emptyMap())
            now = 9_000L
            assertEquals(mapOf("a" to 1_000L, "c" to 9_000L), t.observe(listOf("a", "c"), emptyMap()))
        }

    @Test
    fun anUnlikeIsForgottenSoAReLikeIsFresh() =
        runBlocking {
            val t = times()
            t.observe(listOf("a", "b"), emptyMap())
            now = 5_000L
            assertEquals(mapOf("b" to 1_000L), t.observe(listOf("b"), emptyMap()))
            now = 7_000L
            assertEquals(mapOf("a" to 7_000L, "b" to 1_000L), t.observe(listOf("a", "b"), emptyMap()))
        }

    @Test
    fun timesSurviveARestartAndAnUnchangedListIsNotWrittenAgain() =
        runBlocking {
            times().observe(listOf("a", "b"), mapOf("b" to 200L))
            val written = writes
            now = 99_000L
            val again = times()
            assertEquals(mapOf("a" to 1_000L, "b" to 200L), again.observe(listOf("a", "b"), emptyMap()))
            assertEquals(written, writes, "nothing changed, nothing written")
        }

    @Test
    fun aFailedReadIsNeverWrittenOver() =
        runBlocking {
            stored = "turtle-like-times 1\na\t100"
            var wrote = false
            val t =
                LikeTimes(
                    read = { error("database locked") },
                    write = { wrote = true },
                    nowMs = { now },
                )
            assertEquals(mapOf("a" to 1_000L), t.observe(listOf("a"), emptyMap()), "carries on in memory")
            assertEquals(false, wrote)
        }

    @Test
    fun aMalformedLineIsSkipped() =
        runBlocking {
            stored = "turtle-like-times 1\na\t100\nbroken line\nb\tnot-a-number\nc\t300"
            val t = times()
            assertEquals(mapOf("a" to 100L, "b" to 1_000L, "c" to 300L), t.observe(listOf("a", "b", "c"), emptyMap()))
        }

    @Test
    fun anIdThatWouldBreakALineIsTimedButNotSaved() =
        runBlocking {
            val t = times()
            assertEquals(mapOf("x\ty" to 1_000L), t.observe(listOf("x\ty"), emptyMap()))
            assertNull(stored, "nothing storable changed")
        }
}
