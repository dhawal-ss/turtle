package app.turtleplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.DownloadStage
import app.turtleplayer.bridge.DownloadStages
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_np_offline_all
import app.turtleplayer.ui.generated.resources.shell_np_offline_all_here
import app.turtleplayer.ui.generated.resources.shell_np_offline_download
import app.turtleplayer.ui.generated.resources.shell_np_offline_download_all
import app.turtleplayer.ui.generated.resources.shell_np_offline_none
import app.turtleplayer.ui.generated.resources.shell_np_offline_review
import app.turtleplayer.ui.generated.resources.shell_np_offline_review_close
import app.turtleplayer.ui.generated.resources.shell_np_offline_row
import app.turtleplayer.ui.generated.resources.shell_np_offline_row_failed
import app.turtleplayer.ui.generated.resources.shell_np_offline_row_paused
import app.turtleplayer.ui.generated.resources.shell_np_offline_row_running
import app.turtleplayer.ui.generated.resources.shell_np_offline_row_waiting
import app.turtleplayer.ui.generated.resources.shell_np_offline_some
import app.turtleplayer.ui.generated.resources.shell_np_offline_some_here
import app.turtleplayer.ui.generated.resources.shell_np_offline_zero
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Whether the queue will go on without a connection. Every count comes from the stored files
 * (TurtleBridge.playsOffline); where those can't be checked, nothing is said.
 */

/** Which songs play offline. Tests replace [read]. */
internal object ShellOfflineSource {
    val bridge: suspend (List<SongItem>) -> Set<String>? = { TurtleBridge.playsOffline(it) }
    var read: suspend (List<SongItem>) -> Set<String>? = bridge
}

/** Files can go without telling anyone (a memory card, a cleaner app), so an open queue looks again this often. */
private const val RECHECK_MS = 60_000L

/** Up next as it stands without a connection: [missing] are the songs, in order, that would not play. */
internal class QueueOffline(val total: Int, val missing: List<SongItem>, val connected: Boolean) {
    val ready: Int get() = total - missing.size
    private val missingIds = missing.mapTo(HashSet()) { it.id }

    fun isMissing(song: SongItem): Boolean = song.id in missingIds

    /** Nothing is stored, but there is a connection to change that with: worth a small button, not a line of its own. */
    val canStart: Boolean get() = connected && ready == 0
}

/**
 * What the queue says about [upcoming]; null when there is nothing to say: no songs, no way to check
 * the files, or a connection and nothing stored where [canDownload] is false, so nothing could be done about it.
 */
internal fun queueOffline(upcoming: List<SongItem>, playable: Set<String>?, connected: Boolean, canDownload: Boolean = false): QueueOffline? {
    if (upcoming.isEmpty() || playable == null) return null
    val offline = QueueOffline(upcoming.size, upcoming.filter { it.id !in playable }, connected)
    return offline.takeIf { !connected || it.ready > 0 || (canDownload && missingDownloads(it.missing, emptySet()).isNotEmpty()) }
}

/** [queueOffline] for the open queue, kept true as songs, downloads and the connection change. Null while [elsewhere] plays it. */
@Composable
internal fun rememberQueueOffline(upcoming: List<SongItem>, stages: Map<String, DownloadStage>, elsewhere: Boolean, canDownload: Boolean): QueueOffline? {
    val network by remember { PlaybackNetworkStateStore.state }.collectAsState()
    // The answer with the songs it was for: a song added since is unknown, not missing, until the next read.
    var known by remember { mutableStateOf<Pair<Set<String>, Set<String>?>?>(null) }
    val ids = remember(upcoming) { upcoming.mapTo(HashSet()) { it.id } as Set<String> }
    // A read checks every stored file, so it runs when one of these songs enters or leaves the download queue and not for
    // each step in between, nor for songs that aren't up next.
    val downloading = remember(ids, stages) { stages.keys.filterTo(HashSet()) { it in ids } as Set<String> }
    LaunchedEffect(ids, downloading, network.connected, elsewhere) {
        if (elsewhere || ids.isEmpty()) return@LaunchedEffect
        while (true) {
            known = ids to ShellOfflineSource.read(upcoming)
            delay(RECHECK_MS)
        }
    }
    val answer = known?.takeIf { !elsewhere && it.first.containsAll(ids) } ?: return null
    return remember(upcoming, answer, network.connected, canDownload) { queueOffline(upcoming, answer.second, network.connected, canDownload) }
}

/**
 * Whether another of the listener's devices plays this queue, or could: then what is stored here says nothing about
 * it. Desktop can't tell from here, so its line names this computer instead.
 */
@Composable
internal fun rememberPlaysThroughOwnDevices(): Boolean =
    !ShellPlatform.desktop && !isTv() && com.metrolist.shared.ui.player.LocalPlayerPlatform.current.isDeviceConnectActive()

/** The saved download queue on phones, and what downloads songs there; both empty on desktop, which has no such menu here. */
@Composable
internal fun rememberQueueDownloader(): Pair<Map<String, DownloadStage>, ((List<SongItem>) -> Unit)?> {
    if (ShellPlatform.desktop) return emptyMap<String, DownloadStage>() to null
    val stages by remember { DownloadStages.flow }.collectAsState(emptyMap())
    return stages to com.metrolist.shared.ui.player.LocalPlayerPlatform.current.rememberSongDownloader()
}

/**
 * "4 of 10 ready offline" under the queue's title. Pressing it marks the rows that need a connection
 * ([reviewing]) and offers to download them. A TV only reads it, and only while it is offline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QueueOfflineLine(
    offline: QueueOffline,
    reviewing: Boolean,
    onReview: () -> Unit,
    stages: Map<String, DownloadStage>,
    download: ((List<SongItem>) -> Unit)?,
) {
    if (isTv() && offline.connected) return
    val c = Shell.colors
    val all = offline.missing.isEmpty()
    val text =
        when {
            all -> pluralStringResource(if (ShellPlatform.desktop) Res.plurals.shell_np_offline_all_here else Res.plurals.shell_np_offline_all, offline.total, offline.total)
            offline.canStart -> stringResource(Res.string.shell_np_offline_zero)
            offline.ready == 0 -> stringResource(Res.string.shell_np_offline_none)
            else -> pluralStringResource(if (ShellPlatform.desktop) Res.plurals.shell_np_offline_some_here else Res.plurals.shell_np_offline_some, offline.total, offline.ready, offline.total)
        }
    // With no connection the rows are marked already, so there is nothing to open.
    val press =
        if (all || !offline.connected) {
            Modifier
        } else {
            Modifier.shellPressable(
                onReview, label = text,
                onClickLabel = stringResource(if (reviewing) Res.string.shell_np_offline_review_close else Res.string.shell_np_offline_review),
            ).heightIn(min = 48.dp)
        }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Row(press.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(if (all) Glyphs.Check else Glyphs.Download, if (all) c.accent else c.ink2, 14.dp)
            Text(text, style = Shell.type.bodySmall, color = if (all) c.accent else c.ink2, modifier = Modifier.weight(1f, fill = false))
            if (!all && offline.connected) Glyph(if (reviewing) Glyphs.ChevronUp else Glyphs.ChevronDown, c.ink2, 14.dp)
        }
        // What the download queue already has on its way is not asked for twice.
        val wanted = missingDownloads(offline.missing, emptySet()).filter { stages[it.id] != DownloadStage.WAITING && stages[it.id] != DownloadStage.RUNNING }
        if (reviewing && offline.connected && download != null && wanted.isNotEmpty() && !isTv()) {
            // The pill looks as small as Clear above it; what can be pressed is 48 dp high.
            Box(Modifier.shellPressable({ download(wanted) }, focusShape = CircleShape).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(
                    pluralStringResource(if (offline.ready == 0) Res.plurals.shell_np_offline_download_all else Res.plurals.shell_np_offline_download, wanted.size, wanted.size),
                    style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink,
                    modifier = Modifier.clip(CircleShape).background(c.ink.copy(alpha = 0.1f)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** What a marked row says: where its download stands, or that it needs a connection. */
@Composable
internal fun offlineRowText(stage: DownloadStage?): String =
    stringResource(
        when (stage) {
            DownloadStage.WAITING -> Res.string.shell_np_offline_row_waiting
            DownloadStage.RUNNING -> Res.string.shell_np_offline_row_running
            DownloadStage.PAUSED -> Res.string.shell_np_offline_row_paused
            DownloadStage.FAILED -> Res.string.shell_np_offline_row_failed
            null -> Res.string.shell_np_offline_row
        },
    )
