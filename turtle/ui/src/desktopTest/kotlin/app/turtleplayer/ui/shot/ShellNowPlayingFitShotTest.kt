@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.screens.GlyphButton
import app.turtleplayer.ui.screens.NowPlayingFrameLayout
import app.turtleplayer.ui.screens.SteerCard
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val ART = "np-art"
private const val CONTROLS = "np-controls"
private const val MINIMIZE = "Minimize player"

/**
 * Now Playing's frame at phone and tablet sizes, both ways round, with the real Steer dial under
 * stand-ins of the real height for the title, seek, transport and Devices rows. The art stays a
 * real square, the dial is always reachable, and wide windows cap and centre the controls.
 */
class ShellNowPlayingFitShotTest {
    @BeforeTest
    fun reset() {
        resetShellState()
        runBlocking { TurtleBridge.setDiscoveryDial(0.5) }
    }

    @AfterTest
    fun cleanUp() {
        runBlocking { TurtleBridge.setDiscoveryDial(0.5) }
        resetShellState()
    }

    @Test
    fun landscapePhoneShowsArtBesideAReachableSteerDial() = shellShots(800.dp, 360.dp) {
        render { Frame() }
        val art = bounds(ui.onNodeWithTag(ART))
        assertTrue(art.width >= 300f && art.height >= 300f, "art is $art, not a real square")
        assertClose(art.width, art.height, "art is not square: $art")
        val controls = bounds(ui.onNodeWithTag(CONTROLS))
        assertTrue(art.right <= controls.left, "art $art is not beside the controls $controls")
        // The header stays pinned at the top.
        label(MINIMIZE).assertIsDisplayed()
        assertTrue(bounds(label(MINIMIZE)).top < 60f, "Minimize is not at the top")

        // The dial sits under the controls: one scroll brings it whole into the window, and it answers.
        val dial = ui.onNode(hasContentDescription("ADVENTUROUS") and hasClickAction())
        dial.performScrollTo()
        idle()
        dial.assertIsDisplayed()
        val seg = bounds(dial)
        assertTrue(seg.left >= 0f && seg.right <= 800f && seg.top >= 0f && seg.bottom <= 360f, "dial segment $seg is outside the window")
        click(dial)
        assertEquals(0.75, TurtleBridge.discoveryDial.value, "the dial did not take the click")
        assertTrue(shot("np-phone-landscape").distinctColors() > 3, "np-phone-landscape looks blank")
    }

    @Test
    fun tabletLandscapeCapsControls() = shellShots(1280.dp, 800.dp) {
        render { Frame() }
        val art = bounds(ui.onNodeWithTag(ART))
        assertClose(560f, art.width, "art is $art")
        assertClose(art.width, art.height, "art is not square: $art")
        val controls = bounds(ui.onNodeWithTag(CONTROLS))
        assertTrue(controls.width <= 560.5f, "controls stretch to ${controls.width} dp")
        assertTrue(art.right <= controls.left, "art $art is not beside the controls $controls")
        assertTrue(shot("np-tablet-landscape").distinctColors() > 3, "np-tablet-landscape looks blank")
    }

    @Test
    fun tabletPortraitCentresControls() = shellShots(800.dp, 1280.dp) {
        render { Frame() }
        val controls = bounds(ui.onNodeWithTag(CONTROLS))
        assertTrue(controls.width <= 560.5f, "controls stretch to ${controls.width} dp")
        assertClose(400f, controls.center.x, "controls are not centred: $controls")
        val art = bounds(ui.onNodeWithTag(ART))
        assertTrue(art.width <= 480.5f, "art is $art")
        assertClose(art.width, art.height, "art is not square: $art")
        assertTrue(art.bottom <= controls.top, "art $art is not above the controls $controls")
        assertTrue(shot("np-tablet-portrait").distinctColors() > 3, "np-tablet-portrait looks blank")
    }

    @Test
    fun phonePortraitUnchanged() = shellShots(411.dp, 891.dp) {
        render { Frame() }
        val controls = bounds(ui.onNodeWithTag(CONTROLS))
        assertClose(411f - 48f, controls.width, "controls are not full width: $controls")
        val art = bounds(ui.onNodeWithTag(ART))
        assertTrue(art.width > 300f, "art is $art")
        assertClose(art.width, art.height, "art is not square: $art")
        // Today's column: the dial shows without scrolling.
        label("BALANCED").assertIsDisplayed()
        assertTrue(bounds(label("BALANCED")).bottom <= 891f, "the dial is clipped")
        assertTrue(shot("np-phone-portrait").distinctColors() > 3, "np-phone-portrait looks blank")
    }

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().boundsInRoot

    private fun assertClose(expected: Float, actual: Float, message: String) =
        assertTrue(abs(expected - actual) <= 1f, "$message (expected $expected, got $actual)")

    /** Now Playing's frame with stand-ins for the rows above the dial (title, seek, transport, Devices). */
    @Composable
    private fun Frame() {
        val controller = remember { FakePlaybackController() }
        ShellTheme {
            CompositionLocalProvider(LocalPlaybackController provides controller) {
                Box(Modifier.fillMaxSize().background(Shell.colors.ground)) {
                    NowPlayingFrameLayout(
                        tallControls = true,
                        header = { GlyphButton(Glyphs.ChevronDown, MINIMIZE, {}, Shell.colors.ink) },
                        art = { m -> Box(m.testTag(ART).background(Color(0xFF3A6EA5))) },
                        controls = {
                            Box(Modifier.fillMaxWidth().height(300.dp).background(Shell.colors.ink.copy(alpha = 0.08f)).testTag(CONTROLS))
                            // The phone draws captions too; without them BlendNotes stays off the bridge.
                            SteerCard(Shell.colors.ground, captions = false)
                            Spacer(Modifier.height(40.dp))
                        },
                    )
                }
            }
        }
    }
}
