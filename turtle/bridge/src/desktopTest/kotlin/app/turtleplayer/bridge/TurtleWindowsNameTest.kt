package app.turtleplayer.bridge

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class TurtleWindowsNameTest {
    private val exe = File("D:/Turtle-windows-x64/Turtle.exe")

    private fun stale(file: File, vararg remembered: Pair<String, String>) =
        TurtleWindowsName.stale(file) { name -> remembered.firstOrNull { "${file.path}.${it.first}" == name }?.second }

    @Test
    fun aNameFromAnOlderVersionInTheSameFolderIsForgotten() {
        assertEquals(
            listOf("${exe.path}.FriendlyAppName", "${exe.path}.ApplicationCompany"),
            stale(exe, "FriendlyAppName" to "Metrolist", "ApplicationCompany" to "MetrolistGroup"),
        )
    }

    @Test
    fun turtlesOwnNameAndAFolderWindowsNeverSawAreLeftAlone() {
        assertEquals(emptyList(), stale(exe, "FriendlyAppName" to "Turtle", "ApplicationCompany" to "Turtle"))
        assertEquals(emptyList(), stale(exe))
    }

    /** Run from Gradle the program is Java, and an installed Metrolist is not ours to rename. */
    @Test
    fun otherProgramsKeepTheirNames() {
        for (other in listOf("java.exe", "Metrolist.exe")) {
            assertEquals(emptyList(), stale(File("D:/x/$other"), "FriendlyAppName" to "Metrolist"))
        }
    }
}
