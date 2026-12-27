package app.turtleplayer.bridge

import androidx.room3.useReaderConnection
import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.LocalSource
import app.turtleplayer.taste.SavedKind
import app.turtleplayer.taste.SavedTrack
import app.turtleplayer.taste.TrackCatalog
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/** The taste engine's saved songs; [likesComplete] when the LIKED rows are every current like (see [LibrarySync.saved]). */
data class SavedSongs(
    val tracks: List<SavedTrack>,
    val likesComplete: Boolean,
)

/**
 * Mirrors upstream's song table into our search index and the taste engine's catalog. Songs in the
 * library are indexed as LIBRARY, songs only played before as HISTORY. Re-runs whenever the table
 * changes, so edits and downloads show up without app restarts: the first snapshot at once, later
 * changes debounced.
 *
 * Likes come from upstream's like state ([likes], which holds YouTube Music account likes once
 * synced), not the song table: upstream's like paths do not write `Song.liked`. Each like is dated
 * by [likeTimes].
 */
class LibrarySync(
    private val database: () -> MusicDatabase,
    private val library: LocalLibrary,
    private val cache: SongCache,
    // Read when started, never at construction: upstream's like state is a lazily built object, and a failure there must not stop the sync.
    private val likes: () -> Flow<List<SongItem>>,
    private val likeTimes: LikeTimes,
) : TrackCatalog {
    private val mutex = Mutex()
    private val byKey = HashMap<TrackKey, TrackMeta>()
    private val byArtist = HashMap<ArtistKey, LinkedHashMap<TrackKey, TrackMeta>>()
    // What can play offline, for search's local stage (see playableOffline).
    private var localIds: Set<String> = emptySet()
    private var storedIds: Set<String> = emptySet()
    private var synced = false
    private val savedFlow = MutableStateFlow<SavedSongs?>(null)
    private val libraryFlow = MutableStateFlow<List<SavedTrack>?>(null)
    private val firstSync = CompletableDeferred<Unit>()

    // The song table's part of [saved], from its latest snapshot.
    private data class Rows(
        val metaById: Map<String, TrackMeta>,
        val library: List<SavedTrack>,
        val likedDates: Map<String, Long>,
        // The table's own liked rows, used only when upstream's like state cannot be read.
        val dbLiked: List<SavedTrack>,
    )

    private val rowsFlow = MutableStateFlow<Rows?>(null)

    /**
     * The listener's liked and library songs, for the taste engine: one LIKED row per current like in
     * upstream's like state (a liked library song is LIKED only), one LIBRARY row per other library
     * song. Null until the first sync. When upstream's like state cannot be read, the song table's
     * liked rows stand in and [SavedSongs.likesComplete] is false.
     */
    val saved: StateFlow<SavedSongs?> = savedFlow.asStateFlow()

    /** Every library song as a LIBRARY row, liked or not (SaveWatcher's library adds). Null until the first sync. */
    val librarySongs: StateFlow<List<SavedTrack>?> = libraryFlow.asStateFlow()

    /** True once the first full sync finished, so searches never see a half-built index. */
    suspend fun isReady(): Boolean = mutex.withLock { synced }

    /** Returns once the first full sync finished. */
    suspend fun awaitReady() {
        firstSync.await()
    }

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope): Job = scope.launch {
        launch { retrySync("likes") { followLikes() } }
        launch(Dispatchers.Default) {
            awaitReady()
            retrySync("saved lyrics") { followLyrics() }
        }
        retrySync("song table") { followTable() }
    }

    // Only published user edits on saved songs. Never fetch lyrics, index drafts or duplicate the
    // provider cache. Limit both the number of documents and their size on memory-constrained devices.
    private val indexedLyrics = mutableMapOf<TrackKey, Pair<TrackMeta, String>>()

    @OptIn(FlowPreview::class)
    private suspend fun followLyrics() {
        val db = database()
        val edits = db.invalidationTracker.createFlow("lyrics")
        librarySongs.filterNotNull().combine(edits) { songs, _ -> songs }.debounce(300L).collect { songs ->
            val saved = songs.associateBy { it.meta.key }
            val wanted = db.useReaderConnection { connection ->
                connection.usePrepared(LOCAL_LYRICS_SQL) { cursor ->
                    buildMap {
                        while (cursor.step()) {
                            val key = TrackKey.youtube(cursor.getText(0))
                            val track = saved[key]?.meta ?: continue
                            put(key, track to cursor.getText(1))
                        }
                    }
                }
            }
            for (key in indexedLyrics.keys - wanted.keys) {
                library.removeLyrics(key)
                indexedLyrics.remove(key)
            }
            for ((key, entry) in wanted) {
                if (indexedLyrics[key] == entry) continue
                library.putLyrics(entry.first, entry.second)
                indexedLyrics[key] = entry
                yield()
            }
        }
    }

    private suspend fun retrySync(name: String, work: suspend () -> Unit) {
        var backoff = RETRY_MIN_MS
        while (true) {
            val started = TimeSource.Monotonic.markNow()
            try {
                work()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It ran for a while before failing: a new problem, not the last one going on.
                if (started.elapsedNow().inWholeMilliseconds > RETRY_MAX_MS) backoff = RETRY_MIN_MS
                TurtleLog.error("library: $name failed; trying again in $backoff ms", e)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(RETRY_MAX_MS)
            }
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun followTable() {
        var reconcile = true
        val mirror = HashMap<String, Triple<SongItem, TrackMeta, Set<LocalSource>>>()
        // The first snapshot is mirrored at once (a zero timeout emits immediately), so Home's fresh
        // shelves need not wait out the debounce; later changes stay debounced.
        var first = true
        database().dao().allSongs().debounce {
            if (first) {
                first = false
                0L
            } else {
                DEBOUNCE_MS
            }
        }.collect { rows ->
            val changed = ArrayList<SongItem>()
            val removed = mirror.keys.toMutableSet()
            val metas = rows.map { row ->
                val id = row.song.id
                removed.remove(id)
                val song = row.toSongItem()
                val old = mirror[id]
                val saved = row.song.inLibrary != null
                val played = row.song.totalPlayTime > 0 || !saved
                if (old != null && old.first == song &&
                    saved == (LocalSource.LIBRARY in old.third) && played == (LocalSource.HISTORY in old.third)
                ) {
                    old
                } else {
                    changed += song
                    Triple(song, song.toTrackMeta(), sourcesOf(saved, row.song.totalPlayTime)).also { mirror[id] = it }
                }
            }
            removed.forEach { mirror.remove(it) }
            if (reconcile) {
                // A restarted collector must also reconcile removals missed during the outage.
                mutex.withLock { byKey.keys.mapTo(removed) { it.id } }
                removed.removeAll(mirror.keys)
                cache.replaceLibrary(metas.map { it.first })
            } else if (changed.isNotEmpty() || removed.isNotEmpty()) {
                cache.updateLibrary(changed, removed)
            }
            for ((i, song) in changed.withIndex()) {
                val (_, meta, sources) = mirror.getValue(song.id)
                library.upsert(meta, sources)
                if ((i + 1) % 128 == 0) yield()
            }
            for (id in removed) library.remove(TrackKey.youtube(id))
            mutex.withLock {
                fun drop(key: TrackKey) {
                    val old = byKey.remove(key) ?: return
                    val artist = byArtist[old.artistKey] ?: return
                    artist.remove(key)
                    if (artist.isEmpty()) byArtist.remove(old.artistKey)
                }
                removed.forEach { drop(TrackKey.youtube(it)) }
                for (song in changed) {
                    val meta = mirror.getValue(song.id).second
                    if (byKey[meta.key]?.artistKey != meta.artistKey) drop(meta.key)
                    byKey[meta.key] = meta
                    byArtist.getOrPut(meta.artistKey) { linkedMapOf() }[meta.key] = meta
                }
            }
            reconcile = false
            updateAvailability(rows)
            val table = Rows(
                metaById = rows.indices.associate { rows[it].song.id to metas[it].second },
                library = rows.indices.mapNotNull { i ->
                    val at = rows[i].song.inLibrary ?: return@mapNotNull null
                    SavedTrack(metas[i].second, SavedKind.LIBRARY, at.epochMs())
                }.sortedBy { it.meta.key.value },
                likedDates = rows.mapNotNull { r -> r.song.likedDate?.let { r.song.id to it.epochMs() } }.toMap(),
                dbLiked = rows.indices.mapNotNull { i ->
                    val song = rows[i].song
                    if (!song.liked) return@mapNotNull null
                    val at = song.likedDate ?: song.inLibrary ?: song.dateModified ?: song.date
                    SavedTrack(metas[i].second, SavedKind.LIKED, at?.epochMs() ?: 0L)
                },
            )
            rowsFlow.value = table
            libraryFlow.value = table.library
            mutex.withLock { synced = true }
            firstSync.complete(Unit)
        }
    }

    private suspend fun updateAvailability(rows: List<com.metrolist.shared.db.entities.Song>) {
        val local = rows.filter { it.song.isLocal }.mapTo(HashSet()) { it.song.id }
        val stored = rows.filter { it.song.isDownloaded || it.song.isCached }.mapTo(HashSet()) { it.song.id }
        mutex.withLock {
            localIds = local
            storedIds = stored
        }
    }

    /**
     * Keeps [saved] current with the song table and upstream's likes. A burst of likes (a multi-select
     * like, an account sync) is debounced so taste rebuilds once; the first value is not.
     */
    @OptIn(FlowPreview::class)
    private suspend fun followLikes() {
        val liked = flow<List<SongItem>?> {
            likes().collect { emit(it) }
        }.retryWhen { cause, attempt ->
            if (cause is CancellationException) throw cause
            TurtleLog.error("library: using table likes until upstream recovers", cause)
            emit(null)
            delay(500L shl attempt.coerceAtMost(6).toInt())
            true
        }
        var first = true
        val debounced =
            liked
                .debounce {
                    if (first) {
                        first = false
                        0L
                    } else {
                        LIKE_DEBOUNCE_MS
                    }
                }.catch { e ->
                    if (e is CancellationException) throw e
                    TurtleLog.error("library: in-app likes stopped; the song table's likes stand in", e)
                    emit(null)
                }
        combine(rowsFlow.filterNotNull(), debounced) { rows, songs -> rows to songs }
            .collect { (rows, songs) -> savedFlow.value = savedOf(rows, songs) }
    }

    /** Upstream's likes as LIKED (the song table's metadata first), plus the library songs not liked. */
    private suspend fun savedOf(
        rows: Rows,
        liked: List<SongItem>?,
    ): SavedSongs {
        if (liked == null) {
            val likedKeys = rows.dbLiked.mapTo(HashSet()) { it.meta.key }
            val tracks = rows.dbLiked + rows.library.filter { it.meta.key !in likedKeys }
            return SavedSongs(tracks.sortedBy { it.meta.key.value }, likesComplete = false)
        }
        val songs = liked.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val times = likeTimes.observe(songs.map { it.id }, rows.likedDates)
        val likedRows = songs.map { SavedTrack(rows.metaById[it.id] ?: it.toTrackMeta(), SavedKind.LIKED, times.getValue(it.id)) }
        val likedKeys = likedRows.mapTo(HashSet()) { it.meta.key }
        val tracks = likedRows + rows.library.filter { it.meta.key !in likedKeys }
        return SavedSongs(tracks.sortedBy { it.meta.key.value }, likesComplete = true)
    }

    /**
     * Song ids that can play offline, as upstream's internal `Song.isAvailableOffline` decides
     * (OfflineMedia.kt): local files always; otherwise desktop's OfflineSongAvailability ids when
     * [available] is given, else the song table's downloaded or cached flags.
     */
    suspend fun playableOffline(available: Set<String>?): Set<String> = mutex.withLock { localIds + (available ?: storedIds) }

    override suspend fun meta(key: TrackKey): TrackMeta? = mutex.withLock { byKey[key] }
        ?: if (key.scheme == TrackKey.YOUTUBE) cache.get(key.id)?.toTrackMeta() else null

    override suspend fun tracksByArtist(artist: ArtistKey, limit: Int): List<TrackMeta> =
        mutex.withLock { byArtist[artist]?.values?.take(limit).orEmpty() }

    /** Saved songs are LIBRARY, played ones HISTORY (both when saved and played); rows that are neither stay HISTORY. */
    private fun sourcesOf(inLibrary: Boolean, playTimeMs: Long): Set<LocalSource> = buildSet {
        if (inLibrary) add(LocalSource.LIBRARY)
        if (playTimeMs > 0 || !inLibrary) add(LocalSource.HISTORY)
    }

    /** Upstream writes likedDate, inLibrary and dateModified as UTC wall time. */
    private fun LocalDateTime.epochMs(): Long = toInstant(TimeZone.UTC).toEpochMilliseconds()

    private companion object {
        const val LOCAL_LYRICS_SQL = """
            SELECT l.id, l.userLyrics FROM lyrics l JOIN song s ON s.id = l.id
            WHERE s.inLibrary IS NOT NULL AND length(l.userLyrics) BETWEEN 1 AND 8192
            ORDER BY s.inLibrary DESC, l.id LIMIT 128
        """
        const val DEBOUNCE_MS = 2_000L
        const val LIKE_DEBOUNCE_MS = 300L

        /** The wait before a failed source is read again: doubles up to the maximum. */
        const val RETRY_MIN_MS = 500L
        const val RETRY_MAX_MS = 30_000L
    }
}
