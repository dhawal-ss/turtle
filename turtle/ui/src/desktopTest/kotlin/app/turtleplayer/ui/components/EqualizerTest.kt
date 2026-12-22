package app.turtleplayer.ui.components

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EqualizerTest {
    @Test
    fun barsStayInsideTheMarkAndNeverJump() {
        for (bar in 0 until 3) {
            for (step in 0 until EQUALIZER_STEPS) {
                val here = equalizerBar(bar, step)
                assertTrue(here in 0.29f..1.01f, "bar $bar at $step is $here")
                assertTrue(abs(equalizerBar(bar, step + 1) - here) < 0.27f, "bar $bar jumps after $step")
            }
            assertEquals(equalizerBar(bar, 0), equalizerBar(bar, EQUALIZER_STEPS), 0.0001f)
        }
    }
}
