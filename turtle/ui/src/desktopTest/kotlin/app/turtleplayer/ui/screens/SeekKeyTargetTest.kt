package app.turtleplayer.ui.screens

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The seek and volume bar's keyboard: where each key moves it. */
class SeekKeyTargetTest {
    private val duration = 200_000L
    private val step = 5_000L
    private val page = 30_000L

    private fun target(key: Key, position: Long, durationMs: Long = duration) = seekKeyTarget(key, position, durationMs, step, page)

    @Test
    fun arrowsMoveByOneStep() {
        assertEquals(15_000L, target(Key.DirectionRight, 10_000))
        assertEquals(5_000L, target(Key.DirectionLeft, 10_000))
    }

    @Test
    fun movesStopAtTheEnds() {
        assertEquals(0L, target(Key.DirectionLeft, 2_000))
        assertEquals(0L, target(Key.PageDown, 20_000))
        assertEquals(duration, target(Key.PageUp, duration - 10_000))
        assertEquals(duration, target(Key.DirectionRight, duration - 1_000))
    }

    @Test
    fun pageKeysMoveByTheBigStep() {
        assertEquals(70_000L, target(Key.PageUp, 40_000))
        assertEquals(10_000L, target(Key.PageDown, 40_000))
    }

    @Test
    fun homeAndEndGoToTheEnds() {
        assertEquals(0L, target(Key.MoveHome, 90_000))
        assertEquals(duration, target(Key.MoveEnd, 90_000))
    }

    @Test
    fun otherKeysAreLeftAlone() {
        assertNull(target(Key.A, 10_000))
        assertNull(target(Key.Spacebar, 10_000))
    }

    @Test
    fun anUnknownLengthTakesNoKeys() {
        listOf(Key.DirectionRight, Key.DirectionLeft, Key.PageUp, Key.PageDown, Key.MoveHome, Key.MoveEnd, Key.A).forEach {
            assertNull(target(it, 0, durationMs = 0), "$it moved a bar with no length")
        }
    }
}
