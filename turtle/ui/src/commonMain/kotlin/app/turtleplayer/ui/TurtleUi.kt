package app.turtleplayer.ui

import androidx.compose.material3.ColorScheme
import app.turtleplayer.bridge.turtleModule
import app.turtleplayer.ui.screens.ShellDesktopPlayerBar
import app.turtleplayer.ui.screens.ShellHome
import app.turtleplayer.ui.screens.ShellHomeRows
import app.turtleplayer.ui.screens.ShellMiniPlayer
import app.turtleplayer.ui.screens.ShellNavigation
import app.turtleplayer.ui.screens.ShellNowPlaying
import app.turtleplayer.ui.screens.ShellSearch
import app.turtleplayer.ui.theme.ShellColors
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellThemes
import app.turtleplayer.ui.theme.shellMaterialScheme
import app.turtleplayer.ui.theme.shellMaterialTypography
import com.metrolist.shared.settings.AppLayout
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.ThemeMode
import com.metrolist.shared.turtle.TurtleUiSlots
import org.koin.core.module.Module
import org.koin.dsl.module

/** Switches upstream's screens to Shell, the Turtle Player design (see turtle/HOOKS.md). */
object TurtleUi {
    private var cachedScheme: Triple<ShellColors, Boolean, ColorScheme>? = null

    fun install() {
        // Every launch, before desktop's first frame (Koin creates this at start), so a Stage layout
        // from Metrolist or a restored backup never shows. The same holds for a light theme.
        Settings.shared.let { s -> shellAppLayout(s.appLayout).let { if (it != s.appLayout) s.appLayout = it } }
        Settings.shared.let { s ->
            shellThemeMode(s.themeMode, s.autoPureBlack).let { if (it != s.themeMode) s.themeMode = it }
        }
        app.turtleplayer.ui.theme.ShellPalettes.restore()
        ShellHomeRows.restore()
        app.turtleplayer.ui.components.ShellTv.restore()
        app.turtleplayer.ui.theme.readSystemMotionEarly()
        startPlatformUpdates()
        TurtleUiSlots.home = { ShellHome(it) }
        TurtleUiSlots.search = { ShellSearch(it) }
        TurtleUiSlots.miniPlayer = { ShellMiniPlayer(it) }
        TurtleUiSlots.player = { ShellNowPlaying(it) }
        TurtleUiSlots.navigation = {
            ShellNavigation(it)
            app.turtleplayer.ui.screens.ShellUpdateNotice()
        }
        TurtleUiSlots.desktopPlayerBar = { ShellDesktopPlayerBar(it) }
        // Shell is dark only: upstream's chrome (desktop title bar, window background, caption buttons)
        // takes Shell's scheme even when the OS is light, so no light frame shows around Shell.
        TurtleUiSlots.colorScheme = { _ -> appScheme() }
        TurtleUiSlots.typography = { shellMaterialTypography() }
        TurtleUiSlots.playlistPicker = { app.turtleplayer.ui.screens.ShellPlaylistPicker(it) }
        TurtleUiSlots.hideSupportPrompt = true
        TurtleUiSlots.hideAccountMenuLicense = true
        TurtleUiSlots.hideListenTogether = true // the product owner scrapped Listen Together (20 Nov 2026)
        TurtleUiSlots.dialog = { app.turtleplayer.ui.screens.ShellDialog(it) }
        TurtleUiSlots.artistPage = { app.turtleplayer.ui.screens.ShellArtistPage(it) }
        TurtleUiSlots.playlistPage = { app.turtleplayer.ui.screens.ShellPlaylistPage(it) }
        TurtleUiSlots.albumPage = { app.turtleplayer.ui.screens.ShellAlbumPage(it) }
        TurtleUiSlots.libraryPage = { app.turtleplayer.ui.screens.ShellLibraryPage(it) }
        TurtleUiSlots.settingsScreen = { app.turtleplayer.ui.screens.ShellSettingsScreen(it) }
        TurtleUiSlots.menuHeader = { app.turtleplayer.ui.screens.ShellMenuHeader(it) }
        TurtleUiSlots.menuPrimaryActions = { app.turtleplayer.ui.screens.ShellMenuPrimaryActions(it) }
        TurtleUiSlots.menuActionGroup = { app.turtleplayer.ui.screens.ShellMenuActionGroup(it) }
        TurtleUiSlots.menuSurface = { app.turtleplayer.ui.screens.ShellMenuSurface(it) }
        TurtleUiSlots.podcastPage = { app.turtleplayer.ui.screens.ShellPodcastPage(it) }
        TurtleUiSlots.statisticsPage = { app.turtleplayer.ui.screens.ShellListeningPage(it) }
        TurtleUiSlots.homeTopBarAction = app.turtleplayer.ui.screens.themeTopBarAction()
        TurtleUiSlots.floatingActionsHidden = { app.turtleplayer.ui.components.ShellTv.active }
        TurtleUiSlots.snackbar = { app.turtleplayer.ui.components.ShellSnackbar.showIfHosted(it) }
        TurtleUiSlots.seekRefused = { app.turtleplayer.ui.components.showSeekRefused() }
        TurtleUiSlots.damagedDownload = { title, repair -> app.turtleplayer.ui.components.showDamagedDownload(title, repair) }
    }

    /** Shell's scheme for the whole app; reading [ShellThemes.active] recomposes the app when the theme changes. */
    private fun appScheme(): ColorScheme {
        val colors = ShellThemes.active
        val desktop = ShellPlatform.desktop
        cachedScheme?.let { (c, d, scheme) -> if (c == colors && d == desktop) return scheme }
        return shellMaterialScheme(colors, desktop).also { cachedScheme = Triple(colors, desktop, it) }
    }
}

/**
 * The layout upstream's desktop app draws under Shell. Shell has no Stage layout and offers no way to
 * pick one, but a Stage layout carried over from Metrolist (the data copy or a restored backup) makes
 * upstream draw its top-bar player instead of Shell's bar (`when (Settings.shared.appLayout)` in desktop
 * Main.kt). COMFORTABLE already draws upstream's standard layout, so it is left alone.
 */
internal fun shellAppLayout(current: AppLayout): AppLayout =
    when (current) {
        AppLayout.FOCUSED, AppLayout.DYNAMIC -> AppLayout.EXPRESS
        else -> current
    }

/**
 * The theme upstream draws under Shell. Shell is dark only and hides upstream's theme control, so
 * upstream's own theme (Android system-bar icons, window background, desktop chrome) must resolve dark,
 * or a light-mode phone shows near-invisible status-bar icons over Shell. Applied every launch: a
 * restored backup or Metrolist's data can bring back LIGHT or AUTO. AUTO with pure black in auto mode
 * becomes PURE_BLACK, so the listener's black surfaces stay; [autoPureBlack] only counts in AUTO.
 */
internal fun shellThemeMode(current: ThemeMode, autoPureBlack: Boolean): ThemeMode =
    when (current) {
        ThemeMode.AUTO -> if (autoPureBlack) ThemeMode.PURE_BLACK else ThemeMode.DARK
        ThemeMode.LIGHT -> ThemeMode.DARK
        ThemeMode.DARK, ThemeMode.PURE_BLACK -> current
    }

/**
 * Everything Turtle Player adds: the bridge (engines on upstream) plus Shell. The apps load this one
 * module after upstream's; creating it installs Shell's screens.
 */
val turtleAppModule: Module = module {
    includes(turtleModule)
    single(createdAtStart = true) { TurtleUi.install() }
}
