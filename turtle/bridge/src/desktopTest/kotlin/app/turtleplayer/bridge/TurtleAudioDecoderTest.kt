package app.turtleplayer.bridge

import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacpp.Loader
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurtleAudioDecoderTest {
    @Test
    fun theDecoderLoadsAheadOfTheFirstPlay() {
        TurtleAudioDecoder.load()
        assertTrue(avutil.avutil_version() > 0)
    }

    @Test
    fun onlyRealProgramFilesAreMapped() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val folder = createTempDirectory("turtle-decoder").toFile()
        try {
            val dll = Loader.cacheResource("/org/bytedeco/ffmpeg/${Loader.getPlatform()}/").listFiles()!!.first { it.extension == "dll" }
            assertTrue(TurtleAudioDecoder.check(dll))
            assertFalse(TurtleAudioDecoder.check(File(folder, "missing.dll")))
            // A failed or refused file must not stay open, or an update could not replace it.
            val junk = File(folder, "junk.dll").apply { writeText("not a program") }
            assertFalse(TurtleAudioDecoder.check(junk))
            assertTrue(junk.delete())
        } finally {
            folder.deleteRecursively()
        }
    }
}
