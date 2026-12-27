package com.metrolist.android.playback

import android.media.AudioManager
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** While a song waits for the connection, Turtle keeps the focus and hears about other apps (HOOKS.md #103, #107). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class TurtleWaitFocusTest {
    private val audioManager = RuntimeEnvironment.getApplication().getSystemService(AudioManager::class.java)
    private val system = shadowOf(audioManager)
    private var mayTake = true
    private var paused = 0
    private var state = Player.STATE_IDLE
    private val focus = TurtleWaitFocus(audioManager, { mayTake }) { paused++ }

    private fun update(
        wanted: Boolean = true,
        waiting: Boolean = true,
        playsHere: Boolean = true,
    ) = focus.update(wanted, state, waiting, playsHere) { state }

    private fun systemSays(change: Int) = system.lastAudioFocusRequest.listener.onAudioFocusChange(change)

    @Test
    fun anotherAppThatStartsPlayingEndsTheWait() {
        update()
        systemSays(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, paused)
    }

    /** The connection is back and the song is asked for again: still nothing sounds, so another app still counts. */
    @Test
    fun theFocusIsKeptUntilTheSongLoads() {
        update()
        update(waiting = false)
        assertNull(system.lastAbandonedAudioFocusListener)
        systemSays(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, paused)
    }

    @Test
    fun ourOwnPlayerTakingItIsNotAnotherApp() {
        update()
        state = Player.STATE_BUFFERING
        systemSays(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals("the player's own request arrives before its new state does", 0, paused)
        update()
        assertNotNull(system.lastAbandonedAudioFocusListener)
    }

    @Test
    fun aCallIsWaitedFor() {
        update()
        systemSays(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertTrue(focus.interrupted.value)
        systemSays(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(focus.interrupted.value)
        assertEquals(0, paused)
    }

    @Test
    fun aSpokenDirectionChangesNothing() {
        update()
        systemSays(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(focus.interrupted.value)
        assertEquals(0, paused)
    }

    @Test
    fun pauseCastingAndTheEndOfTheWaitGiveItBack() {
        val ends = listOf<() -> Unit>({ update(wanted = false) }, { update(playsHere = false) }, { focus.release() })
        for (end in ends) {
            update()
            systemSays(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            val mine = system.lastAudioFocusRequest.listener
            end()
            assertEquals(mine, system.lastAbandonedAudioFocusListener)
            assertFalse("the next wait starts fresh", focus.interrupted.value)
            mine.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        }
        assertEquals("a late message about a wait that is over", 0, paused)
    }

    @Test
    fun aCallThatIsAlreadyGoingOnEndsTheWait() {
        system.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        update()
        assertEquals(1, paused)
    }

    @Test
    fun nothingIsTakenWithoutAWaitOrWhenTheListenerForbadeIt() {
        update(waiting = false)
        assertNull(system.lastAudioFocusRequest)
        mayTake = false
        update()
        assertNull(system.lastAudioFocusRequest)
        assertEquals(0, paused)
    }
}
