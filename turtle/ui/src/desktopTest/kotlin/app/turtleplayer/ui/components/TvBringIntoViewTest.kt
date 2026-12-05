package app.turtleplayer.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

/** How a TV list follows focus: still while the control has room, and only as far as needed after. */
class TvBringIntoViewTest {
    private val spec = TvBringIntoView(margin = 100f)

    @Test
    fun aControlWithRoomAroundItDoesNotMoveTheList() {
        // A page header's Play button, well inside a 900 px list: the header stays where it is.
        assertEquals(0f, spec.calculateScrollDistance(offset = 400f, size = 110f, containerSize = 900f))
    }

    @Test
    fun aRowNearTheBottomScrollsJustEnoughToShowTheNextOne() {
        assertEquals(60f, spec.calculateScrollDistance(offset = 750f, size = 110f, containerSize = 900f))
    }

    @Test
    fun aRowNearTheTopScrollsBackJustEnough() {
        assertEquals(-70f, spec.calculateScrollDistance(offset = 30f, size = 110f, containerSize = 900f))
    }

    @Test
    fun aControlTallerThanTheListIsLeftAlone() {
        assertEquals(0f, spec.calculateScrollDistance(offset = -50f, size = 1000f, containerSize = 900f))
    }

    @Test
    fun theMarginShrinksForAControlThatNearlyFillsTheList() {
        // 860 of 900 px: only 20 px a side can be kept, so a control already centred stays put.
        assertEquals(0f, spec.calculateScrollDistance(offset = 20f, size = 860f, containerSize = 900f))
    }
}
