package app.turtleplayer.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.TurtleBackupCheck
import app.turtleplayer.bridge.TurtleBackupFile
import app.turtleplayer.bridge.TurtleBackupInfo
import app.turtleplayer.bridge.TurtleBackupPickers
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.bridge.TurtleDataSetAside
import app.turtleplayer.bridge.rememberTurtleBackupPickers
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_data_backup_done
import app.turtleplayer.ui.generated.resources.shell_data_backup_failed
import app.turtleplayer.ui.generated.resources.shell_data_damaged_backup
import app.turtleplayer.ui.generated.resources.shell_data_not_turtle
import app.turtleplayer.ui.generated.resources.shell_data_open_title
import app.turtleplayer.ui.generated.resources.shell_data_plays
import app.turtleplayer.ui.generated.resources.shell_data_restore_action
import app.turtleplayer.ui.generated.resources.shell_data_restore_confirm_body
import app.turtleplayer.ui.generated.resources.shell_data_restore_confirm_body_short
import app.turtleplayer.ui.generated.resources.shell_data_restore_confirm_title
import app.turtleplayer.ui.generated.resources.shell_data_restore_done
import app.turtleplayer.ui.generated.resources.shell_data_restore_failed
import app.turtleplayer.ui.generated.resources.shell_data_save_title
import app.turtleplayer.ui.generated.resources.shell_data_too_new
import app.turtleplayer.ui.theme.ShellPalettes
import com.metrolist.shared.turtle.DialogSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.metrolist.shared.generated.resources.Res as SharedRes
import com.metrolist.shared.generated.resources.cancel

/**
 * Settings > Library > Turtle data: backs up turtle.db to a file the listener picks, restores one after
 * showing what it holds, and carries the note on a damaged turtle.db that was set aside. Work runs in
 * its own scope, so leaving Settings never cancels a backup or a restore half-way.
 */
internal object ShellTurtleData {
    private val scope = MainScope()

    /** What a backup made now would hold; null until loaded. Compose state. */
    var summary by mutableStateOf<TurtleBackupInfo?>(null)
        private set

    /** A damaged turtle.db that was set aside, until dismissed. */
    var setAside by mutableStateOf<TurtleDataSetAside?>(null)
        private set

    /** True while a backup is written, a picked file checked, or a restore runs. */
    var busy by mutableStateOf(false)
        private set

    /** A checked backup waiting for the listener's confirmation. */
    var pending by mutableStateOf<TurtleBackupInfo?>(null)
        private set

    suspend fun load() {
        summary = TurtleBridge.turtleDataSummary()
        setAside = TurtleBridge.turtleDataSetAside()
    }

    fun backUp(to: TurtleBackupFile) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val info = TurtleBridge.backUpTurtleData(to)
                ShellSnackbar.show(
                    if (info != null) getString(Res.string.shell_data_backup_done, plays(info.plays), to.name) else getString(Res.string.shell_data_backup_failed),
                )
            } finally {
                busy = false
                reload()
            }
        }
    }

    fun check(from: TurtleBackupFile) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                when (val result = TurtleBridge.checkTurtleBackup(from)) {
                    is TurtleBackupCheck.Ready -> pending = result.info
                    else -> checkMessage(result)?.let { ShellSnackbar.show(getString(it)) }
                }
            } finally {
                busy = false
            }
        }
    }

    fun cancelRestore() {
        if (pending == null) return
        pending = null
        scope.launch { TurtleBridge.discardCheckedBackup() }
    }

    fun restore() {
        if (pending == null || busy) return
        pending = null
        busy = true
        scope.launch {
            try {
                val info = TurtleBridge.restoreTurtleData()
                if (info != null) {
                    // Shell's own preferences live in turtle.db too.
                    ShellPalettes.restore()
                    ShellHomeRows.reload()
                    ShellSnackbar.show(getString(Res.string.shell_data_restore_done, plays(info.plays)))
                } else {
                    ShellSnackbar.show(getString(Res.string.shell_data_restore_failed))
                }
            } finally {
                busy = false
                reload()
            }
        }
    }

    fun dismissSetAside() {
        setAside = null
        scope.launch {
            TurtleBridge.dismissTurtleDataSetAside()
            reload()
        }
    }

    private suspend fun reload() {
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The bridge already logs and fails open.
        }
    }

    private suspend fun plays(n: Long) = getPluralString(Res.plurals.shell_data_plays, quantity(n), n)

    /** What the snackbar says about a picked file that cannot be restored; null for one that can. */
    fun checkMessage(check: TurtleBackupCheck): StringResource? =
        when (check) {
            is TurtleBackupCheck.Ready -> null
            TurtleBackupCheck.NotTurtle -> Res.string.shell_data_not_turtle
            TurtleBackupCheck.Damaged -> Res.string.shell_data_damaged_backup
            is TurtleBackupCheck.TooNew -> Res.string.shell_data_too_new
        }

    /**
     * The confirmation's text and its arguments: the backup's plays, days and backup date against
     * [currentPlays], or only the two counts when a day is unknown (an empty backup, or one from before
     * backups were stamped).
     */
    fun confirmBody(
        info: TurtleBackupInfo,
        backupPlays: String,
        currentPlays: String,
    ): Pair<StringResource, List<String>> {
        val first = info.firstPlayDay
        val last = info.lastPlayDay
        val made = info.madeAtDay
        return if (first != null && last != null && made != null) {
            Res.string.shell_data_restore_confirm_body to listOf(backupPlays, first, last, made, currentPlays)
        } else {
            Res.string.shell_data_restore_confirm_body_short to listOf(backupPlays, currentPlays)
        }
    }

    /** A play count as a plural quantity. */
    fun quantity(n: Long): Int = n.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

/** The save and open pickers for Turtle data, and the restore confirmation while one waits; put one on the Settings screen. */
@Composable
internal fun TurtleDataHost(): TurtleBackupPickers {
    val pickers =
        rememberTurtleBackupPickers(
            saveTitle = stringResource(Res.string.shell_data_save_title),
            openTitle = stringResource(Res.string.shell_data_open_title),
            onCreated = ShellTurtleData::backUp,
            onOpened = ShellTurtleData::check,
        )
    ShellTurtleData.pending?.let { RestoreConfirmDialog(it) }
    return pickers
}

/** Built like ShellSettingsConfirmDialog: what the backup holds against what is here, then Restore or Cancel. */
@Composable
private fun RestoreConfirmDialog(info: TurtleBackupInfo) {
    val current = ShellTurtleData.summary?.plays ?: 0L
    val backupPlays = pluralStringResource(Res.plurals.shell_data_plays, ShellTurtleData.quantity(info.plays), info.plays)
    val currentPlays = pluralStringResource(Res.plurals.shell_data_plays, ShellTurtleData.quantity(current), current)
    val (bodyRes, args) = ShellTurtleData.confirmBody(info, backupPlays, currentPlays)
    val body = stringResource(bodyRes, *args.toTypedArray())
    val title = stringResource(Res.string.shell_data_restore_confirm_title)
    val confirm = stringResource(Res.string.shell_data_restore_action)
    val cancel = stringResource(SharedRes.string.cancel)
    ShellDialog(
        DialogSlot(
            onDismissRequest = ShellTurtleData::cancelRestore,
            confirmButton = { ShellDialogButton(confirm, primary = true, onClick = ShellTurtleData::restore) },
            dismissButton = { ShellDialogButton(cancel, onClick = ShellTurtleData::cancelRestore) },
            icon = null,
            title = { Text(title) },
            text = { Text(body) },
            properties = DialogProperties(),
        ),
    )
}
