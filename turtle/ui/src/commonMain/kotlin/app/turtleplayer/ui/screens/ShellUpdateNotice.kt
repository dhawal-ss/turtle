package app.turtleplayer.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.TurtleUpdateCheck
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_update_body
import app.turtleplayer.ui.generated.resources.shell_update_later
import app.turtleplayer.ui.generated.resources.shell_update_open
import app.turtleplayer.ui.generated.resources.shell_update_title
import com.metrolist.shared.turtle.DialogSlot
import com.metrolist.shared.utils.openUrl
import org.jetbrains.compose.resources.stringResource

/**
 * The newer Turtle to tell an iPhone or iPad about, if there is one ([TurtleUpdateCheck]). Only the
 * iOS app sets it (`TurtleIos.kt`); Android and desktop update through upstream's updaters.
 */
object TurtleUpdateNotice {
    internal var newer by mutableStateOf<TurtleUpdateCheck.Newer?>(null)

    /** Asks whether a newer Turtle with a file ending in [fileSuffix] is out, and shows the notice if so. */
    suspend fun check(installed: String, fileSuffix: String) {
        TurtleUpdateCheck.check(installed, fileSuffix)?.let { newer = it }
    }
}

/**
 * Says a newer Turtle is out, in Shell's dialog card, and opens Turtle's releases page on request.
 * Either answer closes it for that version. It draws nothing until there is something to say, and
 * sits with Shell's navigation, which is on screen on every platform.
 */
@Composable
internal fun ShellUpdateNotice(open: (String) -> Unit = ::openUrl) {
    val newer = TurtleUpdateNotice.newer ?: return
    val close = {
        TurtleUpdateCheck.offered(newer.version)
        TurtleUpdateNotice.newer = null
    }
    ShellDialog(
        DialogSlot(
            onDismissRequest = close,
            confirmButton = {
                ShellDialogButton(stringResource(Res.string.shell_update_open), primary = true) {
                    open(newer.page)
                    close()
                }
            },
            dismissButton = { ShellDialogButton(stringResource(Res.string.shell_update_later), onClick = close) },
            icon = null,
            title = { Text(stringResource(Res.string.shell_update_title, newer.version)) },
            text = { Text(stringResource(Res.string.shell_update_body)) },
            properties = DialogProperties(),
        ),
    )
}
