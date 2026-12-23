package app.turtleplayer.ui.components

import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShellSnackbarTest {
    private val host = Any()

    @AfterTest
    fun clear() {
        ShellSnackbar.hosts.remove(host)
        ShellSnackbar.dismiss()
    }

    @Test
    fun aMessageWithNoShellHostIsLeftForUpstreamsSnackbar() {
        // Otherwise it would wait unseen and pop up whenever a Shell host next appears.
        assertFalse(ShellSnackbar.showIfHosted("Playback error: Unable to play this queued track."))
        assertNull(ShellSnackbar.current)
    }

    @Test
    fun aMessageShowsInShellsSnackbarWhenOneIsOnScreen() {
        ShellSnackbar.hosts.add(host)
        assertTrue(ShellSnackbar.showIfHosted("Playback error: Unable to play this queued track."))
        assertEquals("Playback error: Unable to play this queued track.", ShellSnackbar.current?.message)
        assertNull(ShellSnackbar.current?.actionLabel)
    }

    @Test
    fun aRefusedSeekIsSaidOnScreen() {
        ShellSnackbar.hosts.add(host)
        runBlocking { showSeekRefused() }
        assertTrue(ShellSnackbar.current?.message.orEmpty().startsWith("YouTube wouldn't play that part"))
    }
}
