package app.turtleplayer.ui.screens

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A settings slider can be set from a keyboard or a TV remote: left and right move it a step. */
class SliderKeyTargetTest {
    @Test
    fun arrowsMoveOneStepAndStopAtTheEnds() {
        // Four steps between 0 and 10: stops at 0, 2, 4, 6, 8, 10.
        assertEquals(6f, sliderKeyTarget(Key.DirectionRight, 4f, 0f..10f, steps = 4))
        assertEquals(2f, sliderKeyTarget(Key.DirectionLeft, 4f, 0f..10f, steps = 4))
        assertEquals(10f, sliderKeyTarget(Key.DirectionRight, 10f, 0f..10f, steps = 4))
        assertEquals(0f, sliderKeyTarget(Key.DirectionLeft, 0f, 0f..10f, steps = 4))
    }

    @Test
    fun aSliderWithoutStepsMovesATwentiethOfItsRange() {
        assertEquals(0.55f, sliderKeyTarget(Key.DirectionRight, 0.5f, 0f..1f, steps = 0)!!, 0.0001f)
        assertEquals(0.45f, sliderKeyTarget(Key.DirectionLeft, 0.5f, 0f..1f, steps = 0)!!, 0.0001f)
    }

    @Test
    fun homeAndEndGoToTheEndsAndOtherKeysAreLeftToMoveTheFocus() {
        assertEquals(1f, sliderKeyTarget(Key.MoveHome, 4f, 1f..9f, steps = 0))
        assertEquals(9f, sliderKeyTarget(Key.MoveEnd, 4f, 1f..9f, steps = 0))
        assertNull(sliderKeyTarget(Key.DirectionUp, 4f, 1f..9f, steps = 0))
        assertNull(sliderKeyTarget(Key.DirectionDown, 4f, 1f..9f, steps = 0))
        assertNull(sliderKeyTarget(Key.Enter, 4f, 1f..9f, steps = 0))
        assertNull(sliderKeyTarget(Key.DirectionRight, 4f, 5f..5f, steps = 0), "a range with no width has nowhere to go")
    }
}
