package app.turtleplayer.bridge

import app.turtleplayer.core.TrackKey
import app.turtleplayer.search.LocalLibrary
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDatabaseBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrarySyncTest {
    @Test
    fun theFirstSnapshotSkipsTheDebounceAndLaterChangesStillArrive() =
        runBlocking {
            val dir = Files.createTempDirectory("turtle-library-sync-test").toFile()
            val db = getDatabaseBuilder(dir.resolve("metrolist.db")).build()
            val added = LocalDateTime(2026, 11, 1, 12, 0)
            db.dao().insert(SongEntity(id = "a", title = "Saved", customArtist = "Queen", duration = 200, inLibrary = added))
            db.dao().insert(SongEntity(id = "b", title = "Played", customArtist = "Queen", duration = 200))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val sync = LibrarySync({ db }, LocalLibrary(), SongCache())
                sync.start(scope)
                // Home's fresh shelves wait for this: the 2 s debounce used to hold the first snapshot too.
                withTimeout(1_500) { sync.awaitReady() }
                assertTrue(sync.isReady())
                assertEquals(listOf(TrackKey.youtube("a")), sync.saved.value.orEmpty().map { it.meta.key })

                db.dao().insert(SongEntity(id = "c", title = "Saved later", customArtist = "Queen", duration = 200, inLibrary = added))
                withTimeout(10_000) {
                    while (sync.saved.value.orEmpty().none { it.meta.key == TrackKey.youtube("c") }) delay(50)
                }
            } finally {
                scope.cancel()
                db.close()
                dir.deleteRecursively()
            }
        }

    @Test
    fun playableOfflineFollowsUpstreamsOfflineRule() =
        runBlocking {
            val dir = Files.createTempDirectory("turtle-library-sync-test").toFile()
            val db = getDatabaseBuilder(dir.resolve("metrolist.db")).build()
            db.dao().insert(SongEntity(id = "local", title = "On disk", customArtist = "Queen", duration = 200, isLocal = true))
            db.dao().insert(SongEntity(id = "downloaded", title = "Downloaded", customArtist = "Queen", duration = 200, isDownloaded = true))
            db.dao().insert(SongEntity(id = "cached", title = "Cached", customArtist = "Queen", duration = 200, isCached = true))
            db.dao().insert(SongEntity(id = "plain", title = "Only browsed", customArtist = "Queen", duration = 200))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val sync = LibrarySync({ db }, LocalLibrary(), SongCache())
                sync.start(scope)
                withTimeout(10_000) { sync.awaitReady() }
                // Android: the song table's flags decide (OfflineMedia.kt's Song.isAvailableOffline).
                assertEquals(setOf("local", "downloaded", "cached"), sync.playableOffline(null))
                // Desktop: OfflineSongAvailability's ids replace the flags; local files always play.
                assertEquals(setOf("local", "plain"), sync.playableOffline(setOf("plain")))
            } finally {
                scope.cancel()
                db.close()
                dir.deleteRecursively()
            }
        }
}
