@file:Suppress("FunctionName")

package app.turtleplayer.ui

import app.turtleplayer.bridge.TurtleBridge
import com.metrolist.shared.MainViewController
import com.metrolist.shared.playback.MusicPlayer
import com.metrolist.shared.turtle.TurtleUiSlots
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.mp.KoinPlatform
import platform.UIKit.UIViewController

/**
 * Turtle's way into the iPhone and iPad app. Android and desktop load [turtleAppModule] from a hook
 * line in their own startup; iOS has no such line. Its app is upstream's Xcode project, and
 * `turtle/scripts/build-ios.sh` points that project's one Compose entry at [TurtleMainViewController]
 * in a copy it makes for the build, so upstream's files stay as they are.
 */
object TurtleIos {
    private var started = false
    private val scope = MainScope()

    /** Loads Turtle after upstream's own start. Safe to call again. */
    fun start() {
        if (started) return
        started = true
        val koin = KoinPlatform.getKoinOrNull()
        if (koin != null) {
            load(koin)
            return
        }
        // Upstream starts Koin late on the one launch that opens on a crash report, when that report is closed.
        scope.launch {
            var late = KoinPlatform.getKoinOrNull()
            while (late == null) {
                delay(KOIN_POLL_MS)
                late = KoinPlatform.getKoinOrNull()
            }
            load(late)
        }
    }

    private fun load(koin: Koin) {
        // Creating the module's eager singles starts our runtime and fills Shell's slots.
        koin.loadModules(listOf(turtleAppModule), createEagerInstances = true)
        // The iOS player is upstream's own code in :shared, which cannot call the bridge (HOOKS.md #76).
        TurtleUiSlots.rankRadio = { page, seedId, songsOnly -> TurtleBridge.rankRadio(page, seedId, songsOnly) }
        val player = koin.get<MusicPlayer>()
        TurtleBridge.observePlayer(scope, player.currentSong, player.isPlaying, player.onEOF)
    }

    private const val KOIN_POLL_MS = 100L
}

/** Upstream's root view controller, with Turtle loaded before its first frame. */
fun TurtleMainViewController(): UIViewController {
    TurtleIos.start()
    return MainViewController()
}
