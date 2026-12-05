package app.turtleplayer.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A TV page hands focus back to the control it was last on, across the page being taken away and rebuilt. */
class TvPageMemoryTest {
    private class Control(override val id: Long, private val attached: Boolean = true) : TvControl {
        var taken = 0

        override fun take(): Boolean {
            if (!attached) error("not on screen")
            taken++
            return true
        }
    }

    @Test
    fun enteringGoesToTheLastFocusedControl() {
        val page = TvPage()
        val first = Control(1)
        val second = Control(2)
        page.focused(first)
        page.focused(second)
        assertTrue(page.enter())
        assertEquals(0, first.taken)
        assertEquals(1, second.taken)
    }

    @Test
    fun aRebuiltPageFindsTheSameControlByItsId() {
        val memory = LongArray(1)
        TvPage(memory).focused(Control(7))
        // The page left the screen and came back: new page, new controls, the same saved memory.
        val rebuilt = TvPage(memory)
        val other = Control(3)
        val same = Control(7)
        rebuilt.shown(other)
        rebuilt.shown(same)
        assertTrue(rebuilt.enter())
        assertEquals(0, other.taken)
        assertEquals(1, same.taken)
    }

    @Test
    fun aControlThatLeftIsNotAskedAndCanComeBack() {
        val page = TvPage()
        val card = Control(5)
        page.focused(card)
        page.gone(card)
        // Nothing to go to: the page's own start is not on screen in a test, so entering reports false.
        assertFalse(page.enter())
        assertEquals(0, card.taken)
        val again = Control(5)
        page.shown(again)
        assertTrue(page.enter())
        assertEquals(1, again.taken)
    }

    @Test
    fun twoControlsWithOneIdKeepTheFirst() {
        val memory = LongArray(1)
        TvPage(memory).focused(Control(9))
        val rebuilt = TvPage(memory)
        val first = Control(9)
        val second = Control(9)
        rebuilt.shown(first)
        rebuilt.shown(second)
        rebuilt.enter()
        assertEquals(1, first.taken)
        assertEquals(0, second.taken)
    }

    @Test
    fun aControlThatCannotTakeFocusFallsThrough() {
        val page = TvPage()
        page.focused(Control(4, attached = false))
        assertFalse(page.enter())
    }
}
