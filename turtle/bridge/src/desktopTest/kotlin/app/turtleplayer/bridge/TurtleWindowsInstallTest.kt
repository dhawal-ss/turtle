package app.turtleplayer.bridge

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurtleWindowsInstallTest {
    private val root = File("C:/Users/x/AppData/Local/Programs/Turtle")
    private val location = root.path + File.separator

    @Test
    fun theEntryFollowsAnUpdateTurtleMadeItself() {
        assertTrue(TurtleWindowsInstall.outdated(root, "0.1.7", location, "0.1.6"))
        assertFalse(TurtleWindowsInstall.outdated(root, "0.1.7", location, "0.1.7"))
    }

    /** Someone can have an installed Turtle and an unzipped one. */
    @Test
    fun aCopyFromTheZipLeavesTheInstalledOnesEntryAlone() {
        assertFalse(TurtleWindowsInstall.outdated(File("D:/Turtle-windows-x64"), "0.1.7", location, "0.1.6"))
        assertFalse(TurtleWindowsInstall.outdated(root, "0.1.7", null, null))
    }

    @Test
    fun theInstallerStillUsesTheIdTheEntryIsNamedAfter() {
        val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "turtle/windows/Turtle.iss") }.first(File::isFile)
        val id = script.readLines().single { it.startsWith("AppId=") }.removePrefix("AppId=")
        assertContains(TurtleWindowsInstall.ENTRY, "\\${id}_is1")
    }
}
