@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.screens.SteerCard
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Discovery dial under a finger: its stops are drawn 24 dp high but have to take a 48 dp touch. */
class ShellDialShotTest {
    @BeforeTest
    @AfterTest
    fun reset() {
        resetShellState()
        runBlocking { TurtleBridge.setDiscoveryDial(0.5) }
    }

    @Test
    fun aTouchJustAboveOrBelowAStopStillPicksIt() = shellShots(390.dp, 300.dp) {
        render {
            ShellTheme {
                CompositionLocalProvider(LocalPlaybackController provides remember { FakePlaybackController() }) {
                    Box(Modifier.fillMaxSize().padding(16.dp)) { SteerCard(Shell.colors.ground, captions = false) }
                }
            }
        }
        label("ALL NEW").performTouchInput { this.click(Offset(width / 2f, height + 10f)) }
        ui.waitForIdle()
        assertEquals(1.0, TurtleBridge.discoveryDial.value)
        label("ALL NEW").assertIsSelected()
        label("SAFE").performTouchInput { this.click(Offset(width / 2f, -10f)) }
        ui.waitForIdle()
        assertEquals(0.0, TurtleBridge.discoveryDial.value)
    }
}
