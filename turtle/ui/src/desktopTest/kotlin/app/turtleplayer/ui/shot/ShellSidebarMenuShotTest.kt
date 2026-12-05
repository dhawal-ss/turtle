@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Your Library's sidebar rows on desktop (platform-desktop-10): a right-click opens Shell's row menu
 * (Play, Shuffle, Play next, Add to queue, Open) instead of opening the row, and hovering a row
 * shows Play over its art.
 */
class ShellSidebarMenuShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    @Test
    fun rightClickOpensTheRowMenu() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        render { shell.Content() }

        label("Road Trip").performMouseInput { rightClick(center) }
        idle()
        listOf("Play", "Shuffle", "Play next", "Add to queue", "Open").forEach { text(it).assertIsDisplayed() }
        assertTrue(shell.library.opened.isEmpty(), "right-click opened the playlist: ${shell.library.opened}")
        shot("sidebar-row-menu")

        // Open is the row's own click: upstream's opener.
        clickText("Open")
        assertEquals(listOf("pl-road"), shell.library.opened.map { it.id })

        // Liked Songs gets the same menu, and a right-click does not navigate to it.
        label("Liked Songs").performMouseInput { rightClick(center) }
        idle()
        text("Shuffle").assertIsDisplayed()
        assertEquals(1, shell.library.opened.size, "right-click on Liked Songs opened it")
    }

    @Test
    fun hoverShowsPlayOverTheArt() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        render { shell.Content() }

        label("Deep Focus").performMouseInput { moveTo(center) }
        idle()
        label("Play Deep Focus").assertIsDisplayed()
        shot("sidebar-row-hover-play")
    }
}
