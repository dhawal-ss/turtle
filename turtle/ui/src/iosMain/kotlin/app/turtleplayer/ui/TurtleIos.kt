@file:Suppress("FunctionName")

package app.turtleplayer.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.bridge.TvPairing
import app.turtleplayer.bridge.TvSendResult
import app.turtleplayer.bridge.TvSignIn
import app.turtleplayer.ui.screens.PhoneTvSignIn
import app.turtleplayer.ui.screens.TurtleUpdateNotice
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.MainViewController
import com.metrolist.shared.handleOpenUrl
import com.metrolist.shared.playback.MusicPlayer
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.TurtleUiSlots
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.mp.KoinPlatform
import platform.Foundation.NSBundle
import platform.UIKit.UIApplication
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
        // Upstream's iOS update notice reads Metrolist's releases and would send people there to
        // "update", so it stays off. Turtle's own (TurtleUpdateNotice) reads Turtle's releases, and
        // speaks up only for a release that carries an iOS file.
        Settings.shared.checkForUpdates = false
        installedVersion()?.let { version -> scope.launch { TurtleUpdateNotice.check(version, IOS_FILE) } }
        val player = koin.get<MusicPlayer>()
        TurtleBridge.observePlayer(scope, player.currentSong, player.isPlaying, player.onEOF)
    }

    /**
     * The phone's half of signing a TV in, as `TvSignInActivity` is on Android: the page a TV serves
     * opens the app with a `turtle-tv://signin` link, and nothing is sent until the account, the TV
     * and the four digits have been seen and confirmed ([PhoneTvSignIn]). iOS asks about the local
     * network itself, at the first connection, so there is no permission step of ours here.
     */
    fun showTvSignIn(url: String) {
        // Signing in needs upstream's account, which is not there on the launch that opens on a crash report.
        if (KoinPlatform.getKoinOrNull() == null) return
        val presenter = topViewController() ?: return
        val link = TvPairing.parse(url)
        var shown: UIViewController? = null
        val screen =
            ComposeUIViewController {
                ShellTheme {
                    val account = remember { TvSignIn.account() }
                    PhoneTvSignIn(
                        link = link,
                        account = account,
                        allowed = true,
                        onAllow = {},
                        // Signed out is caught before Confirm shows; a session lost in between counts as refused.
                        send = { TvSignIn.send(it) ?: TvSendResult.Rejected },
                        close = { shown?.dismissViewControllerAnimated(true, completion = null) },
                    )
                }
            }
        shown = screen
        presenter.presentViewController(screen, animated = true, completion = null)
    }

    /** The version `build-ios.sh` wrote into the app from `turtle/branding.properties`. */
    private fun installedVersion(): String? = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String

    /** The controller on top of whatever the app is showing, sheets included. */
    private fun topViewController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (true) top = top?.presentedViewController ?: return top
    }

    private const val KOIN_POLL_MS = 100L

    /** What a release must carry to be offered here: the file a sideloading tool installs. */
    private const val IOS_FILE = ".ipa"
}

/**
 * Every link the app is opened with. A TV's sign-in link goes to Turtle's confirm screen; all
 * others are upstream's (its sign-in callbacks). `build-ios.sh` points the Swift app here.
 */
fun turtleOpenUrl(url: String) {
    if (url.startsWith("${TvPairing.SCHEME}:")) TurtleIos.showTvSignIn(url) else handleOpenUrl(url)
}

/** Upstream's root view controller, with Turtle loaded before its first frame. */
fun TurtleMainViewController(): UIViewController {
    TurtleIos.start()
    return MainViewController()
}
