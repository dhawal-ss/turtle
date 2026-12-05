package app.turtleplayer.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_col_download
import app.turtleplayer.ui.generated.resources.shell_col_download_done
import app.turtleplayer.ui.generated.resources.shell_col_download_progress
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.model.SongItem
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

internal enum class DownloadView { HIDDEN, NONE, PROGRESS, DOWNLOADED }

/**
 * What the toggle shows. With an incomplete list (a paged playlist) the loaded songs aren't the
 * whole collection, so only [flaggedDownloaded] can say it's done and no partial count is shown.
 */
internal fun downloadView(count: OfflineCount, listComplete: Boolean, flaggedDownloaded: Boolean, requested: Boolean): DownloadView =
    when {
        !listComplete -> if (flaggedDownloaded) DownloadView.DOWNLOADED else DownloadView.NONE
        count.total == 0 -> DownloadView.HIDDEN
        count.complete -> DownloadView.DOWNLOADED
        requested || count.downloaded > 0 -> DownloadView.PROGRESS
        else -> DownloadView.NONE
    }

internal enum class DownloadTap { DOWNLOAD_MISSING, OPEN_MORE, NONE }

/** A tap downloads the missing songs where Shell can; otherwise upstream's menu (Download, Remove download) opens. */
internal fun downloadTap(view: DownloadView, listComplete: Boolean, canDownload: Boolean, hasMore: Boolean): DownloadTap =
    when {
        (view == DownloadView.NONE || view == DownloadView.PROGRESS) && listComplete && canDownload -> DownloadTap.DOWNLOAD_MISSING
        hasMore -> DownloadTap.OPEN_MORE
        else -> DownloadTap.NONE
    }

internal class CollectionDownload(val view: DownloadView, val count: OfflineCount, val onClick: (() -> Unit)?)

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
    val count = remember(songs, downloadedIds) { offlineCount(songs, downloadedIds) }
    var requested by remember(key) { mutableStateOf(false) }
    LaunchedEffect(count.complete) { if (count.complete) requested = false }
    val view = downloadView(count, listComplete, flaggedDownloaded, requested)
    if (view == DownloadView.HIDDEN) return null
    val onClick: (() -> Unit)? =
        when (downloadTap(view, listComplete, canDownload = downloader != null, hasMore = onMore != null)) {
            DownloadTap.DOWNLOAD_MISSING -> {
                {
                    requested = true
                    downloader?.invoke(missingDownloads(songs, downloadedIds))
                }
            }
            DownloadTap.OPEN_MORE -> onMore
            DownloadTap.NONE -> null
        }
    return CollectionDownload(view, count, onClick)
}

/** Spotify's download control, in the same style as the save button beside it. */
@Composable
internal fun DownloadButton(d: CollectionDownload) {
    val c = Shell.colors
    val label =
        when (d.view) {
            DownloadView.PROGRESS -> pluralStringResource(Res.plurals.shell_col_download_progress, d.count.total, d.count.downloaded, d.count.total)
            DownloadView.DOWNLOADED -> stringResource(Res.string.shell_col_download_done)
            else -> stringResource(Res.string.shell_col_download)
        }
    val onClick = d.onClick
    val press = if (onClick != null) Modifier.shellPressable(onClick, label = label, focusShape = CircleShape) else Modifier.semantics { contentDescription = label }
    Box(Modifier.size(48.dp).then(press), contentAlignment = Alignment.Center) {
        Crossfade(d.view, animationSpec = tween(ShellMotion.EMPHASIZED_MS, easing = ShellMotion.Emphasized)) { view ->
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
                else -> Glyph(Glyphs.Download, c.ink2, 26.dp)
            }
        }
    }
}

/** The header's meta line, with "N of M downloaded" added while a download is partial. */
@Composable
internal fun offlineMeta(meta: String, d: CollectionDownload?): String {
    if (d == null || d.view != DownloadView.PROGRESS || d.count.total <= 0) return meta
    val progress = pluralStringResource(Res.plurals.shell_col_download_progress, d.count.total, d.count.downloaded, d.count.total)
    return listOf(meta, progress).filter { it.isNotBlank() }.joinToString(" • ")
}
