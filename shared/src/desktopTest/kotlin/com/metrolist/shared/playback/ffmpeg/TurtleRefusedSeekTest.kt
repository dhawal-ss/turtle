package com.metrolist.shared.playback.ffmpeg

import org.junit.After
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sound.sampled.SourceDataLine
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When the server refuses the part a seek needs, recovery asks this player where to go on from (turtle/HOOKS.md #98). */
class TurtleRefusedSeekTest {
    private val failed = CountDownLatch(1)
    private val media = RefusingInput(javaClass.getResourceAsStream("/ffmpeg/aac-140.m4a")!!.readBytes())
    private val player =
        AudioPlayer(
            onPlaybackFailed = { _, _ -> failed.countDown() },
            rendererFactory = { rate, channels, _ -> AudioRenderer(rate, channels, silentLine(rate)) },
        )

    @After
    fun close() = player.close()

    @Test(timeout = 30_000)
    fun aRefusedSeekKeepsItsTargetUntilThePlayerIsReplaced() {
        val target = startPlaying() * 4 / 5
        media.refusing = true
        player.seekTo(target)
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        // Recovery reads the position again once a fresh stream is ready, about a second later.
        repeat(20) {
            Thread.sleep(25)
            assertEquals(target, player.getCurrentPosition())
        }
        assertEquals(AudioPlayerFailureSource.STREAM, player.failureSource)
    }

    @Test(timeout = 30_000)
    fun theLastOfSeveralRefusedSeeksWins() {
        val duration = startPlaying()
        media.refusing = true
        player.seekTo(duration * 4 / 5)
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        player.seekTo(duration * 3 / 5)
        Thread.sleep(300)
        assertEquals(duration * 3 / 5, player.getCurrentPosition())
    }

    @Test(timeout = 30_000)
    fun aRefusedSeekCanBeGivenUpForTheOldPosition() {
        val target = startPlaying() * 4 / 5
        assertFalse(player.abandonRefusedSeek())
        media.refusing = true
        player.seekTo(target)
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        while (!player.abandonRefusedSeek()) Thread.sleep(5)
        assertTrue(player.getCurrentPosition() in 100L..<target)
        assertFalse(player.abandonRefusedSeek())
    }

    /** Partway through a seek the decoder can run out of data without saying so. */
    @Test(timeout = 60_000)
    fun aRefusalPartwayThroughASeekKeepsTheTargetToo() {
        for (reads in 1..12) {
            media.readsLeft = Int.MAX_VALUE
            media.streamFailure = null
            val target = startPlaying() * 4 / 5
            media.readsLeft = reads
            player.seekTo(target)
            Thread.sleep(200)
            // A frame may start just before the target when the seek got all it needed.
            assertTrue(player.getCurrentPosition() >= target - 50, "after $reads reads: ${player.getCurrentPosition()}, wanted $target")
            player.close()
        }
    }

    @Test(timeout = 30_000)
    fun aSeekThatWorksPlaysOnFromItsTarget() {
        val target = startPlaying() / 2
        assertTrue(player.seekToAwait(target, 5_000))
        val before = player.getCurrentPosition()
        Thread.sleep(300)
        assertTrue(player.getCurrentPosition() > before, "stuck at $before")
    }

    private fun startPlaying(): Long {
        media.mediaPosition = 0L
        assertTrue(player.prepareStream(media, 0))
        player.play()
        while (player.getCurrentPosition() < 100L) Thread.sleep(5)
        return player.getDuration()
    }
}

/** A stream the server can stop serving, like an address that is no longer accepted. */
private class RefusingInput(
    private val bytes: ByteArray,
) : InputStream(),
    SeekableMediaInput,
    PlaybackPositionInput {
    @Volatile
    var refusing = false

    /** Serves this many more reads, then refuses. */
    @Volatile
    var readsLeft = Int.MAX_VALUE

    @Volatile
    override var streamFailure: Throwable? = null

    @Volatile
    override var mediaPosition = 0L
    override val mediaSize = bytes.size.toLong()

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int = readAtMediaPosition(mediaPosition, buffer, offset, length).also { if (it > 0) mediaPosition += it }

    override fun readAtMediaPosition(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (refusing || readsLeft-- <= 0) throw IOException("HTTP 403").also { streamFailure = it }
        val count = minOf(length, 1024, bytes.size - position.toInt())
        if (count <= 0) return -1
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun seekToMediaPosition(position: Long): Long = position.coerceIn(0L, mediaSize).also { mediaPosition = it }

    override fun updatePlaybackPosition(positionMs: Long) = Unit

    override fun close() = Unit
}

/** A sound card nobody hears: it takes 16-bit audio at the speed it would be played. */
internal fun silentLine(sampleRate: Int): SourceDataLine {
    var open = false
    var frames = 0L
    return Proxy.newProxyInstance(SourceDataLine::class.java.classLoader, arrayOf(SourceDataLine::class.java)) { _, method, args ->
        when (method.name) {
            "open" -> {
                open = true
                null
            }

            "close" -> {
                open = false
                null
            }

            "write" -> {
                val written = (args[2] as Int) / BYTES_PER_FRAME
                Thread.sleep(written * 1_000L / sampleRate)
                frames += written
                args[2]
            }

            "isOpen", "isActive", "isRunning" -> open
            "getLongFramePosition" -> frames
            "getBufferSize", "available" -> sampleRate
            "isControlSupported" -> false
            else -> null
        }
    } as SourceDataLine
}

private const val BYTES_PER_FRAME = 4
