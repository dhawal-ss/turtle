package com.metrolist.shared.playback.ffmpeg

import java.lang.reflect.Proxy
import javax.sound.sampled.SourceDataLine
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** HOOKS.md #99: a song ends when its last sound has played, not when Windows gets round to saying so. */
class TurtleSongEndTest {
    @Test
    fun aShrinkingQueueIsStillPlayingAndAGrowingOneHasEnded() {
        val end = TurtleSongEnd()
        assertTrue(end.stillPlaying(9_000, 28_800))
        assertTrue(end.stillPlaying(9_000, 28_800))
        assertTrue(end.stillPlaying(200, 28_800))
        assertFalse(end.stillPlaying(28_800, 28_800))
    }

    @Test
    fun aCountThatWaversALittleHasNotEnded() {
        val end = TurtleSongEnd()
        for (queued in listOf(9_000, 6_000, 6_400, 3_000, 3_800)) assertTrue(end.stillPlaying(queued, 28_800))
    }

    @Test
    fun anEmptyQueueHasEnded() = assertFalse(TurtleSongEnd().stillPlaying(0, 28_800))

    @Test
    fun theEndOfASongIsNotFollowedByAWaitForWindows() {
        val line = WindowsLikeLine()
        val renderer = AudioRenderer(RATE, 2, line.proxy)
        renderer.resume()
        renderer.writePcmData(ByteArray(RATE / 10 * FRAME))
        val startedAt = System.nanoTime()
        assertTrue(renderer.drain { true })
        val afterEndMs = (System.nanoTime() - maxOf(line.endsAt, startedAt)) / 1_000_000
        renderer.close()
        assertTrue(line.endsAt > startedAt, "the sound was still playing when the wait began")
        assertTrue(afterEndMs in 0..150, "waited $afterEndMs ms after the last sound")
    }
}

private const val RATE = 48_000
private const val FRAME = 4

/** Plays in real time to nobody. Once past the end it says its buffer is full again for 200 ms, as DirectSound does. */
private class WindowsLikeLine {
    private val size = RATE * FRAME * 3 / 20
    private var open = false
    private var frames = 0L

    @Volatile
    var endsAt = 0L

    private fun available(): Int {
        val leftNs = endsAt - System.nanoTime()
        return when {
            endsAt == 0L || leftNs < -200_000_000L -> size
            leftNs < 0L -> 0
            else -> size - (leftNs * RATE / 1_000_000_000L).toInt() * FRAME
        }
    }

    val proxy =
        Proxy.newProxyInstance(SourceDataLine::class.java.classLoader, arrayOf(SourceDataLine::class.java)) { _, method, args ->
            when (method.name) {
                "open" -> null.also { open = true }
                "close" -> null.also { open = false }
                "write" -> {
                    val written = (args[2] as Int) / FRAME
                    endsAt = maxOf(endsAt, System.nanoTime()) + written * 1_000_000_000L / RATE
                    frames += written
                    args[2]
                }
                "isOpen", "isActive", "isRunning" -> open
                "getLongFramePosition" -> frames
                "getBufferSize" -> size
                "available" -> available()
                "isControlSupported" -> false
                else -> null
            }
        } as SourceDataLine
}
