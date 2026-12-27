package com.metrolist.android.playback

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.CachedAudioEntity
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A download whose file doesn't play (behavior patch #105 in `turtle/HOOKS.md`). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class TurtleBrokenDownloadTest {
    @Test
    fun aBrokenDownloadCountsAsNotStoredUntilItIsReplaced() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).setDriver(AndroidSQLiteDriver()).build()
            val files = listOf("broken", "fine").associateWith { File(context.cacheDir, "turtle-$it").apply { writeBytes(ByteArray(2048)) } }
            try {
                val manager = AudioCacheManager(context, database)
                for ((id, file) in files) {
                    database.dao().upsert(
                        CachedAudioEntity(
                            id,
                            id,
                            "Artist",
                            filePath = file.path,
                            fileSize = 2048,
                            cachedAt = 1,
                            lastAccessedAt = 1,
                            cacheLocation = "INTERNAL",
                            kind = KIND_DOWNLOAD,
                        ),
                    )
                }
                val song = SongItem("broken", "Broken", null, emptyList(), null, null)
                assertEquals(setOf("broken", "fine"), manager.cachedSongIds())

                manager.markBroken("broken")

                assertEquals("neither the count nor the queue's search for a stored song sees it", setOf("fine"), manager.cachedSongIds())
                assertNull("so it is streamed", manager.getCachedPlaybackResource(song))
                assertFalse("and can be downloaded again", manager.isDownloaded("broken"))
                assertTrue("the listener's file is not touched", files.getValue("broken").exists())
                assertNotNull(database.dao().cachedAudio("broken"))

                files.getValue("broken").writeBytes(ByteArray(4096))
                assertNotNull("a new file gets a new chance", manager.getCachedPlaybackResource(song))
                assertEquals(setOf("broken", "fine"), manager.cachedSongIds())
            } finally {
                database.close()
                files.values.forEach { it.delete() }
            }
        }
}
