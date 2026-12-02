@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.playback.LocalPlaybackKeyFocus
import com.metrolist.shared.ui.playback.PlaybackKeyFocus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Audit a11y-i18n-19, keyboard half: the player bar's seek and volume bars take focus, move once per
 * key press (on key down only), and while focused keep desktop's global arrow shortcuts off them.
 */
class ShellSeekKeysShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    /** The focusable bar around the node screen readers know as [label]; the player bar's is the lowest. */
    private fun ShotScope.bar(label: String): SemanticsNodeInteraction {
        val matcher = hasAnyChild(hasContentDescription(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused)
        val node = ui.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().maxByOrNull { it.boundsInRoot.top }
            ?: error("no focusable $label bar")
        return ui.onNode(SemanticsMatcher("node ${node.id}") { it.id == node.id }, useUnmergedTree = true)
    }

    @Test
    fun seekAndVolumeBarsTakeTheKeys() = shellShots(1400.dp, 900.dp) {
        val volumes = mutableListOf<Float>()
        val shell = ShellDesktopFixture(playerBarSlot = fakePlayerBarSlot(onVolumeChange = { volumes += it }))
        val keyFocus = PlaybackKeyFocus()
        var focusManager: FocusManager? = null
        render {
            focusManager = LocalFocusManager.current
            CompositionLocalProvider(LocalPlaybackKeyFocus provides keyFocus) { shell.Content() }
        }
        fun seeks() = shell.controller.calls.filter { it.startsWith("seekTo:") }

        bar("Seek").requestFocus()
        idle()
        assertTrue(keyFocus.retainsFocus, "the focused seek bar does not hold the arrow keys")
        assertFalse(keyFocus.allowsMediaKeys(false), "desktop's global arrows would seek as well")

        shell.controller.calls.clear()
        assertTrue(pressKey(Key.DirectionRight), "Right was not handled")
        assertEquals(listOf("seekTo:5000"), seeks(), "one press, one seek of 5 s")
        assertTrue(pressKey(Key.MoveEnd), "End was not handled")
        assertEquals(listOf("seekTo:5000", "seekTo:200000"), seeks(), "End seeks to the duration")
        pressKey(Key.A)
        assertEquals(2, seeks().size, "a letter moved the bar")

        // Volume: 0.6 to start, a 0.05 step per arrow and 0.2 for Page Up.
        bar("Volume").requestFocus()
        idle()
        assertTrue(pressKey(Key.DirectionRight), "Right was not handled on the volume bar")
        assertEquals(1, volumes.size, "volumes $volumes")
        assertEquals(0.65f, volumes.last(), 0.005f)
        assertTrue(pressKey(Key.PageUp), "Page Up was not handled on the volume bar")
        assertEquals(2, volumes.size, "volumes $volumes")
        assertEquals(0.85f, volumes.last(), 0.005f)
        assertTrue(seeks().size == 2, "the volume keys seeked: ${seeks()}")

        onUi { focusManager!!.clearFocus(force = true) }
        assertFalse(keyFocus.retainsFocus, "the bars keep the arrow keys after losing focus")
    }
}
