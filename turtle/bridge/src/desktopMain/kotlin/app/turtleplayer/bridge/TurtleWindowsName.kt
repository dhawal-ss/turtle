package app.turtleplayer.bridge

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File

/**
 * Makes Windows show "Turtle" in the taskbar's menu after an update.
 *
 * Windows reads a program's name from its file once and remembers it by the file's location. It never
 * looks again, so a Turtle.exe unpacked over a build from before 22 December 2026, whose details still
 * said Metrolist, keeps that name there. Forgetting it makes Windows read the new file.
 */
object TurtleWindowsName {
    private const val NAMES = "Software\\Classes\\Local Settings\\Software\\Microsoft\\Windows\\Shell\\MuiCache"
    private val remembered = listOf("FriendlyAppName", "ApplicationCompany")

    /** The remembered details of [exe] that aren't Turtle's. Only for Turtle's own launcher: run from Gradle, the program is Java. */
    internal fun stale(exe: File, read: (String) -> String?): List<String> =
        if (!exe.name.equals("Turtle.exe", ignoreCase = true)) emptyList()
        else remembered.map { "${exe.path}.$it" }.filter { name -> read(name).let { it != null && it != "Turtle" } }

    /** Before the first window: the taskbar asks for the name when its button appears. */
    fun refreshAtStartup() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        runCatching {
            val exe = System.getProperty("jpackage.app-path") ?: ProcessHandle.current().info().command().orElse(null) ?: return
            stale(File(exe)) { name ->
                if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, NAMES, name)) Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, NAMES, name) else null
            }.forEach { Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, NAMES, it) }
        }
    }
}
