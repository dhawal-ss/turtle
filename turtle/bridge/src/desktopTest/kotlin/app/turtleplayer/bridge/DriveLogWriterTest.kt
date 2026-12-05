package app.turtleplayer.bridge

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The drive log's writer: what reaches the file while listening history records, pauses and resumes, and on Clear. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class)
class DriveLogWriterTest {
    private class FakeSink : DriveLogSink {
        val written = mutableListOf<String>()

        override fun append(lines: List<String>) {
            written += lines
        }

        override fun size(): Long = written.sumOf { it.length + 1L }

        override fun clear() = written.clear()
    }

    private val sink = FakeSink()
    private val channel = Channel<String>(Channel.UNLIMITED)
    private val sizes = mutableListOf<Long>()
    private var paused = false
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(1_000)
        }

    private fun writer(paused: () -> Boolean = { this.paused }) = DriveLogWriter(sink, paused, clock, onSize = { sizes += it })

    private fun TestScope.started(w: DriveLogWriter = writer()): DriveLogWriter {
        backgroundScope.launch { w.run(channel) }
        runCurrent()
        return w
    }

    private fun TestScope.send(vararg lines: String) {
        lines.forEach { channel.trySend(it) }
        runCurrent()
    }

    private fun assertNoSong(vararg ids: String) {
        for (line in sink.written) {
            for (id in ids) assertTrue(id !in line, "\"$id\" written while paused: $line")
        }
    }

    @Test
    fun writesLinesWhileHistoryIsNotPaused() =
        runTest {
            started()
            val line = "heartbeat playing=true song=abc Title"
            send(line)
            assertEquals(listOf(line), sink.written)
            assertEquals(line.length + 1L, sizes.last())
        }

    @Test
    fun historyPausedWritesOnlyAStopMarkerWithNoSongIdentifiers() =
        runTest {
            paused = true
            started()
            send("heartbeat playing=true song=abc Title")
            send("heartbeat paused song=abc Title", "playback event videoId=abc Title")
            assertEquals(1, sink.written.size)
            assertTrue("drive log stopped" in sink.written.single())
            assertNoSong("abc", "Title")

            send("android audio devices added: bluetooth-a2dp \"Car Kit\"")
            assertEquals(1, sink.written.size)
            assertNoSong("abc", "Title", "Car Kit")
        }

    @Test
    fun resumingWritesAResumeMarkerThenNewLines() =
        runTest {
            paused = true
            started()
            send("heartbeat song=abc")
            paused = false
            send("heartbeat song=def")
            assertEquals(3, sink.written.size)
            assertTrue("drive log stopped" in sink.written[0])
            assertTrue("drive log resumed" in sink.written[1])
            assertEquals("heartbeat song=def", sink.written[2])
            assertNoSong("abc")
        }

    @Test
    fun linesBufferedBeforeStartAreDroppedWhenHistoryIsAlreadyPaused() =
        runTest {
            paused = true
            channel.trySend("turtle drive log started")
            channel.trySend("heartbeat song=abc Title")
            started()
            assertEquals(1, sink.written.size)
            assertTrue("drive log stopped" in sink.written.single())
            assertNoSong("abc", "Title")
        }

    @Test
    fun pausePredicateThatThrowsFailsClosed() =
        runTest {
            started(writer { error("settings") })
            send("heartbeat song=abc Title")
            assertNoSong("abc", "Title")
            assertTrue(sink.written.all { "drive log stopped" in it })
        }

    @Test
    fun clearEmptiesTheLogAndDropsUnwrittenLines() =
        runTest {
            val w = started()
            send("heartbeat song=abc")
            assertEquals(1, sink.written.size)

            // Sent but not yet written: the writer has received one and the channel holds the other when Clear runs.
            channel.trySend("heartbeat song=def")
            channel.trySend("heartbeat song=ghi")
            w.clear(channel)
            assertTrue(sink.written.isEmpty())
            assertEquals(0L, sizes.last())

            runCurrent()
            assertTrue(sink.written.isEmpty(), "lines sent before Clear were written after it: ${sink.written}")

            send("heartbeat song=jkl")
            assertEquals(listOf("heartbeat song=jkl"), sink.written)
        }
}
