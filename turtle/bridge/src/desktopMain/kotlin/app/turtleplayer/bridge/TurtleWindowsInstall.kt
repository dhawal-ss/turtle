package app.turtleplayer.bridge

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File

/**
 * Keeps the version in Windows' "Installed apps" right after Turtle updates itself.
 *
 * The installer (`turtle/windows/Turtle.iss`) writes that entry once, and [TurtleSelfUpdate] then
 * replaces the app without it. A copy from the zip has no entry and gets none.
 */
object TurtleWindowsInstall {
    /** Inno Setup's name for the installer's `AppId`, which must stay the same. */
    const val ENTRY = "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Turtle.Desktop_is1"

    /** Whether the entry for the copy in [installedIn] belongs to the Turtle in [root] and names another version. */
    internal fun outdated(root: File, version: String, installedIn: String?, listed: String?): Boolean =
        installedIn != null && File(installedIn).path.equals(root.path, ignoreCase = true) && listed != version

    fun refresh(root: File, version: String) {
        if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, ENTRY)) return
        fun read(name: String) =
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, ENTRY, name)) Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, ENTRY, name) else null
        if (outdated(root, version, read("InstallLocation"), read("DisplayVersion"))) {
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, ENTRY, "DisplayVersion", version)
        }
    }
}
