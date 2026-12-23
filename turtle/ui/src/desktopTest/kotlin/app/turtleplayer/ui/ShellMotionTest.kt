package app.turtleplayer.ui

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import app.turtleplayer.ui.theme.ShellMotion
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Audit a11y-i18n-13: under the OS reduce-motion setting every ShellMotion spec snaps. */
class ShellMotionTest {
    @AfterTest
    fun cleanUp() {
        ShellMotion.reduced = false
    }

    @Test
    fun reducedMotionSnapsEverySpec() {
        ShellMotion.reduced = true
        assertIs<SnapSpec<*>>(ShellMotion.emphasized<Float>())
        assertIs<SnapSpec<*>>(ShellMotion.spring<Float>(40))
        assertIs<SnapSpec<*>>(ShellMotion.exit<Float>())
        assertIs<SnapSpec<*>>(ShellMotion.timed<Float>(600))
    }

    @Test
    fun otherwiseTheTweensKeepTheirDurationsAndDelays() {
        ShellMotion.reduced = false
        val emphasized = assertIs<TweenSpec<*>>(ShellMotion.emphasized<Float>(20))
        assertEquals(ShellMotion.EMPHASIZED_MS to 20, emphasized.durationMillis to emphasized.delay)
        val spring = assertIs<TweenSpec<*>>(ShellMotion.spring<Float>(40))
        assertEquals(ShellMotion.SPRING_MS to 40, spring.durationMillis to spring.delay)
        val exit = assertIs<TweenSpec<*>>(ShellMotion.exit<Float>())
        assertEquals(ShellMotion.EXIT_MS to 0, exit.durationMillis to exit.delay)
        assertEquals(listOf(300, 360, 150), listOf(emphasized.durationMillis, spring.durationMillis, exit.durationMillis))
    }
}
