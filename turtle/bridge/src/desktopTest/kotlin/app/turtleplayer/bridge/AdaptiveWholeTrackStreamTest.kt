package app.turtleplayer.bridge

import com.metrolist.shared.playback.ffmpeg.HttpRangeInputStream
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Guards the adaptive (Android and desktop audio) path of our whole-track patch to upstream's HttpRangeInputStream
 * (turtle/HOOKS.md #15): on a throttled link the background fetch stays off the player's loading
 * bursts, fetches no byte twice, and slow requests reach the playback event log for the drive log.
 */
class AdaptiveWholeTrackStreamTest {
    private val media = Random(11).nextBytes(1_500_000)
    private val ranges = mutableListOf<Pair<Long, Long>>()
    private val inFlight = AtomicInteger()
    private val maxConcurrent = AtomicInteger()

    @Volatile
    private var headerDelayMs = 0L

    // Requests starting here get failStatus after failDelayMs.
    @Volatile
    private var failStart = -1L

    @Volatile
    private var failStatus = 503

    @Volatile
    private var failDelayMs = 0L

    private val pool = Executors.newCachedThreadPool()

    // About 400 KB/s per request, served concurrently, so overlapping requests show in maxConcurrent.
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/videoplayback") { ex ->
            maxConcurrent.accumulateAndGet(inFlight.incrementAndGet()) { a, b -> maxOf(a, b) }
            val released = AtomicBoolean()

            // Before the body closes: closing it lets the keep-alive connection carry the next request.
            fun release() {
                if (released.compareAndSet(false, true)) inFlight.decrementAndGet()
            }
            try {
                val (start, end) = Regex("""bytes=(\d+)-(\d+)""").find(ex.requestHeaders.getFirst("Range"))!!
                    .destructured.let { (a, b) -> a.toLong() to minOf(b.toLong(), media.size - 1L) }
                synchronized(ranges) { ranges += start to end }
                if (start == failStart) {
                    Thread.sleep(failDelayMs)
                    release()
                    ex.sendResponseHeaders(failStatus, -1)
                    return@createContext
                }
                if (headerDelayMs > 0) Thread.sleep(headerDelayMs)
                ex.responseHeaders.add("Content-Range", "bytes $start-$end/${media.size}")
                ex.sendResponseHeaders(206, end - start + 1)
                ex.responseBody.use { out ->
                    try {
                        var p = start.toInt()
                        val last = end.toInt() + 1
                        while (p < last) {
                            val n = minOf(8 * 1024, last - p)
                            out.write(media, p, n)
                            out.flush()
                            p += n
                            if (p < last) Thread.sleep(20)
                        }
                    } finally {
                        release()
                    }
                }
            } finally {
                release()
                ex.close()
            }
        }
        setExecutor(pool)
        start()
    }

    @AfterTest
    fun stop() {
        server.stop(0)
        pool.shutdownNow()
    }

    private fun recorded(): List<Pair<Long, Long>> = synchronized(ranges) { ranges.toList() }

    private fun stream(targetMs: Long = 2_000) = HttpRangeInputStream(
        httpClient = OkHttpClient(),
        url = "http://127.0.0.1:${server.address.port}/videoplayback",
        requestHeaders = emptyMap(),
        mediaSize = media.size.toLong(),
        chunkSize = 1_048_576,
        prefetchAhead = true,
        targetRequestDurationMs = targetMs,
    )

    private fun HttpRangeInputStream.readFrom(length: Int): ByteArray {
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val n = read(out, done, length - done)
            if (n < 0) break
            done += n
        }
        return out.copyOf(done)
    }

    private fun HttpRangeInputStream.readFully(at: Long, length: Int): ByteArray {
        seekToMediaPosition(at)
        return readFrom(length)
    }

    private fun waitUntil(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(20)
        }
    }

    @Test
    fun playerReadsAloneWhileLoading() {
        stream().use { s ->
            assertContentEquals(media.copyOfRange(0, 600_000), s.readFully(0, 600_000))
            // The second request is the player's own 128 KB ramp read, not a background range it joined.
            assertEquals(listOf(0L to 65_535L, 65_536L to 196_607L), recorded().take(2))
            assertEquals(1, maxConcurrent.get(), "a background range ran while the player was loading")
        }
    }

    @Test
    fun burstyPlayerFetchesEachByteOnce() {
        stream().use { s ->
            // A resume point: the gap before it must be filled too.
            s.seekToMediaPosition(700_000)
            var at = 700_000
            while (at < media.size) {
                // Media3 loads in bursts, stopping and resuming as its buffer fills and drains.
                val burst = s.readFrom(minOf(150_000, media.size - at))
                assertContentEquals(media.copyOfRange(at, at + burst.size), burst)
                at += burst.size
                if (at < media.size) Thread.sleep(1_200)
            }
            waitUntil { inFlight.get() == 0 && recorded().sumOf { it.second - it.first + 1 } >= media.size }
            s.seekToMediaPosition(0)
            waitUntil { s.bufferedBytePosition >= media.size }

            val sorted = recorded().sortedBy { it.first }
            sorted.zipWithNext().forEach { (a, b) -> assertTrue(b.first > a.second, "bytes requested twice: $a and $b") }
            val served = sorted.sumOf { it.second - it.first + 1 }
            assertTrue(served <= media.size + 65_536L, "served $served bytes for a ${media.size}-byte track")
            assertTrue(maxConcurrent.get() <= 2, "more than one background range beside the player: ${maxConcurrent.get()}")

            // Seeks into fetched regions are served from memory.
            val requests = recorded().size
            assertContentEquals(media.copyOfRange(1_200_000, 1_250_000), s.readFully(1_200_000, 50_000))
            assertContentEquals(media.copyOfRange(300_000, 340_000), s.readFully(300_000, 40_000))
            val tail = media.size - 1000
            assertContentEquals(media.copyOfRange(tail, media.size), s.readFully(tail.toLong(), 1000))
            assertEquals(requests, recorded().size, "seeks after the whole track was fetched must not hit the network")
        }
    }

    @Test
    fun slowDemandRequestIsLogged() {
        PlaybackEventLog.clear()
        headerDelayMs = 700
        stream(targetMs = 200).use { s ->
            // The probe starts the watcher; the next read is the slow demand request it should log.
            s.readFully(0, 4096)
            assertContentEquals(media.copyOfRange(4096, 104_096), s.readFrom(100_000))
            var event: Map<String, String>? = null
            waitUntil {
                event = PlaybackEventLog.events.value.firstOrNull {
                    it.kind == PlaybackEventKind.STREAM && it.message == "HttpRange demand request slow" &&
                        it.details["range"]?.startsWith("65536-") == true
                }?.details
                event != null
            }
            val details = checkNotNull(event)
            listOf("ms", "bytes", "backgroundInFlight", "demandChunkLimit").forEach {
                assertTrue(it in details, "slow-request event lacks $it: $details")
            }
        }
    }

    private fun streamEvents(message: String, rangeStart: Long): List<Map<String, String>> =
        PlaybackEventLog.events.value
            .filter {
                it.kind == PlaybackEventKind.STREAM && it.message == message &&
                    it.details["range"]?.startsWith("$rangeStart-") == true
            }.map { it.details }

    private fun awaitStreamEvent(
        message: String,
        rangeStart: Long,
        where: (Map<String, String>) -> Boolean = { true },
    ): Map<String, String> {
        var event: Map<String, String>? = null
        waitUntil {
            event = streamEvents(message, rangeStart).firstOrNull(where)
            event != null
        }
        return checkNotNull(event)
    }

    /** A refused address stays refused: the player may ask it again, the background doesn't. */
    @Test
    fun aRefusedBackgroundRangeIsTheLastOne() {
        failStart = 196_608L
        failStatus = 403
        PlaybackEventLog.clear()
        stream().use { s ->
            assertContentEquals(media.copyOfRange(0, 196_608), s.readFully(0, 196_608))
            // Told no, not just asked: a seek before the answer drops the range unheard.
            awaitStreamEvent("HttpRange background range failed", failStart)
            // The player goes on somewhere else, chunk after chunk, with pauses the background would fill.
            val asked = recorded().size
            assertContentEquals(media.copyOfRange(700_000, 765_536), s.readFully(700_000, 65_536))
            Thread.sleep(1_500)
            assertEquals(asked + 1, recorded().size, "the background asked a refused address again: ${recorded()}")
        }
    }

    @Test
    fun failedBackgroundRangeIsLoggedAndOutageRetriesStayTimed() {
        PlaybackEventLog.clear()
        failStart = 65_536
        failDelayMs = 400
        stream(targetMs = 200).use { s ->
            s.readFully(0, 4096)
            // The idle watcher starts a background range at the player's next read position.
            waitUntil { recorded().any { it.first == 65_536L } }
            // The player reads there, joins that range and fails with it.
            assertFailsWith<IOException> { s.readFrom(65_536 - 4096 + 1000) }
            val failed = awaitStreamEvent("HttpRange background range failed", 65_536)
            assertEquals("failed", failed["bytes"])
            assertTrue("demandInFlight" in failed, "failed-range event lacks demandInFlight: $failed")

            // Out of the dead zone: the player's retry is slow, and the watcher still times it.
            failStart = -1
            headerDelayMs = 700
            assertContentEquals(media.copyOfRange(65_536, 66_536), s.readFrom(1000))
            val retry = awaitStreamEvent("HttpRange demand request slow", 65_536)
            assertEquals("false", retry["backgroundInFlight"])
        }
    }

    @Test
    fun outageRetriesAfterMedia3ReopenStayTimed() {
        PlaybackEventLog.clear()
        failStart = 65_536
        failDelayMs = 400
        stream(targetMs = 200).use { s ->
            s.readFully(0, 4096)
            waitUntil { recorded().any { it.first == 65_536L } }
            assertFailsWith<IOException> { s.readFrom(65_536 - 4096 + 1000) }
            awaitStreamEvent("HttpRange background range failed", 65_536)

            // Media3 retries by reopening its data source at the failed position (a seek to the
            // active chunk's end), then reads there by position, as SeekableMediaDataSource does.
            val buffer = ByteArray(1000)
            s.seekToMediaPosition(65_536)
            assertFailsWith<IOException> { s.readAtMediaPosition(65_536, buffer, 0, buffer.size) }
            val failedRetry = awaitStreamEvent("HttpRange demand request slow", 65_536)
            assertEquals("failed", failedRetry["bytes"])
            assertEquals("false", failedRetry["backgroundInFlight"])

            // Idle past the watcher's threshold mid-outage: the reopen did not clear its stop.
            val requests = recorded().size
            Thread.sleep(800)
            assertEquals(requests, recorded().size, "a background range started during the outage")
            assertEquals(1, streamEvents("HttpRange background range failed", 65_536).size)

            failStart = -1
            headerDelayMs = 700
            s.seekToMediaPosition(65_536)
            assertEquals(1000, s.readAtMediaPosition(65_536, buffer, 0, buffer.size))
            assertContentEquals(media.copyOfRange(65_536, 66_536), buffer)
            val retry = awaitStreamEvent("HttpRange demand request slow", 65_536) { it["bytes"] != "failed" }
            assertEquals("false", retry["backgroundInFlight"])
        }
    }
}
