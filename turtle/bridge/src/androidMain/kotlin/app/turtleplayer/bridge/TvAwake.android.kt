package app.turtleplayer.bridge

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.PowerManager
import org.koin.core.context.GlobalContext

/**
 * Android TV and Google TV only. A screen-dim wake lock is the one thing that stops the screensaver
 * from starting; the window's keep-screen-on flag would only work while Turtle is in front, and
 * music keeps playing when someone goes back to the TV's home screen. ON_AFTER_RELEASE restarts the
 * TV's idle timer on pause, so the screensaver comes the usual ten minutes later, not at once.
 */
internal actual fun tvScreenLock(): ScreenLock? {
    val context = GlobalContext.getOrNull()?.getOrNull<Context>() ?: return null
    val tv = context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    if (!tv) return null
    val power = context.getSystemService(PowerManager::class.java) ?: return null
    @Suppress("DEPRECATION") // Still the only way for a background service to keep the screen on.
    val lock = power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "turtle:tv-playing")
    lock.setReferenceCounted(false)
    return object : ScreenLock {
        override fun hold(forMs: Long) {
            if (!lock.isHeld) DriveLog.line("tv", "playing: screen kept on")
            lock.acquire(forMs)
        }

        override fun letGo() {
            if (!lock.isHeld) return
            lock.release()
            DriveLog.line("tv", "not playing: screen lock let go")
        }
    }
}
