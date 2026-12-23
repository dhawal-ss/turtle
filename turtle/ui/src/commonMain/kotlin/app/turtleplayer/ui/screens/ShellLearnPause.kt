package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_session_paused_note
import app.turtleplayer.ui.generated.resources.shell_session_resume
import app.turtleplayer.ui.generated.resources.shell_session_resume_a11y
import app.turtleplayer.ui.generated.resources.shell_session_resume_done
import app.turtleplayer.ui.generated.resources.shell_undo
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.settings.Settings
import org.jetbrains.compose.resources.stringResource

/**
 * "Don't save what I play", from the player: for a friend picking songs, or a night of rain sounds. It is
 * the "Pause listening history" setting, so it lasts until it is turned back on and Settings shows the same.
 */
internal object ShellLearnPause {
    val on: Boolean get() = Settings.shared.pauseListenHistory

    fun set(
        paused: Boolean,
        message: String,
        undo: String,
    ) {
        if (on == paused) return
        Settings.shared.pauseListenHistory = paused
        ShellSnackbar.show(message, undo, onAction = { Settings.shared.pauseListenHistory = !paused })
    }
}

/** On top of the queue while nothing played is saved: says so, with the way back. Nothing otherwise. */
@Composable
internal fun LearnPausedNote(modifier: Modifier = Modifier) {
    if (!ShellLearnPause.on) return
    val c = Shell.colors
    val done = stringResource(Res.string.shell_session_resume_done)
    val undo = stringResource(Res.string.shell_undo)
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(Glyphs.History, c.ink2, 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(Res.string.shell_session_paused_note), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        LearnAgainPill(stringResource(Res.string.shell_session_resume), stringResource(Res.string.shell_session_resume_a11y)) {
            ShellLearnPause.set(false, done, undo)
        }
    }
}
