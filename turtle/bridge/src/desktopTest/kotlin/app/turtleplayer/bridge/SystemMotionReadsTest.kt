package app.turtleplayer.bridge

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SystemMotionReadsTest {
    @Test
    fun windowsReducesOnlyWhenTheCallWorkedAndAnimationsAreOff() {
        assertTrue(SystemMotionReads.windows(callOk = true, clientAreaAnimation = 0), "Animation effects off")
        assertFalse(SystemMotionReads.windows(callOk = true, clientAreaAnimation = 1), "Animation effects on")
        assertFalse(SystemMotionReads.windows(callOk = false, clientAreaAnimation = 0), "the call failed: the value means nothing")
    }

    @Test
    fun gnomeReducesOnlyWhenAnimationsAreDisabled() {
        assertTrue(SystemMotionReads.gnome("false\n"), "enable-animations false, as gsettings prints it")
        assertFalse(SystemMotionReads.gnome("true"), "enable-animations true")
        assertFalse(SystemMotionReads.gnome(null), "gsettings missing or timed out")
        assertFalse(SystemMotionReads.gnome("No such schema “org.gnome.desktop.interface”"), "not GNOME")
    }

    @Test
    fun readingTheMachineSettingNeverThrows() = runTest {
        // Whatever this machine says; the point is that every platform branch answers.
        println("TurtleSystemMotion.reduced() on this machine: ${TurtleSystemMotion.reduced()}")
    }
}
