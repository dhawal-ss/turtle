package app.turtleplayer.bridge

import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.ptr.IntByReference
import java.util.concurrent.TimeUnit

internal actual fun systemReducesMotion(): Boolean {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        os.startsWith("windows") -> windowsReducesMotion()
        os.startsWith("mac") -> macReducesMotion()
        else -> SystemMotionReads.gnome(gnomeEnableAnimations())
    }
}

/** SPI_GETCLIENTAREAANIMATION (winuser.h); jna-platform's User32 has no SystemParametersInfo. */
private const val SPI_GETCLIENTAREAANIMATION = 0x1042

/** Settings > Accessibility > Visual effects > Animation effects. */
private fun windowsReducesMotion(): Boolean {
    val animation = IntByReference(1)
    val call = Function.getFunction("user32", "SystemParametersInfoW", Function.ALT_CONVENTION)
    val ok = call.invokeInt(arrayOf<Any?>(SPI_GETCLIENTAREAANIMATION, 0, animation, 0)) != 0
    return SystemMotionReads.windows(ok, animation.value)
}

/** NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion (safe from any thread). */
private fun macReducesMotion(): Boolean {
    // NSWorkspace lives in AppKit, which AWT has loaded by the time Shell asks.
    runCatching { NativeLibrary.getInstance("AppKit") }
    val objc = NativeLibrary.getInstance("objc")
    val getClass = objc.getFunction("objc_getClass")
    val selector = objc.getFunction("sel_registerName")
    val send = objc.getFunction("objc_msgSend")
    val workspaceClass = getClass.invokePointer(arrayOf<Any?>("NSWorkspace")) ?: return false
    val shared = send.invokePointer(arrayOf<Any?>(workspaceClass, selector.invokePointer(arrayOf<Any?>("sharedWorkspace")))) ?: return false
    val reduce = send.invokeInt(arrayOf<Any?>(shared, selector.invokePointer(arrayOf<Any?>("accessibilityDisplayShouldReduceMotion"))))
    // A BOOL: only the low byte is defined.
    return (reduce and 0xFF) != 0
}

/** GNOME's Settings > Accessibility > Reduce Animation; null when gsettings is missing or slow. */
private fun gnomeEnableAnimations(): String? {
    val process = ProcessBuilder("gsettings", "get", "org.gnome.desktop.interface", "enable-animations")
        .redirectErrorStream(true)
        .start()
    if (!process.waitFor(1, TimeUnit.SECONDS)) {
        process.destroy()
        return null
    }
    return process.inputStream.bufferedReader().use { it.readText() }
}
