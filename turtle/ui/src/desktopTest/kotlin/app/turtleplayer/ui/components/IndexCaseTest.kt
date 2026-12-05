package app.turtleplayer.ui.components

import androidx.compose.ui.text.intl.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** Index labels are capitalised by the listener's locale, not by a locale-blind uppercase. */
class IndexCaseTest {
    @Test
    fun englishCapitalsAsBefore() {
        assertEquals("LIKED", indexCase("liked", Locale("en")))
        assertEquals("HIP-HOP", indexCase("Hip-hop", Locale("en")))
    }

    @Test
    fun turkishGetsTheDottedCapitalI() {
        val dottedCapitalI = Char(0x130)
        assertEquals("L${dottedCapitalI}KED", indexCase("liked", Locale("tr")))
    }
}
