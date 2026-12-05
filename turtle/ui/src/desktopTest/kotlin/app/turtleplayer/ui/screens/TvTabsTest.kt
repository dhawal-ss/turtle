package app.turtleplayer.ui.screens

import androidx.compose.ui.graphics.vector.ImageVector
import app.turtleplayer.ui.components.Glyphs
import com.metrolist.shared.turtle.NavigationSlotItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** The TV rail keeps Home, Search and Library, in that order, out of whatever tabs upstream lists. */
class TvTabsTest {
    private val icon: ImageVector = Glyphs.Home

    private fun items(vararg keys: String) = keys.map { NavigationSlotItem(it, it, icon) }

    @Test
    fun keepsTheThreeInOrderFromUpstreamsWideList() {
        val wide = items("Screen.Home", "Screen.Library", "Screen.History", "Screen.Stats", "Screen.Search", "Screen.Settings")
        assertEquals(listOf(0, 4, 1), tvTabs(wide))
    }

    @Test
    fun aMissingTabIsLeftOut() {
        assertEquals(listOf(0, 1), tvTabs(items("home", "library")))
        assertEquals(emptyList(), tvTabs(items("Screen.History")))
    }
}
