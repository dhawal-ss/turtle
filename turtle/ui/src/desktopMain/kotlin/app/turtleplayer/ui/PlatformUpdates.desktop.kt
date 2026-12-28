package app.turtleplayer.ui

import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.bridge.TurtleSelfUpdate
import app.turtleplayer.bridge.TurtleStartCache
import app.turtleplayer.bridge.TurtleUpdateCheck
import app.turtleplayer.bridge.TurtleWindowsInstall
import app.turtleplayer.ui.screens.TurtleUpdateNotice
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.update.ReleaseVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

internal actual fun startPlatformUpdates() = TurtleDesktopUpdates.start()

/**
 * Turtle keeping itself up to date on Windows, macOS and Linux.
 *
 * At start and then hourly it asks for a newer release with this platform's file. When the running
 * copy can update itself ([TurtleSelfUpdate.installation]) it downloads and unpacks the release in
 * the background, then says it's ready: it installs when Turtle quits, or straight away with
 * "Restart now". When it can't (a development run, a folder Turtle can't write to, a CPU with no
 * build), or the download fails, it offers the releases page instead. Each version is offered once.
 *
 * Its bookkeeping is Turtle's own: upstream's desktop updater writes the shared update settings
 * when it checks, which would otherwise hide Turtle's offer. Turtle's notice also replaces
 * upstream's "update available" snackbar, which would show beside it and lead to a page that can
 * only open the releases page: once, Turtle copies the person's choice of update notices into its
 * own setting and turns upstream's off. Upstream still checks, for the account menu's update row.
 */
internal object TurtleDesktopUpdates {
    // Keeping Turtle up to date must never take Turtle down: whatever this throws, an Error from a
    // class that will not load included, ends here and not in the app's crash dialog.
    private val quiet = CoroutineExceptionHandler { _, e -> println("[Turtle] updates: stopped checking: $e") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + quiet)
    private val started = AtomicBoolean(false)

    private object Book : TurtleUpdateCheck.Bookkeeping {
        override suspend fun wanted() = Settings.shared.checkForUpdates && TurtleBridge.uiPref(NOTICES) != "off"
        override suspend fun lastAttemptMs() = TurtleBridge.uiPref(LAST_CHECK)?.toLongOrNull() ?: 0L
        override suspend fun setLastAttemptMs(value: Long) = TurtleBridge.setUiPref(LAST_CHECK, value.toString())
        override suspend fun announced() = TurtleBridge.uiPref(OFFERED).orEmpty()
        override suspend fun setAnnounced(version: String) = TurtleBridge.setUiPref(OFFERED, version)
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        TurtleUpdateNotice.book = Book
        scope.launch {
            runCatching { takeOverNotices() }
            val installed = BuildConfig.APP_VERSION
            val installation = runCatching { TurtleSelfUpdate.installation() }.getOrNull()
            installation?.let { runCatching { resume(it, installed) } }
            if (installation?.kind == TurtleSelfUpdate.Kind.WINDOWS_FOLDER) {
                // A folder unzipped in another time zone opens slowly until this has run once.
                runCatching { TurtleStartCache.repair(installation.target) }
                runCatching { TurtleWindowsInstall.refresh(installation.target, installed) }
            }
            val suffix = runCatching { TurtleSelfUpdate.fileSuffix() }.getOrNull() ?: return@launch
            while (isActive) {
                try {
                    checkOnce(installed, suffix, installation)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A failed check is tried again next hour.
                }
                delay(1.hours)
            }
        }
    }

    private suspend fun takeOverNotices() {
        if (TurtleBridge.uiPref(NOTICES) != null) return
        TurtleBridge.setUiPref(NOTICES, if (Settings.shared.updateNotifications) "on" else "off")
        Settings.shared.updateNotifications = false
    }

    /** An update staged by an earlier run and not installed yet (Turtle was killed) installs on this quit. */
    private fun resume(installation: TurtleSelfUpdate.Installation, installed: String) {
        TurtleSelfUpdate.cleanUp(installation)
        val staged = TurtleSelfUpdate.stagedVersion(installation) ?: return
        if (isNewer(staged, installed)) {
            ready(installation)
        } else {
            TurtleSelfUpdate.discardStaged(installation)
        }
    }

    private suspend fun checkOnce(installed: String, suffix: String, installation: TurtleSelfUpdate.Installation?) {
        val release = TurtleUpdateCheck.check(installed, suffix, Book) ?: return
        val asset = release.asset
        // Already downloaded and waiting (the dialog for it is still open, or was closed this run).
        if (installation != null && TurtleSelfUpdate.stagedVersion(installation) == release.version) return
        if (installation == null || asset?.sha256 == null) {
            TurtleUpdateNotice.offerReleasesPage(release)
            return
        }
        try {
            val file = TurtleSelfUpdate.download(installation, asset)
            TurtleSelfUpdate.stage(installation, file, release.version)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TurtleUpdateNotice.offerReleasesPage(release)
            return
        }
        ready(installation)
        TurtleUpdateNotice.offerRestart(release)
    }

    private fun ready(installation: TurtleSelfUpdate.Installation) {
        TurtleSelfUpdate.applyOnExit(installation, restartNow = false)
        TurtleUpdateNotice.restart = {
            TurtleSelfUpdate.applyOnExit(installation, restartNow = true)
            quitForUpdate(TurtleUiSlots.desktopQuit)
        }
    }

    /**
     * Ends Turtle so the update can go in. It has to be the app's own way of closing: ending the program
     * straight from a click waits for the very thread that was clicked, so Turtle stayed behind without a
     * window and kept its files in use. Should closing get stuck anyway, [end] stops Turtle after [patience].
     */
    internal fun quitForUpdate(
        quit: (() -> Unit)?,
        patience: Duration = 15.seconds,
        end: () -> Unit = { Runtime.getRuntime().halt(0) },
    ) {
        thread(isDaemon = true, name = "TurtleRestart") {
            if (quit == null || runCatching(quit).isFailure) thread(isDaemon = true) { exitProcess(0) }
            Thread.sleep(patience.inWholeMilliseconds)
            end()
        }
    }

    private fun isNewer(version: String, than: String): Boolean {
        val a = ReleaseVersion.parse(version) ?: return false
        val b = ReleaseVersion.parse(than) ?: return false
        return a > b
    }

    private const val LAST_CHECK = "update_last_check"
    private const val OFFERED = "update_offered"
    private const val NOTICES = "update_notices"
}
