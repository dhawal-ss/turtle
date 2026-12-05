package app.turtleplayer.bridge

import androidx.compose.runtime.Composable
import androidx.sqlite.SQLiteException
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * Backing up and restoring Turtle's own data (turtle.db: plays, votes, the co-listening graph, Infinity
 * tuning, taste state and Shell's preferences), and setting a damaged turtle.db aside. Typed values
 * only: Shell words them.
 */

/** The few file operations turtle.db needs beside SQLite: moving a damaged or replaced file aside. */
interface TurtleDbFiles {
    fun exists(path: String): Boolean

    /** True when [path] is gone afterwards. */
    fun delete(path: String): Boolean

    /** Moves [from] to [to], replacing [to]; false when it could not. */
    fun rename(from: String, to: String): Boolean
}

internal expect val platformDbFiles: TurtleDbFiles

/** What a backup (or this device's turtle.db) holds. Days are ISO yyyy-MM-dd in the device's zone. */
data class TurtleBackupInfo(
    val plays: Long,
    val firstPlayDay: String?,
    val lastPlayDay: String?,
    /** When the backup was made; null for a database that never was one. */
    val madeAtDay: String?,
    val schemaVersion: Int,
)

/** A file the listener picked to restore, after it was read and checked. */
sealed interface TurtleBackupCheck {
    data class Ready(val info: TurtleBackupInfo) : TurtleBackupCheck

    /** Not SQLite, or SQLite without Turtle's tables. */
    data object NotTurtle : TurtleBackupCheck

    /** A Turtle backup that fails SQLite's integrity check. */
    data object Damaged : TurtleBackupCheck

    /** Written by a newer Turtle, whose schema this one cannot read. */
    data class TooNew(val version: Int) : TurtleBackupCheck
}

/** A damaged turtle.db that was set aside as [fileName] (beside the new one) on [day]. */
data class TurtleDataSetAside(val fileName: String, val day: String)

/** SQLite's primary result code in [t]'s message, from the androidx driver ("Error code: 26, ...") or Android's framework ("(code 26 ..."). */
internal fun sqliteErrorCode(t: Throwable): Int? {
    if (t !is SQLiteException) return null
    val message = t.message ?: return null
    val code = DRIVER_CODE.find(message) ?: FRAMEWORK_CODE.find(message) ?: return null
    return code.groupValues[1].toIntOrNull()?.and(0xFF)
}

/** The first SQLite result code in [this]'s cause chain. */
internal fun Throwable.turtleDbErrorCode(): Int? = generateSequence(this) { it.cause }.take(8).firstNotNullOfOrNull(::sqliteErrorCode)

/** SQLITE_CORRUPT (11) or SQLITE_NOTADB (26): the file itself is damaged. Busy, full or can't-open are not. */
internal fun Throwable.isTurtleDbDamage(): Boolean = turtleDbErrorCode().let { it == SQLITE_CORRUPT || it == SQLITE_NOTADB }

internal const val SQLITE_CORRUPT = 11
internal const val SQLITE_NOTADB = 26
private val DRIVER_CODE = Regex("Error code: (\\d+)")
private val FRAMEWORK_CODE = Regex("\\(code (\\d+)")

/** The first 16 bytes of every SQLite database file. */
internal val SQLITE_HEADER: ByteArray = "SQLite format 3\u0000".encodeToByteArray()

internal fun hasSqliteHeader(head: ByteArray): Boolean = head.size >= SQLITE_HEADER.size && SQLITE_HEADER.indices.all { head[it] == SQLITE_HEADER[it] }

/** ISO yyyy-MM-dd of [epochMs] in [zone]. */
@OptIn(ExperimentalTime::class)
internal fun isoDay(epochMs: Long, zone: TimeZone): String = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).date.toString()

/** yyyyMMdd-HHmmss of [epochMs] in [zone], for file names. */
@OptIn(ExperimentalTime::class)
internal fun fileStamp(epochMs: Long, zone: TimeZone): String {
    val t = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone)
    fun two(n: Int) = n.toString().padStart(2, '0')
    val d = t.date
    return "${d.year.toString().padStart(4, '0')}${two(d.month.ordinal + 1)}${two(d.day)}-${two(t.hour)}${two(t.minute)}${two(t.second)}"
}

/** The name a new backup is offered under: today's. */
@OptIn(ExperimentalTime::class)
fun turtleBackupFileName(
    nowMs: Long = Clock.System.now().toEpochMilliseconds(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): String = "turtle-backup-${isoDay(nowMs, zone)}.db"

/** A file the listener picked: written to on back up, read from on restore. */
interface TurtleBackupFile {
    /** What the listener sees the file as. */
    val name: String

    /** Writes the file at [localPath] into this one. */
    suspend fun copyFrom(localPath: String)

    /** Copies this file to [localPath]; false, copying nothing, when it is not an SQLite file. */
    suspend fun copyTo(localPath: String): Boolean
}

/** Opens the platform's save and open dialogs. */
class TurtleBackupPickers(
    val create: (suggestedName: String) -> Unit,
    val open: () -> Unit,
)

/**
 * The platform's file pickers for backups: a save dialog that hands [onCreated] the file to write, and
 * an open dialog that hands [onOpened] the file to read. A cancelled picker calls neither.
 */
@Composable
expect fun rememberTurtleBackupPickers(
    saveTitle: String,
    openTitle: String,
    onCreated: (TurtleBackupFile) -> Unit,
    onOpened: (TurtleBackupFile) -> Unit,
): TurtleBackupPickers
