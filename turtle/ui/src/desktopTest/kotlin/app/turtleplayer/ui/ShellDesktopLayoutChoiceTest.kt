package app.turtleplayer.ui

import app.turtleplayer.ui.screens.navigationKeep
import com.metrolist.shared.settings.AppLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Desktop always shows Shell's layout and player bar, whatever upstream settings Metrolist left behind. */
class ShellDesktopLayoutChoiceTest {
    @Test
    fun aStageLayoutFromMetrolistNeverReplacesShellsBar() {
        assertEquals(AppLayout.EXPRESS, shellAppLayout(AppLayout.FOCUSED))
        assertEquals(AppLayout.EXPRESS, shellAppLayout(AppLayout.DYNAMIC))
    }

    @Test
    fun layoutsThatKeepShellsBarAreLeftAlone() {
        // Unchanged values mean no settings write on launch.
        assertEquals(AppLayout.EXPRESS, shellAppLayout(AppLayout.EXPRESS))
        assertEquals(AppLayout.COMFORTABLE, shellAppLayout(AppLayout.COMFORTABLE))
    }

    @Test
    fun desktopSettingsDropOnlyTheBottomBarSwitch() {
        val desktop = navigationKeep(desktop = true)
        assertFalse("forceBottomNavBar" in desktop)
        assertTrue(desktop.containsAll(listOf("defaultOpenTab", "showHomeTab", "haptics")))
    }

    @Test
    fun androidKeepsTheTabletBottomBarSwitch() {
        assertTrue("forceBottomNavBar" in navigationKeep(desktop = false))
    }
}
