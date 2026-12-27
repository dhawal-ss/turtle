package com.metrolist.desktop.storage

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which files count as damaged, and which are only out of reach (turtle/HOOKS.md #105). */
class TurtleBrokenAudioTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun wav(name: String = "good.wav"): File {
        val data = ByteArray(32_000) { (it % 40).toByte() }
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        head.putInt(8_000).putInt(16_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size)
        return File(folder.root, name).apply { writeBytes(head.array() + data) }
    }

    @Test
    fun damageIsToldFromAFileThatPlays() {
        assertFalse(isDamaged(wav()))
        assertTrue(isDamaged(File(folder.root, "garbage.webm").apply { writeBytes(Random(7).nextBytes(300_000)) }))
        assertTrue(isDamaged(File(folder.root, "empty.m4a").apply { writeBytes(ByteArray(0)) }))
    }

    @Test
    fun aFileThatIsAwayIsNotDamaged() {
        val file = wav()
        val bytes = file.readBytes()
        val was = file.lastModified()
        file.delete()
        assertFalse(isDamaged(file))
        markBroken(file)
        assertTrue(isKnownBroken(file), "it can't play now")
        file.writeBytes(bytes)
        file.setLastModified(was)
        assertFalse(isKnownBroken(file), "the drive is back")
    }

    /** Windows refuses to read a part another program has locked; elsewhere a lock is only advice. */
    @Test
    fun aFileAnotherProgramHasLockedIsNotDamaged() {
        val file = wav()
        RandomAccessFile(file, "rw").use { other ->
            other.channel.lock().use {
                val readable = runCatching { file.inputStream().use { it.read() } }.isSuccess
                assertEquals(false, isDamaged(file))
                markBroken(file)
                if (!readable) assertTrue(isKnownBroken(file))
            }
        }
        if (System.getProperty("os.name").startsWith("Windows")) assertFalse(isKnownBroken(file), "the lock is gone")
    }

    @Test
    fun theSameSizeWithAnotherDateIsAnotherFile() {
        val file = wav().apply { setLastModified(1_700_000_000_000) }
        markBroken(file)
        assertTrue(isKnownBroken(file))
        file.setLastModified(1_710_000_000_000)
        assertFalse(isKnownBroken(file))
    }

    /** An older Turtle's catalog has no word about damage, and an older Turtle can read ours. */
    @Test
    fun theCatalogRemembersTheDamage() {
        val catalog = File(folder.root, "downloads.json")
        catalog.writeText("""[{"songId":"song","title":"Song","artist":"Lab","thumbnailUrl":null,"audioFilePath":"/a","thumbnailFilePath":null,"duration":2,"downloadDate":1,"later":true}]""")
        val store = DownloadMetadataStore(catalog)
        assertEquals(null, store.load().single().damaged)
        store.mutate { files -> files.replaceAll { it.copy(damaged = "300:1") } }
        assertEquals("300:1", DownloadMetadataStore(catalog).load().single().damaged)
    }
}
