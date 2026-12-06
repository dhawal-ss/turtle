package app.turtleplayer.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.TurtleUpdateCheck
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_update_body
import app.turtleplayer.ui.generated.resources.shell_update_body_desktop
import app.turtleplayer.ui.generated.resources.shell_update_later
import app.turtleplayer.ui.generated.resources.shell_update_open
import app.turtleplayer.ui.generated.resources.shell_update_ready_body
import app.turtleplayer.ui.generated.resources.shell_update_ready_title
import app.turtleplayer.ui.generated.resources.shell_update_restart
import app.turtleplayer.ui.generated.resources.shell_update_title
import com.metrolist.shared.turtle.DialogSlot
import com.metrolist.shared.utils.openUrl
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What to tell the person about a newer Turtle, if anything. Android updates through upstream's
 * updater and says nothing here.
 *
 * - [newer]: a release this copy can't install itself (iPhone and iPad, or a desktop copy Turtle
 *   can't write to). The dialog opens the releases page.
 * - [ready]: a desktop update that is downloaded and unpacked. It installs when Turtle quits; the
 *   dialog offers to restart now.
 *
 * Either dialog shows once per version and closes with "Not now", a tap outside or Escape.
 */
object TurtleUpdateNotice {
    internal var newer by mutableStateOf<TurtleUpdateCheck.Newer?>(null)
    internal var ready by mutableStateOf<TurtleUpdateCheck.Newer?>(null)

    /** Where "offered once" is kept; desktop keeps its own (`TurtleDesktopUpdates`). */
    var book: TurtleUpdateCheck.Bookkeeping = TurtleUpdateCheck.SettingsBookkeeping

    /** What the releases dialog says. iOS's names the IPA. */
    internal var body: StringResource = Res.string.shell_update_body

    /** Installs the staged update now and opens Turtle again. Set on desktop. */
    var restart: (() -> Unit)? = null

    /** Asks whether a newer Turtle with a file ending in [fileSuffix] is out, and shows the notice if so. */
    suspend fun check(installed: String, fileSuffix: String) {
        TurtleUpdateCheck.check(installed, fileSuffix, book)?.let { newer = it }
    }

    /** Offers the releases page for [release], from a desktop copy that can't install it. */
    fun offerReleasesPage(release: TurtleUpdateCheck.Newer) {
        body = Res.string.shell_update_body_desktop
        newer = release
    }

    /** Says [release] is downloaded and will install when Turtle quits. */
    fun offerRestart(release: TurtleUpdateCheck.Newer) {
        ready = release
    }
}

/**
 * Says a newer Turtle is out (or ready to install), in Shell's dialog card. It draws nothing until
 * there is something to say, and sits with Shell's navigation, which is on screen on every platform.
 */
@Composable
internal fun ShellUpdateNotice(open: (String) -> Unit = ::openUrl) {
    val scope = rememberCoroutineScope()
    TurtleUpdateNotice.ready?.let { release ->
        val close = {
            TurtleUpdateNotice.ready = null
            scope.launch { TurtleUpdateCheck.offered(release.version, TurtleUpdateNotice.book) }
            Unit
        }
        UpdateDialog(
            title = stringResource(Res.string.shell_update_ready_title, release.version),
            body = stringResource(Res.string.shell_update_ready_body),
            action = stringResource(Res.string.shell_update_restart),
            onAction = {
                close()
                TurtleUpdateNotice.restart?.invoke()
            },
            onClose = close,
        )
        return
    }
    val newer = TurtleUpdateNotice.newer ?: return
    val close = {
        TurtleUpdateNotice.newer = null
        scope.launch { TurtleUpdateCheck.offered(newer.version, TurtleUpdateNotice.book) }
        Unit
    }
    UpdateDialog(
        title = stringResource(Res.string.shell_update_title, newer.version),
        body = stringResource(TurtleUpdateNotice.body),
        action = stringResource(Res.string.shell_update_open),
        onAction = {
            open(newer.page)
            close()
        },
        onClose = close,
    )
}

@Composable
private fun UpdateDialog(title: String, body: String, action: String, onAction: () -> Unit, onClose: () -> Unit) {
    ShellDialog(
        DialogSlot(
            onDismissRequest = onClose,
            confirmButton = { ShellDialogButton(action, primary = true, onClick = onAction) },
            dismissButton = { ShellDialogButton(stringResource(Res.string.shell_update_later), onClick = onClose) },
            icon = null,
            title = { Text(title) },
            text = { Text(body) },
            properties = DialogProperties(),
        ),
    )
}
