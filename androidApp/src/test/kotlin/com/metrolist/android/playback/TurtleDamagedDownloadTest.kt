package com.metrolist.android.playback

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.content.res.Resources
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.room3.Room
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.entities.CachedAudioEntity
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.ffmpeg.DirectPlaybackCache
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.TurtleBrokenFiles
import com.metrolist.shared.youtube.playback.PlaybackResource
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** What happens to a download whose file is damaged, or out of reach for a while (HOOKS.md #105). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class TurtleDamagedDownloadTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var database: MusicDatabase
    private val song = SongItem("song", "Song", null, listOf(ArtistTiny(null, "Lab")), null, 2)
    private val good = wav(seconds = 2)

    /** What the server answers for the bytes from `from`. Throwing is a connection that breaks. */
    private var server: (from: Int) -> ByteArray = { good }
    private val client =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val range = chain.request().header("Range")?.removePrefix("bytes=")?.split("-")
                val from = range?.get(0)?.toInt() ?: 0
                val all = server(from)
                val to = minOf(range?.getOrNull(1)?.toIntOrNull() ?: all.lastIndex, all.lastIndex)
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (range == null) 200 else 206)
                    .message("OK")
                    .header("Content-Range", "bytes $from-$to/${all.size}")
                    .body(all.copyOfRange(from, to + 1).toResponseBody())
                    .build()
            }.build()
    private val resource =
        PlaybackResource("song", "https://media.example.test/song", emptyMap(), null, null, contentLengthBytes = good.size.toLong(), mimeType = "audio/wav")

    private fun manager() = AudioCacheManager(context, database, client)

    @Before
    fun setUp() {
        Settings.replaceSharedForTest(Settings(MapSettings()).apply { maxSongCacheSize = 100 })
        database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).setDriver(AndroidSQLiteDriver()).build()
    }

    @After
    fun tearDown() {
        restart()
        DirectPlaybackCache.clear()
        manager().downloadDirectory().deleteRecursively()
        manager().cacheDirectory().deleteRecursively()
        database.close()
        Settings.replaceSharedForTest(null)
    }

    /** What the app remembers only while it runs is gone. */
    private fun restart() {
        val stamps = TurtleBrokenFiles::class.java.getDeclaredField("stamps").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (stamps.get(TurtleBrokenFiles) as MutableStateFlow<Map<String, String>>).value = emptyMap()
    }

    private fun wav(seconds: Int): ByteArray {
        val rate = 8_000
        val data = ByteArray(rate * 2 * seconds) { (it % 40).toByte() }
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        head.putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size)
        return head.array() + data
    }

    private val garbage = Random(7).nextBytes(good.size)

    /** A download the app made, whose bytes went bad since. */
    private suspend fun download(
        bytes: ByteArray = garbage,
        path: String? = null,
    ): File {
        val file = File(manager().downloadDirectory().apply { mkdirs() }, "song.audio").apply { writeBytes(bytes) }
        file.setLastModified(1_700_000_000_000)
        database.dao().upsertHistorySong(song)
        database.dao().upsert(
            CachedAudioEntity(
                "song", "Song", "Lab",
                filePath = path ?: file.path, mimeType = "audio/wav", fileSize = bytes.size.toLong(), cachedAt = 1, lastAccessedAt = 1,
                cacheLocation = "INTERNAL", kind = KIND_DOWNLOAD,
            ),
        )
        return file
    }

    /** The song was streamed to its end, so the player offers the bytes to the song cache. */
    private suspend fun playedFromTheInternet(manager: AudioCacheManager) {
        val capture = checkNotNull(DirectPlaybackCache.begin(resource, playbackCaptureDirectory(context), 1_000_000L))
        capture.record(0, good, good.size.toLong())
        capture.close()
        manager.cacheSong(song, resource, isCurrentSong = true)
    }

    @Test
    fun listeningOnlineDoesNotTurnADamagedDownloadIntoCache() =
        runBlocking {
            val file = download()
            val manager = manager()
            manager.markBroken("song")
            playedFromTheInternet(manager)
            assertEquals("still the listener's download", KIND_DOWNLOAD, database.dao().cachedAudio("song")?.kind)
            assertTrue("its file is still there", file.exists())
            manager.clearCache()
            assertTrue("clearing the song cache doesn't touch downloads", file.exists())
            assertNotNull(database.dao().cachedAudio("song"))
        }

    @Test
    fun aDownloadOutOfReachIsStillADownloadAfterwards() =
        runBlocking {
            val away = "content://card.example.test/document/song"
            download(path = away)
            playedFromTheInternet(manager())
            assertEquals(KIND_DOWNLOAD to away, database.dao().cachedAudio("song")?.let { it.kind to it.filePath })
        }

    @Test
    fun everyLabelStopsSayingDownloaded() =
        runBlocking {
            val file = download()
            val manager = manager()
            assertTrue(database.dao().isSongDownloaded("song").first())
            manager.markBroken("song")
            assertFalse("the song's menu", database.dao().isSongDownloaded("song").first())
            assertEquals("rows, pages and the queue", emptyList<String>(), database.dao().cachedAudioIdsByKind(KIND_DOWNLOAD).first())
            assertEquals("Home while offline", emptyList<String>(), database.dao().cachedAudioIds().first())
            assertFalse("the player's menu", manager.isDownloaded("song"))
            assertEquals("the file still takes its room", file.length(), manager.getDownloadSizeBytes())
        }

    @Test
    fun aRestartRemembersTheDamageAndKeepsTheFile() =
        runBlocking {
            val file = download()
            manager().markBroken("song")
            restart()
            val manager = manager()
            manager.reconcileStorage()
            assertFalse(manager.isDownloaded("song"))
            assertNull("it is streamed at once, not tried again", manager.getCachedPlaybackResource(song))
            assertTrue(file.exists())
        }

    /** The app's words aren't there in these tests, and the download's notification needs some. */
    private fun withoutWords(): Context {
        @Suppress("DEPRECATION")
        val words =
            object : Resources(context.assets, context.resources.displayMetrics, context.resources.configuration) {
                override fun getText(id: Int): CharSequence = "words"

                override fun getQuantityText(
                    id: Int,
                    quantity: Int,
                ): CharSequence = "words"
            }
        return object : ContextWrapper(context) {
            override fun getResources() = words
        }
    }

    @Test
    fun pausingTheRepairKeepsTheOldFile() =
        runBlocking {
            val file = download()
            val manager = manager()
            manager.markBroken("song")
            val before = database.dao().cachedAudio("song")
            val downloads = SongDownloadManager(withoutWords(), manager, database)
            downloads.download(song)
            downloads.processNext { _, _ ->
                downloads.pause("song").join()
                resource
            }
            assertTrue("the only copy is gone", file.exists())
            assertArrayEquals(garbage, file.readBytes())
            assertEquals(before, database.dao().cachedAudio("song"))
        }

    /** Downloads the song again, as the message's button and the song's menu do. */
    private suspend fun repair(manager: AudioCacheManager) = runCatching { manager.downloadSong(song, resource) }

    private fun leftovers() =
        manager().downloadDirectory().listFiles().orEmpty().map { it.name }.filter { it != "song.audio" }

    @Test
    fun aRepairReplacesTheFileOnceTheNewOneIsThere() =
        runBlocking {
            val file = download()
            val manager = manager()
            manager.markBroken("song")
            repair(manager).getOrThrow()
            assertTrue(manager.isDownloaded("song"))
            assertTrue(database.dao().isSongDownloaded("song").first())
            val stored = File(checkNotNull(database.dao().cachedAudio("song")).filePath)
            assertArrayEquals(good, stored.readBytes())
            assertFalse("the bad copy makes room", file.exists() && file != stored)
            restart()
            assertNotNull(manager().getCachedPlaybackResource(song))
        }

    @Test
    fun aRepairThatFailsChangesNothing() =
        runBlocking {
            val file = download()
            val manager = manager()
            manager.markBroken("song")
            val before = database.dao().cachedAudio("song")
            val bad = mapOf<String, (Int) -> ByteArray>("the connection breaks" to { throw IOException("reset") }, "the new file is damaged too" to { garbage })
            for ((why, answer) in bad) {
                server = answer
                assertTrue(why, repair(manager).isFailure)
                assertArrayEquals(why, garbage, file.readBytes())
                assertEquals(why, before, database.dao().cachedAudio("song"))
                assertEquals(why, emptyList<String>(), leftovers())
            }
            server = { good }
            repair(manager).getOrThrow()
            assertTrue("and the next try works", manager.isDownloaded("song"))
        }

    /** The listener put a good copy of the same size in its place, from a backup. */
    @Test
    fun aFileReplacedByHandGetsANewChance() =
        runBlocking {
            val file = download()
            manager().markBroken("song")
            for (afterRestart in listOf(false, true)) {
                if (afterRestart) {
                    file.writeBytes(garbage)
                    file.setLastModified(1_700_000_000_000)
                    manager().markBroken("song")
                    restart()
                }
                assertFalse(manager().isDownloaded("song"))
                file.writeBytes(good)
                file.setLastModified(1_710_000_000_000)
                assertTrue("after a restart: $afterRestart", manager().isDownloaded("song"))
                assertTrue(database.dao().isSongDownloaded("song").first())
                assertEquals(good.size.toLong(), database.dao().cachedAudio("song")?.fileSize)
            }
        }

    /** The same in a folder the listener chose, which Android hands out as a content address. */
    @Test
    fun aDocumentReplacedByHandGetsANewChance() =
        runBlocking {
            val documents = Documents(File(context.cacheDir, "document.wav").apply { writeBytes(garbage) })
            documents.at("folder.example.test")
            download(path = "content://folder.example.test/song")
            manager().markBroken("song")
            restart()
            assertFalse(manager().isDownloaded("song"))
            documents.file.writeBytes(good)
            documents.date = 1_710_000_000
            assertTrue(manager().isDownloaded("song"))
        }

    /** The card comes back: nothing was marked, nothing has to be downloaded again. */
    @Test
    fun aDownloadOutOfReachIsNotDamaged() =
        runBlocking {
            val documents = Documents(File(context.cacheDir, "card.wav").apply { writeBytes(good) })
            documents.at("card.example.test")
            download(path = "content://card.example.test/song")
            documents.revoked = true
            val manager = manager()
            assertFalse(manager.isUnplayable("song"))
            assertFalse("not playable now", manager.isDownloaded("song"))
            assertEquals("so it is not downloaded a second time by itself", setOf("song"), manager.downloadedIds(listOf("song"), orOutOfReach = true))
            assertNull(manager.getCachedPlaybackResource(song))
            documents.revoked = false
            assertTrue(manager.isDownloaded("song"))
            assertNotNull(manager.getCachedPlaybackResource(song))
        }

    @Test
    fun aDamagedDownloadOfAKeptPlaylistIsDownloadedAgain() =
        runBlocking {
            download()
            val manager = manager()
            assertEquals(setOf("song"), manager.downloadedIds(listOf("song"), orOutOfReach = true))
            manager.markBroken("song")
            assertEquals(emptySet<String>(), manager.downloadedIds(listOf("song"), orOutOfReach = true))
        }

    @Test
    fun damageIsToldFromAFileThatPlays() =
        runBlocking {
            for ((bytes, unplayable) in listOf(good to false, garbage to true)) {
                download(bytes)
                assertEquals(unplayable, manager().isUnplayable("song"))
            }
            File(manager().downloadDirectory(), "song.audio").delete()
            assertFalse("a missing file is not a damaged one", manager().isUnplayable("song"))
        }

    /** The two kinds of file the app downloads. A WebM file with its index at the end fails in another way than the rest. */
    @Test
    fun aDownloadCutShortIsDamaged() =
        runBlocking {
            for (name in listOf("aac-140.m4a", "opus-251.webm")) {
                val whole = File("../shared/src/desktopTest/resources/ffmpeg/$name").readBytes()
                download(whole)
                assertFalse("$name is fine", manager().isUnplayable("song"))
                for (part in listOf(0.3, 0.6, 0.95)) {
                    download(whole.copyOf((whole.size * part).toInt()))
                    assertTrue("$name, only the first ${(part * 100).toInt()}%", manager().isUnplayable("song"))
                }
            }
        }

    @Test
    fun clearingTheCacheKeepsDownloadsAlsoDamagedOnes() =
        runBlocking {
            for (bytes in listOf(good, garbage)) {
                val file = download(bytes)
                val manager = manager()
                if (bytes === garbage) manager.markBroken("song")
                manager.clearCache()
                assertArrayEquals(bytes, file.readBytes())
                assertEquals(KIND_DOWNLOAD, database.dao().cachedAudio("song")?.kind)
            }
        }

    /** Paused or cancelled when the new file was already in place, while its picture was still being fetched. */
    @Test
    fun stoppingARepairThatIsDoneKeepsTheNewFile() =
        runBlocking {
            download()
            val manager = manager()
            manager.markBroken("song")
            val before = manager.storedAudio("song")
            repair(manager).getOrThrow()
            manager.removeStoppedDownload("song", before)
            assertTrue("both copies are gone", manager.isDownloaded("song"))
        }

    /** A full disk can't take the note about the damage. The song is still passed over, and nothing crashes. */
    @Test
    fun damageCountsWhenItCanNotBeWrittenDown() =
        runBlocking {
            download()
            val manager = manager()
            database.useWriterConnection { connection ->
                connection.usePrepared("CREATE TRIGGER full BEFORE INSERT ON cached_audio BEGIN SELECT RAISE(ABORT, 'full'); END") { it.step() }
            }
            assertTrue(manager.markBroken("song"))
            assertNull(manager.getCachedPlaybackResource(song))
        }

    private fun Documents.at(address: String) {
        attachInfo(this@TurtleDamagedDownloadTest.context, ProviderInfo().apply { authority = address; exported = true; grantUriPermissions = true })
        ShadowContentResolver.registerProviderInternal(address, this)
    }

    private class Documents(
        val file: File,
    ) : ContentProvider() {
        var date = 1_700_000_000L
        var revoked = false

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            if (revoked) throw SecurityException("no longer allowed")
            return MatrixCursor(projection).apply { addRow(projection!!.map { if (it == OpenableColumns.SIZE) file.length() else date }) }
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            if (revoked) throw SecurityException("no longer allowed")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = "audio/wav"

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ) = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0
    }
}
