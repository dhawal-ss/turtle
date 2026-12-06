@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleRelease
import app.turtleplayer.bridge.TurtleUpdateCheck
import app.turtleplayer.ui.screens.ShellUpdateNotice
import app.turtleplayer.ui.screens.TurtleUpdateNotice
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.settings.Settings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The notice an iPhone or iPad shows when a newer Turtle is out: what it says, that "Open releases"
 * opens Turtle's page, and that either answer closes it for that version.
 */
class ShellUpdateNoticeShotTest {
    @BeforeTest
    fun reset() {
        resetShellState()
        TurtleUpdateNotice.newer = null
    }

    @AfterTest
    fun cleanUp() {
        TurtleUpdateNotice.newer = null
        resetShellState()
    }

    private val page = "${TurtleRelease.RELEASES_PAGE}/tag/v1.3.0"

    @Test
    fun itSaysWhatIsOutAndOpensTurtlesReleases() = shellShots(390.dp, 760.dp) {
        val opened = mutableListOf<String>()
        render { ShellTheme { Box(Modifier.fillMaxSize().background(Shell.colors.ground)) { ShellUpdateNotice(open = { opened += it }) } } }
        // Nothing to say, nothing drawn.
        ui.onAllNodes(hasText("is out", substring = true)).assertCountEquals(0)

        onUi { TurtleUpdateNotice.newer = TurtleUpdateCheck.Newer("1.3.0", page) }
        idle()
        text("Turtle 1.3.0 is out").assertIsDisplayed()
        // Word for word: an escape that shows on screen (a stray backslash did, once) fails here.
        text("Turtle cannot update itself on an iPhone or iPad. Download the new Turtle-ios.ipa from the releases page and install it with the tool you used before.").assertIsDisplayed()
        shot("update-notice-phone", ui.onNode(isDialog()))

        clickText("Open releases")
        assertEquals(listOf(page), opened)
        assertNull(TurtleUpdateNotice.newer)
        assertEquals("1.3.0", Settings.shared.lastNotifiedUpdateVersion)
    }

    @Test
    fun notNowClosesItForThatVersion() = shellShots(390.dp, 760.dp) {
        val opened = mutableListOf<String>()
        render { ShellTheme { Box(Modifier.fillMaxSize().background(Shell.colors.ground)) { ShellUpdateNotice(open = { opened += it }) } } }
        onUi { TurtleUpdateNotice.newer = TurtleUpdateCheck.Newer("1.4.0", page) }
        idle()
        clickText("Not now")
        assertEquals(emptyList(), opened)
        assertNull(TurtleUpdateNotice.newer)
        assertEquals("1.4.0", Settings.shared.lastNotifiedUpdateVersion)
    }
}
