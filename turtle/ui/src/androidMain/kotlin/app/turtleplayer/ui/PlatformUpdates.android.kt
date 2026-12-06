package app.turtleplayer.ui

import app.turtleplayer.bridge.TurtleBridge
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val AUTO_INSTALL_DEFAULT = "update_auto_install_default_v1"

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * Upstream's Android updater downloads Turtle's releases and installs them in the app (HOOKS.md
 * #64). Its automatic install is off by default; Turtle turns it on once, so after Android's
 * one-time "install unknown apps" permission an update installs by itself when nothing is playing
 * (Android 12 and later). Settings, Updates still turns it off, and that choice is kept.
 */
internal actual fun startPlatformUpdates() {
    scope.launch {
        runCatching {
            if (TurtleBridge.uiPref(AUTO_INSTALL_DEFAULT) == null) {
                Settings.shared.autoInstallUpdates = true
                TurtleBridge.setUiPref(AUTO_INSTALL_DEFAULT, "1")
            }
        }
    }
}
