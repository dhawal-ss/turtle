package com.metrolist.shared.playback.ffmpeg

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.MusicPlayer
import com.metrolist.shared.youtube.playback.PlaybackResource
import org.junit.After
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A song whose first stream can't be opened gets a second one. It used to be loaded and then sit there silent, with
 * the player saying it was playing (turtle/HOOKS.md #106).
 */
class TurtleSecondStreamTest {
    private val folder = createTempDirectory("turtle-streams").toFile()
    private val good = File(folder, "good.m4a").also { it.writeBytes(javaClass.getResourceAsStream("/ffmpeg/aac-140.m4a")!!.readBytes()) }
    private val junk = File(folder, "junk.m4a").also { it.writeBytes(ByteArray(20_000).also(Random(7)::nextBytes)) }
    private val song = SongItem("turtle-song", "Song", null, emptyList(), null, null)
    private val player =
        MusicPlayer(rendererFactory = { rate, channels, _ -> AudioRenderer(rate, channels, silentLine(rate)) }).apply { setVolume(0) }

    @After
    fun close() {
        player.release()
        folder.deleteRecursively()
    }

    @Test(timeout = 30_000)
    fun theSecondStreamPlays() {
        failToOpen()
        assertTrue(player.wantsPlayback)
        assertTrue(recover())
        assertTrue(player.wantsPlayback)
        assertTrue(moves(), "loaded, but silent")
    }

    @Test(timeout = 30_000)
    fun aPauseWhileItIsFetchedHolds() {
        failToOpen()
        player.pause()
        assertTrue(recover())
        assertFalse(player.wantsPlayback)
        assertFalse(moves(), "started by itself")
        player.resume()
        assertTrue(player.wantsPlayback)
        assertTrue(moves(), "Play does nothing")
    }

    @Test(timeout = 30_000)
    fun aSongPreparedPausedStaysPaused() {
        player.play(song, resource(junk), startPaused = true)
        assertTrue(recover())
        assertFalse(moves(), "started by itself")
    }

    private fun failToOpen() {
        player.play(song, resource(junk))
        assertEquals("junk", player.currentPlaybackResource.value?.profileId)
        assertFalse(moves(200))
    }

    /** What the app does about the failure once it has another stream. */
    private fun recover() =
        player.playRecovered(
            song = song,
            resource = resource(good),
            positionMs = 0L,
            resumePlayback = player.wantsPlayback,
            handoffPosition = { it },
            recoveryPlaybackInstanceId = player.currentPlaybackInstanceId,
        )

    private fun moves(ms: Long = 700): Boolean {
        val from = player.currentPlaybackPositionMs()
        val until = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < until) {
            if (player.currentPlaybackPositionMs() > from) return true
            Thread.sleep(10)
        }
        return false
    }

    private fun resource(file: File) =
        PlaybackResource(song.id, file.absolutePath, emptyMap(), null, null, clientName = "TEST", profileId = file.nameWithoutExtension)
}
