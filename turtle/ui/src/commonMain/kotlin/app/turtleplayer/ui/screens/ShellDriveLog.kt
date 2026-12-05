package app.turtleplayer.ui.screens

import androidx.compose.runtime.Composable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_size_empty
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_size_kb
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_size_mb
import org.jetbrains.compose.resources.stringResource

/** The playback diagnostics log's size as Settings > Privacy shows it. */
internal sealed interface DriveLogSize {
    data object Empty : DriveLogSize

    data class Kilobytes(val amount: Long) : DriveLogSize

    data class Megabytes(val whole: Long, val tenth: Long) : DriveLogSize
}

/**
 * SI units, as Android's storage screens use: whole kilobytes rounded up (never "0 KB" for a
 * non-empty log) up to 999 KB, then megabytes to the nearest tenth.
 */
internal fun driveLogSize(bytes: Long): DriveLogSize =
    when {
        bytes <= 0L -> DriveLogSize.Empty
        bytes <= 999_000L -> DriveLogSize.Kilobytes((bytes + 999) / 1_000)
        else -> {
            val tenths = (bytes + 50_000) / 100_000
            DriveLogSize.Megabytes(tenths / 10, tenths % 10)
        }
    }

/** "Empty", "12 KB" or "1.4 MB". */
@Composable
internal fun driveLogSizeText(size: DriveLogSize): String =
    when (size) {
        DriveLogSize.Empty -> stringResource(Res.string.shell_set_drive_log_size_empty)
        is DriveLogSize.Kilobytes -> stringResource(Res.string.shell_set_drive_log_size_kb, size.amount.toInt())
        is DriveLogSize.Megabytes -> stringResource(Res.string.shell_set_drive_log_size_mb, size.whole.toInt(), size.tenth.toInt())
    }
