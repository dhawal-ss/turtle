package com.metrolist.shared.playback.ffmpeg

import com.metrolist.shared.network.sharedOkHttpClient
import com.metrolist.shared.playback.PlaybackHttpStatusCarrier
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.youtube.playback.PlaybackBandwidthMeter
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds

private val mediaLengthPattern = Regex("[?&]clen=([0-9]+)")
private val contentRangePattern = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+|\\*)")

private const val STARTUP_PROBE_CHUNK_SIZE = 65_536
private const val DEFAULT_CHUNK_SIZE = 4_194_304
private const val DEFAULT_STARTUP_REQUEST_TIMEOUT_MS = 15_000L
private const val DEFAULT_REQUEST_TIMEOUT_MS = 20_000L
private const val DEFAULT_ESTIMATED_MEDIA_SIZE = 100_000_000L
private const val MAX_CONCURRENT_CHUNK_REQUESTS = 3
private const val MAX_CACHED_CHUNKS = 4

// Turtle (HOOKS.md #15): audio-sized streams are fetched whole in the background and kept in memory,
// so seeks, replays and skips back are served locally. Larger (video) streams keep the bounded window.
// On adaptive streams (Android audio) a background range starts only once the player has been idle this
// long, and the watcher checks every poll interval (#15, amended 1 Dec 2026).
private const val TURTLE_WHOLE_TRACK_MAX_BYTES = 32L * 1024 * 1024
private const val TURTLE_PLAYER_IDLE_MS = 500L
private const val TURTLE_PREFETCH_POLL_MS = 100L

internal val directMediaHttpClient =
    sharedOkHttpClient
        .newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(DirectMediaRedirectInterceptor)
        .retryOnConnectionFailure(true)
        .build()

class HttpRangeInputStream(
    private val httpClient: OkHttpClient = directMediaHttpClient,
    private val url: String,
    private val requestHeaders: Map<String, String>,
    mediaSize: Long = DEFAULT_ESTIMATED_MEDIA_SIZE,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    initialChunkSize: Int? = null,
    private val startupRequestTimeoutMs: Long = DEFAULT_STARTUP_REQUEST_TIMEOUT_MS,
    private val requestTimeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    private val prefetchAhead: Boolean = false,
    private val onResponseStatus: (Int) -> Unit = {},
    private val onStreamExpired: ((Int?) -> Unit)? = null,
    private val cacheCapture: DirectPlaybackCache.Capture? = null,
    private val cacheCapturePrefetch: Boolean = false,
    private val targetRequestDurationMs: Long? = null,
) : InputStream(),
    SeekableMediaInput,
    PlaybackPositionInput {
    private val prefetchScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val chunkSemaphore = Semaphore(MAX_CONCURRENT_CHUNK_REQUESTS)
    private var position = 0L
    private val chunkCache = LinkedHashMap<Long, ByteArray>(MAX_CACHED_CHUNKS, 0.75f, true)
    private val inFlightChunks = mutableMapOf<Long, Deferred<ByteArray>>()
    private var activeChunkStart = -1L
    private var activeChunkBytes = byteArrayOf()
    private var nextDemandChunkSize = minOf(initialChunkSize ?: STARTUP_PROBE_CHUNK_SIZE, chunkSize)
    private var demandChunkLimit = if (targetRequestDurationMs != null) nextDemandChunkSize else chunkSize
    private var hasFetchedChunk = false
    private var prefetchJob: Job? = null
    private val activeCalls = mutableSetOf<Call>()
    private val createdAtMs = System.currentTimeMillis()
    private var chunkRequestCount = 0

    @Volatile
    private var streamExpired = false

    @Volatile
    private var closed = false

    @Volatile
    private var reachedEof = false

    @Volatile
    override var mediaSize: Long = mediaSize
        private set

    @Volatile
    private var failure: Throwable? = null

    init {
        require(mediaSize >= 0L) { "Direct media size cannot be negative" }
        require(chunkSize > 0) { "Direct media chunk size must be positive" }
        require(initialChunkSize == null || initialChunkSize > 0) { "Direct media initial chunk size must be positive" }
        require(startupRequestTimeoutMs > 0L) { "Direct media startup timeout must be positive" }
        require(requestTimeoutMs > 0L) { "Direct media request timeout must be positive" }
        require(targetRequestDurationMs == null || targetRequestDurationMs in 1..minOf(startupRequestTimeoutMs, requestTimeoutMs)) {
            "Direct media target request duration must be positive and within the request timeouts"
        }
        if (this.mediaSize <= 0L) {
            val clen =
                mediaLengthPattern
                    .find(url)
                    ?.groupValues
                    ?.get(1)
                    ?.toLongOrNull()
            if (clen != null && clen > 0L) {
                this.mediaSize = clen
            }
        }
        val hasPot = url.contains("&pot=") || url.contains("?pot=")
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: "unknown"
        val headerNames = requestHeaders.keys.toList()
        Logger.d(
            "HttpRange",
            "Created: host=$host mediaSize=${this.mediaSize}" +
                " chunkSize=$chunkSize hasPot=$hasPot headers=$headerNames",
        )
    }

    override val mediaPosition: Long
        get() = position

    override val bufferedBytePosition: Long
        get() =
            synchronized(this) {
                var end =
                    if (activeChunkStart >= 0L && position in activeChunkStart..(activeChunkStart + activeChunkBytes.size)) {
                        activeChunkStart + activeChunkBytes.size
                    } else {
                        position
                    }
                synchronized(chunkCache) {
                    while (true) {
                        val nextChunkBytes = chunkCache[end] ?: break
                        if (nextChunkBytes.isEmpty()) break
                        end += nextChunkBytes.size
                    }
                }
                if (mediaSize > 0L) end.coerceAtMost(mediaSize) else end
            }

    override val streamFailure: Throwable?
        get() = failure

    override fun updatePlaybackPosition(positionMs: Long) = Unit

    override fun read(): Int {
        val byte = ByteArray(1)
        return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 0xff
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        val count = readAtMediaPosition(position, buffer, offset, length)
        if (count > 0) {
            synchronized(this) {
                position += count
                if (mediaSize > 0L && position >= mediaSize) reachedEof = true
            }
        } else if (count < 0) {
            reachedEof = true
        }
        return count
    }

    override fun readAtMediaPosition(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        checkBounds(buffer, offset, length)
        check(!closed) { "Direct media stream is closed" }
        require(position >= 0L && (mediaSize <= 0L || position <= mediaSize)) {
            "Direct media read position is outside the stream"
        }
        if (length == 0) return 0
        if (mediaSize > 0L && position >= mediaSize) {
            return -1
        }

        synchronized(this) {
            val cacheOffset = (position - activeChunkStart).toInt()
            if (position in activeChunkStart until activeChunkStart + activeChunkBytes.size) {
                val count =
                    minOf(
                        length.toLong(),
                        (activeChunkBytes.size - cacheOffset).toLong(),
                        if (mediaSize > 0L) mediaSize - position else Long.MAX_VALUE,
                    ).toInt()
                if (count > 0) {
                    activeChunkBytes.copyInto(buffer, offset, cacheOffset, cacheOffset + count)
                    return count
                }
            }
        }

        val (start, bytes) = fetchChunk(position)

        synchronized(this) {
            if (closed) return -1
            activeChunkStart = start
            activeChunkBytes = bytes
            if (prefetchAhead && !closed) {
                triggerPrefetchLoop(start, bytes.size.toLong())
            }
            val cacheOffset = (position - activeChunkStart).toInt()
            val count =
                minOf(
                    length.toLong(),
                    (activeChunkBytes.size - cacheOffset).toLong(),
                    if (mediaSize > 0L) mediaSize - position else Long.MAX_VALUE,
                ).toInt()
            if (count <= 0) {
                return -1
            }
            activeChunkBytes.copyInto(buffer, offset, cacheOffset, cacheOffset + count)
            return count
        }
    }

    override fun seekToMediaPosition(position: Long): Long {
        require(position >= 0L) { "Direct media seek position cannot be negative" }
        check(!closed) { "Direct media stream is closed" }
        val bounded = if (mediaSize > 0L) position.coerceAtMost(mediaSize) else position
        synchronized(this) {
            this.position = bounded
            reachedEof = false
            if (bounded < activeChunkStart || bounded >= activeChunkStart + activeChunkBytes.size) {
                prefetchJob?.cancel()
                activeChunkBytes = byteArrayOf()
                activeChunkStart = -1L
                nextDemandChunkSize = minOf(STARTUP_PROBE_CHUNK_SIZE, chunkSize)
            }
        }
        return bounded
    }

    override fun skip(n: Long): Long {
        if (n <= 0L) return 0L
        val oldPos = position
        val target = position + n
        val bounded = if (mediaSize > 0L) minOf(target, mediaSize) else target
        seekToMediaPosition(bounded)
        return bounded - oldPos
    }

    override fun available(): Int {
        if (closed || (mediaSize > 0L && position >= mediaSize)) return 0
        val offsetInChunk = (position - activeChunkStart).toInt()
        val inChunk = (activeChunkBytes.size - offsetInChunk).coerceAtLeast(0)
        val bounded = if (mediaSize > 0L) minOf(inChunk.toLong(), mediaSize - position).toInt() else inChunk
        return bounded
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        val isCompleted = reachedEof
        cacheCapture?.close(cacheCapturePrefetch, playbackCompleted = isCompleted)
        prefetchScope.cancel()
        synchronized(activeCalls) { activeCalls.toList() }.forEach(Call::cancel)
        synchronized(inFlightChunks) {
            inFlightChunks.values.toList().forEach { it.cancel() }
            inFlightChunks.clear()
        }
        synchronized(this) {
            synchronized(chunkCache) { chunkCache.clear() }
            prefetchJob?.cancel()
            activeChunkBytes = byteArrayOf()
            activeChunkStart = -1L
        }
    }

    private suspend fun getOrDownloadChunk(
        start: Long,
        sizeToFetch: Int,
        acquirePermit: Boolean = true,
    ): ByteArray =
        coroutineScope {
            val cached = synchronized(chunkCache) { chunkCache[start] }
            if (cached != null) return@coroutineScope cached

            val candidate =
                async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                    downloadChunkSuspend(start, sizeToFetch, acquirePermit).also { putChunk(start, it) }
                }
            val deferred =
                synchronized(inFlightChunks) {
                    inFlightChunks[start]?.takeUnless { it.isCancelled } ?: candidate.also { pending ->
                        inFlightChunks[start] = pending
                        pending.invokeOnCompletion {
                            synchronized(inFlightChunks) {
                                if (inFlightChunks[start] === pending) inFlightChunks.remove(start)
                            }
                        }
                    }
                }
            if (deferred !== candidate) candidate.cancel()
            deferred.start()
            try {
                deferred.await()
            } catch (cancelled: CancellationException) {
                if (closed || !coroutineContext.isActive || deferred === candidate) throw cancelled
                getOrDownloadChunk(start, sizeToFetch, acquirePermit)
            }
        }

    private fun cachedChunkAt(position: Long): Pair<Long, ByteArray>? =
        synchronized(chunkCache) {
            val start =
                chunkCache.entries
                    .firstOrNull { (start, bytes) -> position >= start && position - start < bytes.size }
                    ?.key
                    ?: return@synchronized null
            start to checkNotNull(chunkCache[start])
        }

    private fun fetchChunk(requestedPosition: Long): Pair<Long, ByteArray> {
        cachedChunkAt(requestedPosition)?.let { return it }

        val effectiveSize =
            synchronized(this) {
                val sequential =
                    activeChunkStart >= 0L && requestedPosition == activeChunkStart + activeChunkBytes.size
                if (!sequential && hasFetchedChunk) {
                    prefetchJob?.cancel()
                    nextDemandChunkSize = minOf(STARTUP_PROBE_CHUNK_SIZE, chunkSize)
                }
                hasFetchedChunk = true
                nextDemandChunkSize = minOf(nextDemandChunkSize, demandChunkLimit)
                nextDemandChunkSize
            }
        val bytes = runBlocking { getOrDownloadChunk(requestedPosition, effectiveSize, acquirePermit = false) }
        synchronized(this) {
            if (nextDemandChunkSize == effectiveSize) {
                nextDemandChunkSize = minOf(demandChunkLimit.toLong(), effectiveSize.toLong() * 2L).toInt()
            }
        }
        return requestedPosition to bytes
    }

    private val retainsWholeTrack: Boolean
        get() = mediaSize in 1L..TURTLE_WHOLE_TRACK_MAX_BYTES

    /** The adaptive path's watcher. Not [prefetchJob], which upstream cancels on every seek. */
    private var idleWatcher: Job? = null

    /** Uncached (start, size) ranges in [from, to), split at [split] and at cached chunk edges. */
    private fun missingRanges(
        from: Long,
        to: Long,
        split: Int = chunkSize,
    ): List<Pair<Long, Int>> {
        val cached = synchronized(chunkCache) { chunkCache.entries.map { it.key to it.key + it.value.size } }.sortedBy { it.first }
        val missing = mutableListOf<Pair<Long, Int>>()
        var p = from
        while (p < to) {
            val covering = cached.firstOrNull { p >= it.first && p < it.second }
            if (covering != null) {
                p = covering.second
                continue
            }
            val end = minOf(p + split, cached.firstOrNull { it.first > p }?.first ?: to, to)
            missing += p to (end - p).toInt()
            p = end
        }
        return missing
    }

    /**
     * Turtle: download the rest of the track, then the gaps before it.
     *
     * Without an adaptive target (desktop video) this runs a few requests at a time, and two things keep it
     * off the player's path. The background ranges are split at the demand path's own adaptive limit
     * rather than at [chunkSize], and the forward ranges start one such window *after* the position the
     * player reads next, leaving that window to the player itself. That window is still fetched, last,
     * where it costs nothing: by then the player has read and cached it, and [getOrDownloadChunk] serves
     * a cached range without a request.
     *
     * Both matter because [getOrDownloadChunk] joins an in-flight range by its start offset alone and
     * ignores the caller's own size. Anchored at the next read position with a [chunkSize] split, the
     * player's small adaptive read joined a range of up to a megabyte — about a minute of audio —
     * downloading alongside two sibling ranges, and waited for all of it. On a slow link (a phone on
     * cellular in a moving car) that stalled playback for seconds a few seconds into every track, and
     * again after every skip, while a home Wi-Fi link absorbed it unnoticed.
     *
     * With an adaptive target (audio) even that shared the link four ways while the player
     * loaded, so [fetchWholeTrackWhilePlayerIdle] fetches one range at a time and only while the player
     * is idle. Its ranges start exactly at the player's next read position, so a later sequential read
     * lands on a range start or inside a cached range and no byte is downloaded twice.
     */
    private fun triggerWholeTrackPrefetch(resumeAt: Long) {
        val targetMs = targetRequestDurationMs
        if (targetMs != null) {
            // Called after every chunk change: launch nothing while the watcher runs or once the track is fully cached.
            if (idleWatcher?.isActive == true || missingRanges(0L, mediaSize).isEmpty()) return
            idleWatcher = prefetchScope.launch { fetchWholeTrackWhilePlayerIdle(targetMs) }
            return
        }
        // Turtle: once this URL has refused a range, only the player asks it for more.
        if (streamExpired) return
        val split = synchronized(this) { demandChunkLimit }
        val lead = minOf(split.toLong(), (mediaSize - resumeAt).coerceAtLeast(0L))
        val forwardFrom = resumeAt + lead
        val ranges = missingRanges(forwardFrom, mediaSize, split) + missingRanges(0L, minOf(resumeAt, mediaSize), split) +
            missingRanges(resumeAt, forwardFrom, split)
        if (ranges.isEmpty()) return
        prefetchJob =
            prefetchScope.launch {
                for (batch in ranges.chunked(MAX_CONCURRENT_CHUNK_REQUESTS)) {
                    if (closed) break
                    val ok =
                        batch
                            .map { (start, size) ->
                                async {
                                    try {
                                        getOrDownloadChunk(start, size)
                                        true
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        false
                                    }
                                }
                            }.map { it.await() }
                    // A refused range (expired URL, preview-only client) means the rest would fail too.
                    if (!ok.all { it }) break
                }
            }
    }

    /** [readAtMediaPosition] never advances [position], so the active chunk is the reliable signal. */
    private fun playerNextReadPosition(): Long =
        synchronized(this) { if (activeChunkStart >= 0L) activeChunkStart + activeChunkBytes.size else position }

    /**
     * Turtle: one background range at a time, started only after the player has made no request and
     * taken no new chunk for [TURTLE_PLAYER_IDLE_MS]. Media3 loads in bursts, so this fills the pauses
     * between them. Also logs requests slower than twice the target and failed background ranges, so the
     * drive log shows them. After a failed range it starts no new one until the player takes a new chunk,
     * but keeps timing demand reads: a failing player read starts no new watcher, so its retries need this one.
     * It outlives seeks, including Media3's reopen at the failed position before a retry: only the current
     * background range sits in [prefetchJob], so upstream's seek cancels that range and not the watcher.
     */
    private suspend fun fetchWholeTrackWhilePlayerIdle(targetMs: Long): Unit =
        coroutineScope {
            val slowMs = 2 * targetMs
            var background: Pair<Long, Int>? = null
            var backgroundJob: Deferred<Boolean>? = null
            var backgroundStartedNs = 0L
            var demandBeside = 0
            // Demand range start to (first seen, whether a background range was in flight then).
            val demandSeen = mutableMapOf<Long, Pair<Long, Boolean>>()
            var (markerStart, markerBytes) = synchronized(this@HttpRangeInputStream) { activeChunkStart to activeChunkBytes }
            var lastActivityNs = System.nanoTime()
            // Set by a failed background range; cleared when the player takes a new chunk.
            var stopped = false
            while (!closed) {
                val now = System.nanoTime()
                // Only the demand path and this loop add in-flight ranges in whole-track mode.
                val demand = synchronized(inFlightChunks) { inFlightChunks.keys.toSet() } - setOfNotNull(background?.first)
                for (start in demand) {
                    if (start in demandSeen) continue
                    demandSeen[start] = now to (backgroundJob != null)
                    if (backgroundJob != null) demandBeside++
                }
                for (start in demandSeen.keys.filter { it !in demand }) {
                    val (seenNs, besideBackground) = demandSeen.remove(start) ?: continue
                    val ms = (now - seenNs) / 1_000_000
                    if (ms > slowMs) {
                        logSlowRange("HttpRange demand request slow", start, ms, "backgroundInFlight" to besideBackground.toString())
                    }
                }
                val (activeStart, activeBytes) = synchronized(this@HttpRangeInputStream) { activeChunkStart to activeChunkBytes }
                if (demand.isNotEmpty() || activeStart != markerStart || activeBytes !== markerBytes) {
                    // A new chunk means a player read succeeded, so background ranges may resume.
                    // A seek's reset leaves no chunk and does not count.
                    if ((activeStart != markerStart || activeBytes !== markerBytes) && activeBytes.isNotEmpty()) stopped = false
                    lastActivityNs = now
                    markerStart = activeStart
                    markerBytes = activeBytes
                }
                val job = backgroundJob
                if (job != null && job.isCompleted) {
                    // Cancelled by a seek or a non-sequential read: dropped unlogged.
                    if (!job.isCancelled) {
                        val ok = job.await()
                        val ms = (now - backgroundStartedNs) / 1_000_000
                        // A player read that joined this range shows here: it leaves no demand range of its own.
                        background?.let { (start, _) ->
                            if (!ok) {
                                logSlowRange("HttpRange background range failed", start, ms, "demandInFlight" to demandBeside.toString())
                            } else if (ms > slowMs) {
                                logSlowRange("HttpRange background range slow", start, ms, "demandInFlight" to demandBeside.toString())
                            }
                        }
                        // A refused range (expired URL, preview-only client) means the rest would fail too.
                        if (!ok) stopped = true
                    }
                    background = null
                    backgroundJob = null
                }
                // Turtle: once this URL has refused a range, only the player asks it for more.
                if (!stopped && !streamExpired && backgroundJob == null && (now - lastActivityNs) / 1_000_000 >= TURTLE_PLAYER_IDLE_MS) {
                    val next = playerNextReadPosition()
                    val split = synchronized(this@HttpRangeInputStream) { demandChunkLimit }
                    val range =
                        (missingRanges(next, mediaSize, split) + missingRanges(0L, minOf(next, mediaSize), split)).firstOrNull()
                            ?: return@coroutineScope
                    background = range
                    backgroundStartedNs = now
                    demandBeside = 0
                    backgroundJob =
                        synchronized(this@HttpRangeInputStream) {
                            async {
                                try {
                                    getOrDownloadChunk(range.first, range.second)
                                    true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    false
                                }
                            }.also { prefetchJob = it }
                        }
                }
                delay(TURTLE_PREFETCH_POLL_MS.milliseconds)
            }
        }

    private fun logSlowRange(
        message: String,
        start: Long,
        ms: Long,
        extra: Pair<String, String>,
    ) {
        val bytes = synchronized(chunkCache) { chunkCache[start]?.size }
        PlaybackEventLog.info(
            PlaybackEventKind.STREAM,
            message,
            details =
                mapOf(
                    "stream" to Integer.toHexString(System.identityHashCode(this)),
                    "range" to (if (bytes != null) "$start-${start + bytes - 1}" else "$start-"),
                    "bytes" to (bytes?.toString() ?: "failed"),
                    "ms" to ms.toString(),
                    "demandChunkLimit" to synchronized(this) { demandChunkLimit }.toString(),
                    extra,
                ),
        )
    }

    private fun triggerPrefetchLoop(
        currentStart: Long,
        currentChunkLen: Long,
    ) {
        // Turtle: playback crosses chunk edges constantly; let a running whole-track fetch continue.
        if (retainsWholeTrack && prefetchJob?.isActive == true) return
        prefetchJob?.cancel()
        if (retainsWholeTrack) return triggerWholeTrackPrefetch(currentStart + currentChunkLen)
        val prefetchStarts = mutableListOf<Long>()
        var nextStart = currentStart + currentChunkLen
        for (i in 0 until 3) {
            if (mediaSize > 0L && nextStart >= mediaSize) break
            val isCached = synchronized(chunkCache) { chunkCache.containsKey(nextStart) }
            if (!isCached) {
                prefetchStarts.add(nextStart)
            }
            nextStart += chunkSize.toLong()
        }
        if (prefetchStarts.isNotEmpty()) {
            prefetchJob =
                prefetchScope.launch {
                    for (start in prefetchStarts) {
                        if (closed) break
                        try {
                            getOrDownloadChunk(start, chunkSize)
                        } catch (_: CancellationException) {
                            break
                        } catch (_: Exception) {
                        }
                        if (prefetchStarts.size > 1) delay(50.milliseconds)
                    }
                }
        }
    }

    private fun putChunk(
        start: Long,
        bytes: ByteArray,
    ) {
        synchronized(chunkCache) {
            if (closed) return
            chunkCache[start] = bytes
            while (chunkCache.size > MAX_CACHED_CHUNKS && !retainsWholeTrack) {
                val iterator = chunkCache.entries.iterator()
                iterator.next()
                iterator.remove()
            }
        }
    }

    private suspend fun downloadChunkSuspend(
        start: Long,
        sizeToFetch: Int = chunkSize,
        acquirePermit: Boolean = true,
    ): ByteArray {
        var end =
            if (mediaSize > 0L) {
                minOf(start + sizeToFetch.toLong() - 1L, mediaSize - 1L)
            } else {
                start + sizeToFetch.toLong() - 1L
            }
        var expected = (end - start + 1L).toInt()
        val reqNum = ++chunkRequestCount
        cacheCapture?.read(start, expected)?.let { bytes ->
            Logger.d("HttpRange", "Chunk #$reqNum LOCAL: range=$start-$end size=${bytes.size}")
            failure = null
            return bytes
        }
        val timeoutMs = if (activeChunkStart < 0L) startupRequestTimeoutMs else requestTimeoutMs
        val elapsedSec = (System.currentTimeMillis() - createdAtMs) / 1000.0
        var lastError: Throwable? = null

        Logger.d(
            "HttpRange",
            "Chunk #$reqNum START: range=$start-$end expected=$expected timeout=${timeoutMs}ms",
        )

        for (attempt in 0..1) {
            if (closed) break
            val fetchStart = System.nanoTime()
            var bodyDurationMs = 0L
            try {
                val bytes =
                    withContext(Dispatchers.IO) {
                        if (acquirePermit) chunkSemaphore.acquire()
                        try {
                            val request =
                                Request
                                    .Builder()
                                    .url(url)
                                    .apply {
                                        requestHeaders.forEach { (name, value) -> header(name, value) }
                                    }.header("Accept", "*/*")
                                    .header("Accept-Encoding", "identity")
                                    .header("Range", "bytes=$start-$end")
                                    .build()
                            val call = httpClient.newCall(request)
                            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
                            synchronized(activeCalls) {
                                check(!closed) { "Direct media stream is closed" }
                                activeCalls += call
                            }
                            try {
                                call.executeCancellable { response ->
                                    onResponseStatus(response.code)
                                    if (response.code != 200 && response.code != 206) {
                                        throw HttpMediaStatusException(response.code, response.header("Retry-After"))
                                    }
                                    val total: Long?
                                    val responseSize: Long
                                    if (response.code == 206) {
                                        val range =
                                            response
                                                .header("Content-Range")
                                                ?.let { contentRangePattern.matchEntire(it.trim()) }
                                                ?.groupValues
                                                ?: throw HttpRangeProtocolException("Direct media response has no valid Content-Range")
                                        val first = range[1].toLongOrNull()
                                        val last = range[2].toLongOrNull()
                                        total = range[3].toLongOrNull()
                                        if (
                                            first != start || last == null || last < start || last > end ||
                                            (range[3] != "*" && (total == null || total <= last)) ||
                                            last != (total?.let { minOf(end, it - 1L) } ?: end)
                                        ) {
                                            throw HttpRangeProtocolException("Direct media response does not match the requested range")
                                        }
                                        responseSize = last - start + 1L
                                    } else {
                                        if (start != 0L || mediaSize > expected) {
                                            throw HttpRangeProtocolException("Direct media server ignored the requested range")
                                        }
                                        total = null
                                        responseSize = mediaSize.takeIf { it > 0L } ?: -1L
                                    }
                                    val source = response.body.source()
                                    val bodyStart = System.nanoTime()
                                    if (source.request(expected.toLong() + 1L)) {
                                        throw HttpRangeProtocolException("Direct media response exceeds the requested range")
                                    }
                                    val bytes = source.buffer.readByteArray()
                                    bodyDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - bodyStart)
                                    if (bytes.isEmpty() || (responseSize >= 0L && bytes.size.toLong() != responseSize)) {
                                        throw HttpRangeProtocolException("Direct media response is truncated")
                                    }
                                    val verifiedTotal = total ?: bytes.size.toLong().takeIf { response.code == 200 }
                                    verifiedTotal?.let { mediaSize = it }
                                    cacheCapture?.record(start, bytes, verifiedTotal ?: -1L)
                                    bytes
                                }
                            } finally {
                                synchronized(activeCalls) {
                                    activeCalls -= call
                                }
                            }
                        } finally {
                            if (acquirePermit) chunkSemaphore.release()
                        }
                    }

                val fetchDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - fetchStart)
                targetRequestDurationMs?.let { targetMs ->
                    // Header latency does not scale with range size; only body transfer determines throughput.
                    synchronized(this) {
                        demandChunkLimit = transferSizedChunkLimit(bytes.size, bodyDurationMs, targetMs, chunkSize)
                    }
                }
                if (fetchDurationMs > 0 && bytes.isNotEmpty()) {
                    PlaybackBandwidthMeter.recordSample(bytes.size.toLong(), fetchDurationMs)
                }

                Logger.d(
                    "HttpRange",
                    "Chunk #$reqNum OK: range=$start-$end size=${bytes.size}" +
                        " elapsed=${"%.2f".format(elapsedSec)}s totalSize=$mediaSize",
                )
                failure = null
                return bytes
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                Logger.w(
                    "HttpRange",
                    "Chunk #$reqNum ERROR (attempt $attempt):" +
                        " range=$start-$end ${e::class.simpleName}: ${e.message}",
                )
                if (closed) break
                if (targetRequestDurationMs != null && e is InterruptedIOException) {
                    expected = minOf(expected, STARTUP_PROBE_CHUNK_SIZE)
                    end = start + expected - 1L
                    synchronized(this) {
                        demandChunkLimit = expected
                        nextDemandChunkSize = minOf(nextDemandChunkSize, demandChunkLimit)
                    }
                }
                val isFatalClientError =
                    e is HttpMediaStatusException &&
                        e.playbackHttpStatusCode in 400..499 &&
                        e.playbackHttpStatusCode != 403 &&
                        e.playbackHttpStatusCode != 408
                val isExpirableStatus =
                    e is HttpMediaStatusException &&
                        e.playbackHttpStatusCode in setOf(401, 403, 404, 410, 416)
                if (isExpirableStatus && !streamExpired) {
                    streamExpired = true
                    onStreamExpired?.invoke(e.playbackHttpStatusCode)
                }
                if (isFatalClientError || isExpirableStatus) {
                    failure = e
                    throw e
                }
                if (attempt < 1 && !closed) {
                    try {
                        delay(((attempt + 1) * 200L).milliseconds)
                    } catch (_: CancellationException) {
                        break
                    }
                }
            }
        }

        val finalError =
            when (lastError) {
                is IOException -> lastError
                null -> IOException("Direct media range request closed or failed")
                else -> IOException("Direct media range request failed", lastError)
            }
        if (!closed && lastError is HttpRangeProtocolException) {
            PlaybackEventLog.error(
                PlaybackEventKind.NETWORK,
                "HttpRange",
                "Media server returned an invalid byte-range response",
                lastError,
            )
        }
        failure = finalError
        throw finalError
    }

    private suspend fun Call.executeCancellable(readResponse: (Response) -> ByteArray): ByteArray =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            try {
                val bytes = execute().use(readResponse)
                if (continuation.isActive) continuation.resume(bytes)
            } catch (error: Throwable) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
}

internal fun checkBounds(
    buffer: ByteArray,
    offset: Int,
    length: Int,
) {
    if (offset < 0 || length < 0 || length > buffer.size - offset) {
        throw IndexOutOfBoundsException("offset=$offset length=$length size=${buffer.size}")
    }
}

internal fun transferSizedChunkLimit(
    bytes: Int,
    elapsedMs: Long,
    targetMs: Long,
    maxChunkSize: Int,
): Int =
    (bytes.toDouble() * targetMs / elapsedMs.coerceAtLeast(1L))
        .coerceIn(minOf(STARTUP_PROBE_CHUNK_SIZE, maxChunkSize).toDouble(), maxChunkSize.toDouble())
        .toInt()

internal class HttpMediaStatusException(
    override val playbackHttpStatusCode: Int,
    val retryAfter: String? = null,
) : IOException("Direct media range returned HTTP $playbackHttpStatusCode"),
    PlaybackHttpStatusCarrier

private class HttpRangeProtocolException(
    message: String,
) : IOException(message)
