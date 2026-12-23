package app.turtleplayer.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.DownloadStage
import app.turtleplayer.bridge.DownloadStages
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_col_download
import app.turtleplayer.ui.generated.resources.shell_col_download_done
import app.turtleplayer.ui.generated.resources.shell_col_download_failed
import app.turtleplayer.ui.generated.resources.shell_col_download_paused
import app.turtleplayer.ui.generated.resources.shell_col_download_progress
import app.turtleplayer.ui.generated.resources.shell_col_download_resume
import app.turtleplayer.ui.generated.resources.shell_col_download_retry
import app.turtleplayer.ui.generated.resources.shell_col_download_waiting
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * The playlist and album header's download toggle: an outline arrow, a lime ring that fills as songs
 * finish, then a filled lime circle. State comes from the page's songs and its downloaded ids.
 */

/** How many of a collection's downloadable songs are on the device. */
internal data class OfflineCount(val downloaded: Int, val total: Int) {
    val complete: Boolean get() = total > 0 && downloaded >= total
    val fraction: Float get() = if (total == 0) 0f else downloaded.toFloat() / total
}

/** Songs a collection download covers: no local files, and no unavailable songs unless already downloaded. */
private fun downloadable(songs: List<SongItem>, downloadedIds: Set<String>): List<SongItem> =
    songs.filter { !it.isLocal && (!it.isUnavailable || it.id in downloadedIds) }.distinctBy { it.id }

internal fun offlineCount(songs: List<SongItem>, downloadedIds: Set<String>): OfflineCount {
    val songsToCount = downloadable(songs, downloadedIds)
    return OfflineCount(downloaded = songsToCount.count { it.id in downloadedIds }, total = songsToCount.size)
}

/** The downloadable songs not on the device yet, in list order: a retap after a partial download fetches only these. */
internal fun missingDownloads(songs: List<SongItem>, downloadedIds: Set<String>): List<SongItem> =
    downloadable(songs, downloadedIds).filter { it.id !in downloadedIds }

internal enum class DownloadView { HIDDEN, NONE, WAITING, PROGRESS, PAUSED, FAILED, DOWNLOADED }

/**
 * What the toggle shows. With an incomplete list (a paged playlist) the loaded songs aren't the
 * whole collection, so only [flaggedDownloaded] can say it's done and no partial count is shown.
 *
 * [requested] is a tap the download queue has not answered yet; [stages] is what the queue says of the
 * songs still missing. Neither can make a collection count as downloaded: only [count] does, which
 * reads what is stored.
 */
internal fun downloadView(
    count: OfflineCount,
    listComplete: Boolean,
    flaggedDownloaded: Boolean,
    requested: Boolean,
    stages: Collection<DownloadStage> = emptyList(),
): DownloadView =
    when {
        !listComplete -> if (flaggedDownloaded) DownloadView.DOWNLOADED else DownloadView.NONE
        count.total == 0 -> DownloadView.HIDDEN
        count.complete -> DownloadView.DOWNLOADED
        requested || DownloadStage.RUNNING in stages -> DownloadView.PROGRESS
        // The queue takes one song at a time, so between two of them nothing runs for a moment.
        DownloadStage.WAITING in stages -> if (count.downloaded > 0) DownloadView.PROGRESS else DownloadView.WAITING
        DownloadStage.PAUSED in stages -> DownloadView.PAUSED
        DownloadStage.FAILED in stages -> DownloadView.FAILED
        count.downloaded > 0 -> DownloadView.PROGRESS
        else -> DownloadView.NONE
    }

internal enum class DownloadTap { DOWNLOAD_MISSING, RETRY_FAILED, OPEN_MORE, NONE }

/** A tap downloads the missing songs where Shell can; otherwise upstream's menu (Download, Remove download) opens. */
internal fun downloadTap(view: DownloadView, listComplete: Boolean, canDownload: Boolean, hasMore: Boolean): DownloadTap =
    when {
        view == DownloadView.FAILED && listComplete && canDownload -> DownloadTap.RETRY_FAILED
        view != DownloadView.HIDDEN && view != DownloadView.DOWNLOADED && listComplete && canDownload -> DownloadTap.DOWNLOAD_MISSING
        hasMore -> DownloadTap.OPEN_MORE
        else -> DownloadTap.NONE
    }

internal class CollectionDownload(val view: DownloadView, val count: OfflineCount, val onClick: (() -> Unit)?, val failed: Int = 0)

/** How long a tap may go unanswered by the download queue: a refused permission never reaches it. */
private const val REQUEST_WAIT_MS = 6_000L

/** The header's download state for one collection; null when nothing in it can be downloaded. */
@Composable
internal fun rememberCollectionDownload(
    key: String?,
    songs: List<SongItem>,
    downloadedIds: Set<String>,
    listComplete: Boolean,
    flaggedDownloaded: Boolean,
    onMore: (() -> Unit)?,
): CollectionDownload? {
    // LocalPlayerPlatform is not provided on desktop, as in rememberMixSaver.
    val downloader = if (ShellPlatform.desktop) null else com.metrolist.shared.ui.player.LocalPlayerPlatform.current.rememberSongDownloader()
    val queue by remember { DownloadStages.flow }.collectAsState(emptyMap())
    return rememberCollectionDownload(key, songs, downloadedIds, listComplete, flaggedDownloaded, onMore, queue, downloader)
}

/** The same with the [queue] and the [downloader] given, so a test can play both. */
@Composable
internal fun rememberCollectionDownload(
    key: String?,
    songs: List<SongItem>,
    downloadedIds: Set<String>,
    listComplete: Boolean,
    flaggedDownloaded: Boolean,
    onMore: (() -> Unit)?,
    queue: Map<String, DownloadStage>,
    downloader: ((List<SongItem>) -> Unit)?,
): CollectionDownload? {
    val count = remember(songs, downloadedIds) { offlineCount(songs, downloadedIds) }
    val missing = remember(songs, downloadedIds) { missingDownloads(songs, downloadedIds) }
    val stages = remember(missing, queue) { missing.mapNotNull { song -> queue[song.id]?.let { song.id to it } }.toMap() }
    val failed = missing.filter { stages[it.id] == DownloadStage.FAILED }
    var requested by remember(key) { mutableStateOf(false) }
    // A tap shows at once. From the queue's first answer on, the queue decides; with no answer at all
    // (a refused permission, a queue that would not start) the button goes back to what it was.
    LaunchedEffect(requested, stages) {
        if (!requested) return@LaunchedEffect
        if (stages.values.any { it == DownloadStage.WAITING || it == DownloadStage.RUNNING }) {
            requested = false
        } else {
            delay(REQUEST_WAIT_MS)
            requested = false
        }
    }
    val view = downloadView(count, listComplete, flaggedDownloaded, requested, stages.values)
    if (view == DownloadView.HIDDEN) return null
    val onClick: (() -> Unit)? =
        when (downloadTap(view, listComplete, canDownload = downloader != null, hasMore = onMore != null)) {
            DownloadTap.DOWNLOAD_MISSING -> {
                {
                    requested = true
                    downloader?.invoke(missing)
                }
            }
            DownloadTap.RETRY_FAILED -> {
                {
                    requested = true
                    downloader?.invoke(failed)
                }
            }
            DownloadTap.OPEN_MORE -> onMore
            DownloadTap.NONE -> null
        }
    return CollectionDownload(view, count, onClick, failed.size)
}

/** Spotify's download control, in the same style as the save button beside it. */
@Composable
internal fun DownloadButton(d: CollectionDownload) {
    val c = Shell.colors
    val label =
        when (d.view) {
            DownloadView.PROGRESS -> pluralStringResource(Res.plurals.shell_col_download_progress, d.count.total, d.count.downloaded, d.count.total)
            DownloadView.DOWNLOADED -> stringResource(Res.string.shell_col_download_done)
            DownloadView.WAITING -> stringResource(Res.string.shell_col_download_waiting)
            DownloadView.PAUSED -> stringResource(Res.string.shell_col_download_resume)
            DownloadView.FAILED -> pluralStringResource(Res.plurals.shell_col_download_retry, d.failed, d.failed)
            else -> stringResource(Res.string.shell_col_download)
        }
    val onClick = d.onClick
    val press = if (onClick != null) Modifier.shellPressable(onClick, label = label, focusShape = CircleShape) else Modifier.semantics { contentDescription = label }
    Box(Modifier.size(48.dp).then(press), contentAlignment = Alignment.Center) {
        Crossfade(d.view, animationSpec = ShellMotion.emphasized()) { view ->
            when (view) {
                DownloadView.PROGRESS ->
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        if (d.count.downloaded == 0) {
                            // Nothing has landed yet: spin so the tap shows at once.
                            CircularProgressIndicator(Modifier.size(26.dp), color = c.accent, strokeWidth = 2.5.dp)
                        } else {
                            CircularProgressIndicator(
                                progress = { d.count.fraction },
                                modifier = Modifier.size(26.dp),
                                color = c.accent,
                                strokeWidth = 2.5.dp,
                                trackColor = c.ink2.copy(alpha = 0.3f),
                            )
                        }
                        Glyph(Glyphs.Download, c.accent, 14.dp)
                    }
                DownloadView.DOWNLOADED ->
                    Box(Modifier.size(26.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                        Glyph(Glyphs.Download, c.onAccent, 15.dp)
                    }
                // Nothing runs, so nothing spins: a still ring. Red with a "!" when songs failed.
                DownloadView.WAITING, DownloadView.PAUSED ->
                    Box(Modifier.size(26.dp).border(2.5.dp, c.ink2.copy(alpha = 0.3f), CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(if (view == DownloadView.PAUSED) Glyphs.Pause else Glyphs.Download, c.ink2, 14.dp)
                    }
                DownloadView.FAILED ->
                    Box(Modifier.size(26.dp).border(2.5.dp, c.danger, CircleShape), contentAlignment = Alignment.Center) {
                        Text("!", style = Shell.type.label.copy(fontWeight = FontWeight.Bold), color = c.danger, modifier = Modifier.clearAndSetSemantics {})
                    }
                else -> Glyph(Glyphs.Download, c.ink2, 26.dp)
            }
        }
    }
}

/** The header's meta line, with where the download stands added until it is done: how many, waiting, paused or failed. */
@Composable
internal fun offlineMeta(meta: String, d: CollectionDownload?): String {
    if (d == null || d.count.total <= 0) return meta
    val state =
        when (d.view) {
            DownloadView.PROGRESS -> null
            DownloadView.WAITING -> stringResource(Res.string.shell_col_download_waiting)
            DownloadView.PAUSED -> stringResource(Res.string.shell_col_download_paused)
            DownloadView.FAILED -> pluralStringResource(Res.plurals.shell_col_download_failed, d.failed, d.failed)
            else -> return meta
        }
    val counted = d.view == DownloadView.PROGRESS || d.count.downloaded > 0
    val progress = if (counted) pluralStringResource(Res.plurals.shell_col_download_progress, d.count.total, d.count.downloaded, d.count.total) else null
    return listOfNotNull(meta, progress, state).filter { it.isNotBlank() }.joinToString(" • ")
}
