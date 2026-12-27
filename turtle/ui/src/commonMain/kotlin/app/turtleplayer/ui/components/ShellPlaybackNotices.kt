package app.turtleplayer.ui.components

import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_download_again
import app.turtleplayer.ui.generated.resources.shell_download_damaged
import app.turtleplayer.ui.generated.resources.shell_download_damaged_offline
import app.turtleplayer.ui.generated.resources.shell_seek_refused
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** Never throws: the player calls these while it recovers. */
private suspend fun textOf(
    resource: StringResource,
    vararg args: Any,
): String? =
    try {
        getString(resource, *args)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

/** YouTube refused the part the listener seeked to on every address, so the song went on from where it was. */
internal suspend fun showSeekRefused() {
    textOf(Res.string.shell_seek_refused)?.let(ShellSnackbar::showIfHosted)
}

/** The download of [title] turned out damaged. [repair] downloads it again; null while there is no connection. */
internal suspend fun showDamagedDownload(
    title: String,
    repair: (() -> Unit)?,
) {
    val text = textOf(if (repair != null) Res.string.shell_download_damaged else Res.string.shell_download_damaged_offline, title) ?: return
    val action = textOf(Res.string.shell_download_again)
    if (ShellSnackbar.hosts.isNotEmpty()) ShellSnackbar.show(text, action, repair)
}
