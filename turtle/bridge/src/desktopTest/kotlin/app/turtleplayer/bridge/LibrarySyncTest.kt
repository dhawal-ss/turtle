package app.turtleplayer.bridge

import app.turtleplayer.core.TrackKey
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.taste.SavedKind
import app.turtleplayer.taste.SavedTrack
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDatabaseBuilder
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibrarySyncTest {
    private val added = LocalDateTime(2026, 11, 1, 12, 0)
    private val likes = MutableStateFlow<List<SongItem>>(emptyList())
    private val now = 1_700_000_000_000L

    private fun song(
        id: String,
        artist: String = "Queen",
    ) = SongItem(id = id, title = "Title $id", thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 200)

    @Test
    fun localLyricsFollowSavedEditsAndNeverUseDrafts() = runBlocking {
        val dir = Files.createTempDirectory("turtle-lyrics-test").toFile()
        val db = getDatabaseBuilder(dir.resolve("metrolist.db")).build()
        val library = LocalLibrary()
        val cache = SongCache()
        val search = TurtleSearch(library, InMemoryPlayEventStore(), cache) { it }
        val sync = LibrarySync({ db }, library, cache, { likes }, LikeTimes(read = { null }, write = {}, nowMs = { now }))
        val phrase = "velvet triangles orbit frozen marbles"
        val draft = "violet lanterns beneath distant bridges"
        suspend fun matches(text: String) = search.local(text, setOf("a"), typing = true)?.summaries?.firstOrNull()?.items?.firstOrNull()?.id
        val job = sync.start(this)
        try {
            db.dao().insert(SongEntity(id = "a", title = "Saved", customArtist = "Band", duration = 200, inLibrary = added))
            db.dao().saveUserLyrics("a", phrase, draft)
            withTimeout(10_000) { while (matches(phrase) != "a") delay(50) }
            assertNull(matches(draft))
            assertNull(search.local(phrase, emptySet(), typing = true))
            db.dao().saveUserLyrics("a", draft, null)
            withTimeout(10_000) { while (matches(draft) != "a") delay(50) }
            assertNull(matches(phrase))
            db.dao().saveUserLyrics("a", null, phrase)
            withTimeout(10_000) { while (matches(draft) != null) delay(50) }
            assertNull(matches(phrase))
        } finally {
            job.cancel()
            job.join()
            db.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun firstDatabaseFailureRetriesAndReachesReady() = runBlocking {
        val dir = Files.createTempDirectory("turtle-retry-test").toFile()
        val db = getDatabaseBuilder(dir.resolve("metrolist.db")).build()
        var attempts = 0
        val sync = LibrarySync(
            { if (++attempts == 1) error("temporarily unavailable") else db },
            LocalLibrary(), SongCache(), { likes }, LikeTimes(read = { null }, write = {}, nowMs = { now }),
        )
        val job = sync.start(this)
        try {
            withTimeout(10_000) { sync.awaitReady() }
            assertTrue(attempts >= 2)
        } finally {
            job.cancel()
            job.join()
            db.close()
            dir.deleteRecursively()
        }
    }

    private fun newSync(
        db: MusicDatabase,
        likes: () -> Flow<List<SongItem>> = { this.likes },
    ) = LibrarySync({ db }, LocalLibrary(), SongCache(), likes, LikeTimes(read = { null }, write = {}, nowMs = { now }))

    /** A started sync over a fresh database seeded by [seed]; [block] runs with it, then everything is closed. */
    private fun withSync(
        seed: suspend (MusicDatabase) -> Unit = {},
        likes: (() -> Flow<List<SongItem>>)? = null,
        readyMs: Long = 10_000,
        block: suspend (LibrarySync, MusicDatabase) -> Unit,
    ) = runBlocking {
        val dir = Files.createTempDirectory("turtle-library-sync-test").toFile()
        val db = getDatabaseBuilder(dir.resolve("metrolist.db")).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            seed(db)
            val sync = if (likes == null) newSync(db) else newSync(db, likes)
            sync.start(scope)
            withTimeout(readyMs) { sync.awaitReady() }
            block(sync, db)
        } finally {
            scope.cancel()
            db.close()
            dir.deleteRecursively()
        }
    }

    private suspend fun LibrarySync.awaitSaved(check: (SavedSongs) -> Boolean): SavedSongs =
        withTimeout(10_000) {
            var s = saved.value
            while (s == null || !check(s)) {
                delay(20)
                s = saved.value
            }
            checkNotNull(s)
        }

    private fun SavedSongs.row(id: String): SavedTrack? = tracks.firstOrNull { it.meta.key == TrackKey.youtube(id) }

    @Test
    fun theFirstSnapshotSkipsTheDebounceAndLaterChangesStillArrive() =
        withSync(readyMs = 1_500, seed = { db ->
            db.dao().insert(SongEntity(id = "a", title = "Saved", customArtist = "Queen", duration = 200, inLibrary = added))
            db.dao().insert(SongEntity(id = "b", title = "Played", customArtist = "Queen", duration = 200))
        }) { sync, db ->
            // Home's fresh shelves wait for awaitReady: the 2 s debounce used to hold the first snapshot too.
            assertTrue(sync.isReady())
            val first = sync.awaitSaved { true }
            assertEquals(listOf(TrackKey.youtube("a")), first.tracks.map { it.meta.key })

            db.dao().insert(SongEntity(id = "c", title = "Saved later", customArtist = "Queen", duration = 200, inLibrary = added))
            sync.awaitSaved { s -> s.row("c") != null }
        }

    @Test
    fun aLikeMadeAnywhereIsLikedAndAnUnlikeTakesItAway() =
        withSync { sync, _ ->
            // Liked from a search result: the song is not in the song table.
            likes.value = listOf(song("x", artist = "Fresh Artist"))
            val liked = sync.awaitSaved { s -> s.row("x") != null }
            assertEquals(SavedKind.LIKED, liked.row("x")?.kind)
            assertEquals(now, liked.row("x")?.atMs, "dated when first seen")
            assertEquals(listOf("Fresh Artist"), liked.row("x")?.meta?.artists)
            assertTrue(liked.likesComplete)

            likes.value = emptyList()
            val unliked = sync.awaitSaved { s -> s.row("x") == null }
            assertTrue(unliked.likesComplete)
        }

    @Test
    fun aLikedLibrarySongIsLikedOnlyAndGoesBackToLibraryWhenUnliked() =
        withSync(seed = { db ->
            db.dao().insert(SongEntity(id = "a", title = "Saved", customArtist = "Queen", duration = 200, inLibrary = added))
        }) { sync, _ ->
            sync.awaitSaved { s -> s.row("a")?.kind == SavedKind.LIBRARY }
            likes.value = listOf(song("a"))
            val liked = sync.awaitSaved { s -> s.row("a")?.kind == SavedKind.LIKED }
            assertEquals(1, liked.tracks.count { it.meta.key == TrackKey.youtube("a") }, "one row, not two")
            // SaveWatcher still sees it in the library, so a like is not a library removal.
            assertEquals(listOf(SavedKind.LIBRARY), sync.librarySongs.value.orEmpty().filter { it.meta.key == TrackKey.youtube("a") }.map { it.kind })

            likes.value = emptyList()
            sync.awaitSaved { s -> s.row("a")?.kind == SavedKind.LIBRARY }
        }

    @Test
    fun aStaleLikeInTheSongTableIsNotLiked() =
        withSync(seed = { db ->
            db.dao().insert(SongEntity(id = "old", title = "Unliked since", customArtist = "Queen", duration = 200, liked = true, likedDate = added))
        }) { sync, _ ->
            val saved = sync.awaitSaved { true }
            assertNull(saved.row("old"))
            assertTrue(saved.likesComplete)
        }

    @Test
    fun aKnownLikeDateFromTheSongTableIsKept() =
        withSync(seed = { db ->
            db.dao().insert(SongEntity(id = "dated", title = "Liked long ago", customArtist = "Queen", duration = 200, liked = true, likedDate = added))
        }) { sync, _ ->
            likes.value = listOf(song("dated"))
            val saved = sync.awaitSaved { s -> s.row("dated") != null }
            assertFalse(saved.row("dated")?.atMs == now, "the table's like date, not now")
            assertEquals("Liked long ago", saved.row("dated")?.meta?.title, "the song table's metadata first")
        }

    @Test
    fun whenUpstreamsLikesCannotBeReadTheSongTableStandsIn() =
        withSync(
            seed = { db ->
                db.dao().insert(SongEntity(id = "old", title = "Liked", customArtist = "Queen", duration = 200, liked = true, likedDate = added))
                db.dao().insert(SongEntity(id = "a", title = "Saved", customArtist = "Queen", duration = 200, inLibrary = added))
            },
            likes = { throw NoClassDefFoundError("SongLikeState") },
        ) { sync, _ ->
            val saved = sync.awaitSaved { true }
            assertEquals(SavedKind.LIKED, saved.row("old")?.kind)
            assertEquals(SavedKind.LIBRARY, saved.row("a")?.kind)
            assertFalse(saved.likesComplete)
        }

    @Test
    fun playableOfflineFollowsUpstreamsOfflineRule() =
        withSync(seed = { db ->
            db.dao().insert(SongEntity(id = "local", title = "On disk", customArtist = "Queen", duration = 200, isLocal = true))
            db.dao().insert(SongEntity(id = "downloaded", title = "Downloaded", customArtist = "Queen", duration = 200, isDownloaded = true))
            db.dao().insert(SongEntity(id = "cached", title = "Cached", customArtist = "Queen", duration = 200, isCached = true))
            db.dao().insert(SongEntity(id = "plain", title = "Only browsed", customArtist = "Queen", duration = 200))
        }) { sync, _ ->
            // Android: the song table's flags decide (OfflineMedia.kt's Song.isAvailableOffline).
            assertEquals(setOf("local", "downloaded", "cached"), sync.playableOffline(null))
            // Desktop: OfflineSongAvailability's ids replace the flags; local files always play.
            assertEquals(setOf("local", "plain"), sync.playableOffline(setOf("plain")))
        }
}
