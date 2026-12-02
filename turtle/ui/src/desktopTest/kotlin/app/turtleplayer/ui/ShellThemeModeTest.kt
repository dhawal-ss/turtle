package app.turtleplayer.ui

import com.metrolist.shared.settings.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Upstream's theme always resolves dark under Shell, whatever Metrolist or a restored backup left behind. */
class ShellThemeModeTest {
    @Test
    fun lightAndAutoBecomeDark() {
        assertEquals(ThemeMode.DARK, shellThemeMode(ThemeMode.AUTO, autoPureBlack = false))
        assertEquals(ThemeMode.DARK, shellThemeMode(ThemeMode.LIGHT, autoPureBlack = false))
    }

    @Test
    fun autoWithPureBlackKeepsTheListenersBlackSurfaces() {
        assertEquals(ThemeMode.PURE_BLACK, shellThemeMode(ThemeMode.AUTO, autoPureBlack = true))
    }

    @Test
    fun pureBlackInAutoModeNeverMakesLightPureBlack() {
        // Upstream reads autoPureBlack only in AUTO.
        assertEquals(ThemeMode.DARK, shellThemeMode(ThemeMode.LIGHT, autoPureBlack = true))
    }

    @Test
    fun darkThemesAreLeftAlone() {
        // Unchanged values mean no settings write on launch.
        for (pureBlack in listOf(false, true)) {
            assertEquals(ThemeMode.DARK, shellThemeMode(ThemeMode.DARK, pureBlack))
            assertEquals(ThemeMode.PURE_BLACK, shellThemeMode(ThemeMode.PURE_BLACK, pureBlack))
        }
    }
}
