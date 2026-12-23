@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.PlayPauseButton
import app.turtleplayer.ui.components.ShellToast
import app.turtleplayer.ui.screens.rememberShellPulse
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellSystemMotion
import app.turtleplayer.ui.theme.ShellTheme
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Audit a11y-i18n-13: when the OS asks for reduced motion, Shell stops animating. The playing
 * Equalizer stands still, skeleton pulses hold, toasts land at once, and the setting is read from
 * the OS through ShellSystemMotion. Each case also runs with motion on, to prove it can see motion.
 */
class ShellReducedMotionShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    @Test
    fun theEqualizerStandsStillUnderReducedMotion() {
        val still = frames("eq", reduced = true) { EqualizerInTheMiddle() }
        assertContentEquals(still.first, still.second, "the Equalizer moved under reduced motion")
        val moving = frames("eq", reduced = false) { EqualizerInTheMiddle() }
        assertFalse(moving.first.contentEquals(moving.second), "the Equalizer did not bounce with motion on: the test cannot see motion")
    }

    /** A busy Play button keeps a still ring: something is loading, but nothing spins. */
    @Test
    fun theBusyRingStandsStillUnderReducedMotion() {
        val still = frames("busy", reduced = true) { BusyButton() }
        assertContentEquals(still.first, still.second, "the busy ring turned under reduced motion")
        val turning = frames("busy", reduced = false) { BusyButton() }
        assertFalse(turning.first.contentEquals(turning.second), "the busy ring did not turn with motion on")
    }

    @Composable
    private fun BoxScope.EqualizerInTheMiddle() = Equalizer(height = 40.dp, modifier = Modifier.align(Alignment.Center))

    @Composable
    private fun BoxScope.BusyButton() =
        PlayPauseButton(
            playing = false, onClick = {}, size = 56.dp, background = Color.Black, contentColor = Color.White,
            modifier = Modifier.align(Alignment.Center), playLabel = "Play", pauseLabel = "Pause", busy = true,
        )

    @Test
    fun thePulseHoldsUnderReducedMotion() {
        val held = pulseValues(reduced = true)
        assertEquals(0.75f to 0.75f, held, "the skeleton pulse moved under reduced motion")
        val pulsing = pulseValues(reduced = false)
        assertNotEquals(pulsing.first, pulsing.second, "the pulse did not move with motion on")
    }

    @Test
    fun aToastLandsAtOnceUnderReducedMotion() {
        val (early, settled) = toastBounds(reduced = true)
        assertEquals(settled, early, "the toast was still moving after its first frames under reduced motion")
        val (earlyMoving, settledMoving) = toastBounds(reduced = false)
        assertNotEquals(settledMoving, earlyMoving, "the toast did not slide in with motion on")
    }

    @Test
    fun shellReadsTheOsSetting() = shellShots(1400.dp, 900.dp) {
        ShellSystemMotion.read = { true }
        val shell = ShellDesktopFixture()
        render { shell.Content() }
        idle()
        assertTrue(ShellMotion.reduced, "ShellNavigation did not read the OS reduce-motion setting")
    }

    @Test
    fun theOsIsAskedBeforeAnyWindowIsUp() = kotlinx.coroutines.runBlocking {
        ShellSystemMotion.read = { true }
        app.turtleplayer.ui.theme.readSystemMotionEarly().join()
        assertTrue(ShellMotion.reduced, "the first frames would still move")
    }

    /** Two shots of [content] 300 ms apart, as pixels. */
    private fun frames(name: String, reduced: Boolean, content: @Composable BoxScope.() -> Unit): Pair<IntArray, IntArray> {
        var frames: Pair<IntArray, IntArray>? = null
        shellShots(120.dp, 80.dp) {
            ShellMotion.reduced = reduced
            ui.mainClock.autoAdvance = false
            render {
                ShellTheme {
                    Box(Modifier.size(120.dp, 80.dp).background(Color.Black), content = content)
                }
            }
            // Past the glyph's own crossfade, so only the loop is judged.
            advance(400)
            val a = shot("reduced-motion-$name-$reduced-a").pixels()
            advance(300)
            val b = shot("reduced-motion-$name-$reduced-b").pixels()
            frames = a to b
        }
        ShellMotion.reduced = false
        return frames!!
    }

    /** rememberShellPulse()'s value after the first frame and 450 ms later. */
    private fun pulseValues(reduced: Boolean): Pair<Float, Float> {
        var values: Pair<Float, Float>? = null
        shellShots(120.dp, 80.dp) {
            ShellMotion.reduced = reduced
            ui.mainClock.autoAdvance = false
            var pulse: State<Float>? = null
            render { ShellTheme { pulse = rememberShellPulse() } }
            advance(16)
            val first = pulse!!.value
            advance(450)
            values = first to pulse!!.value
        }
        ShellMotion.reduced = false
        return values!!
    }

    /** Where the toast's text sits 48 ms after it is asked for, and once everything has settled. */
    private fun toastBounds(reduced: Boolean): Pair<Rect, Rect> {
        var bounds: Pair<Rect, Rect>? = null
        shellShots(400.dp, 200.dp) {
            ShellMotion.reduced = reduced
            ui.mainClock.autoAdvance = false
            var message by mutableStateOf<String?>(null)
            render {
                ShellTheme {
                    Box(Modifier.size(400.dp, 200.dp)) { ShellToast(message, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) }
                }
            }
            advance(16)
            onUi { message = "Saved" }
            advance(48)
            val early = text("Saved").fetchSemanticsNode().boundsInRoot
            advance(1000)
            bounds = early to text("Saved").fetchSemanticsNode().boundsInRoot
        }
        ShellMotion.reduced = false
        return bounds!!
    }

    private fun Shot.pixels(): IntArray = IntArray(image.width * image.height).also { image.readPixels(it) }
}
