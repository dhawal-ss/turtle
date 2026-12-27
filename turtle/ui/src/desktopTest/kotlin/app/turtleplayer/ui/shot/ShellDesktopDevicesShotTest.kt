@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.DesktopPanel
import app.turtleplayer.ui.screens.ShellDesktop
import app.turtleplayer.ui.screens.ShellDevices
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.PropertiesSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Devices panel offers the listener's own phones and computers: "Your devices" sits under
 * "This device" and opens upstream's Device Connect panel through hook #28's onToggleDevices.
 */
class ShellDesktopDevicesShotTest {
    private val hint = "Move playback to your phone or computer. Turn on Device Connect here and on the other device."

    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() {
        Settings.replaceSharedForTest(null)
        resetShellState()
    }

    private fun deviceConnect(enabled: Boolean) =
        Settings.replaceSharedForTest(Settings(PropertiesSettings(java.util.Properties())).apply { deviceConnectEnabled = enabled })

    @Test
    fun devicesPanelShowsYourDevicesAndOpensUpstreamPanel() = shellShots(1400.dp, 900.dp) {
        deviceConnect(false)
        var calls = 0
        val shell = ShellDesktopFixture(playerBarSlot = fakePlayerBarSlot(onToggleDevices = { calls++ }))
        render { shell.Content() }

        clickLabel("Connect to a device")
        assertEquals(DesktopPanel.DEVICES, ShellDesktop.panel)
        text("This device").assertIsDisplayed()
        text("Your devices").assertIsDisplayed()
        text(hint).assertIsDisplayed()
        assertNull(stateOf("Your devices"), "Your devices shows On while Device Connect is off")
        assertEquals(0, calls, "upstream's panel opened before Your devices was clicked")
        shot("devices-your-devices")

        clickLabel("Your devices")
        assertEquals(1, calls, "Your devices did not reach hook #28's onToggleDevices")
        assertFalse(ShellDesktop.panelState.dockedOpen, "Shell's panel stayed docked beside upstream's")
        assertFalse(ShellDesktop.panelState.overlayOpen, "Shell's panel stayed open over the page")
        assertTrue(ui.onAllNodes(hasText("Your devices")).fetchSemanticsNodes().isEmpty(), "devices list still on screen")
    }

    @Test
    fun unsupportedCastingNeverScansEvenWhenPairingIsAvailable() {
        deviceConnect(false)
        for (pair in listOf(true, false)) shellShots(411.dp, 700.dp) {
            val fake = FakePlaybackController()
            val controller = object : PlaybackController by fake {
                override val supportsCasting = false
                override fun startCastDiscovery() = error("unsupported discovery")
            }
            val open: (() -> Unit)? = if (pair) ({}) else null
            render { ShellTheme { ShellDevices(fake.state.value, controller, open) } }
            assertEquals(pair, ui.onAllNodes(hasText("Your devices")).fetchSemanticsNodes().isNotEmpty())
            assertTrue(ui.onAllNodes(hasText("Looking for speakers", substring = true)).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun emptyScanOffersRetryAndBalancesDiscovery() = shellShots(411.dp, 700.dp) {
        val fake = FakePlaybackController()
        val calls = mutableListOf<String>()
        val controller = object : PlaybackController by fake {
            override fun startCastDiscovery() { calls += "start" }
            override fun stopCastDiscovery() { calls += "stop" }
        }
        render { ShellTheme { ShellDevices(fake.state.value, controller) } }
        text("Looking for speakers and TVs…").assertIsDisplayed()
        advance(10_100)
        idle()
        text("No speakers or TVs found yet").assertIsDisplayed()
        clickLabel("Search again")
        text("Looking for speakers and TVs…").assertIsDisplayed()
        assertEquals(listOf("start", "stop", "start"), calls)
    }

    @Test
    fun deviceConnectOnShowsOnState() = shellShots(1400.dp, 900.dp) {
        deviceConnect(true)
        val shell = ShellDesktopFixture()
        render { shell.Content() }

        clickLabel("Connect to a device")
        text("Your devices").assertIsDisplayed()
        assertEquals("On", stateOf("Your devices"), "Your devices does not say Device Connect is on")
        assertTrue(ui.onAllNodes(hasText(hint)).fetchSemanticsNodes().isEmpty(), "turn-on hint shown while Device Connect is on")
        shot("devices-your-devices-on")
    }

    @Test
    fun noPlayerBarHidesYourDevices() = shellShots(1400.dp, 900.dp) {
        deviceConnect(false)
        val shell = ShellDesktopFixture(playerBar = false)
        render { shell.Content() }

        onUi { ShellDesktop.show(DesktopPanel.DEVICES) }
        text("This device").assertIsDisplayed()
        // No hook #28 callback: nothing to open, so no row.
        assertTrue(ui.onAllNodes(hasContentDescription("Your devices")).fetchSemanticsNodes().isEmpty(), "Your devices shown with no player bar")
        assertTrue(ui.onAllNodes(hasText(hint)).fetchSemanticsNodes().isEmpty(), "turn-on hint shown with no player bar")
    }

    /** The screen-reader state of the row labelled [rowLabel] (ActionRow says its trailing status this way). */
    private fun ShotScope.stateOf(rowLabel: String): String? =
        label(rowLabel).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
}
