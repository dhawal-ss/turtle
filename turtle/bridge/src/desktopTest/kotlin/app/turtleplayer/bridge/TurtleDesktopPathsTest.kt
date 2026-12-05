package app.turtleplayer.bridge

import com.metrolist.shared.turtle.TurtleDesktopPaths
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** HOOKS.md #67: upstream's one fallback line asks [TurtleDesktopPaths.home] for each of its four homes. */
class TurtleDesktopPathsTest {
    @Test
    fun `each of upstream's homes maps to Turtle's own folder`() {
        assertEquals(TurtleDesktopPaths.dataHome, TurtleDesktopPaths.home(".local/share"))
        assertEquals(TurtleDesktopPaths.configHome, TurtleDesktopPaths.home(".config"))
        assertEquals(TurtleDesktopPaths.stateHome, TurtleDesktopPaths.home(".local/state"))
        assertEquals(TurtleDesktopPaths.cacheHome, TurtleDesktopPaths.home(".cache"))
    }

    @Test
    fun `the four homes are different folders under one root`() {
        val homes = listOf(".local/share", ".config", ".local/state", ".cache").map(TurtleDesktopPaths::home)
        assertEquals(4, homes.toSet().size)
        homes.forEach { assertEquals(TurtleDesktopPaths.root(), it.parentFile) }
    }

    @Test
    fun `a home upstream adds later still lands under Turtle's root`() {
        assertEquals(File(TurtleDesktopPaths.root(), "runtime"), TurtleDesktopPaths.home(".local/runtime"))
        assertEquals(File(TurtleDesktopPaths.root(), "data"), TurtleDesktopPaths.home(""))
    }
}
