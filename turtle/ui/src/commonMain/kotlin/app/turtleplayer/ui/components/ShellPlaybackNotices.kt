package app.turtleplayer.ui.components

import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_seek_refused
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString

/** Never throws: the player calls it while it recovers. YouTube refused the part the listener seeked to on every address, so the song went on from where it was. */
internal suspend fun showSeekRefused() {
    val text =
        try {
            getString(Res.string.shell_seek_refused)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
    ShellSnackbar.showIfHosted(text)
}
