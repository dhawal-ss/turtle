package app.turtleplayer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.DownloadStage
import app.turtleplayer.ui.shot.shellShots
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellCollectionDownloadTest {
    private fun song(id: String, local: Boolean = false, unavailable: Boolean = false) =
        SongItem(
            id = id,
            title = "Song $id",
            thumbnail = null,
            artists = listOf(ArtistTiny(null, "Artist $id")),
            album = null,
            duration = 180,
            isLocal = local,
            isUnavailable = unavailable,
        )

    @Test
    fun offlineCountLeavesOutLocalSongs() {
        val songs = listOf(song("a", local = true), song("b"), song("c"))
        assertEquals(OfflineCount(downloaded = 1, total = 2), offlineCount(songs, setOf("b")))
    }

    @Test
    fun offlineCountLeavesOutUnavailableSongsUnlessAlreadyDownloaded() {
        val songs = listOf(song("x", unavailable = true), song("y", unavailable = true), song("z"))
        assertEquals(OfflineCount(downloaded = 1, total = 2), offlineCount(songs, setOf("y")))
    }

    @Test
    fun offlineCountCountsARepeatedSongOnce() {
        val songs = listOf(song("a"), song("b"), song("a"))
        assertEquals(OfflineCount(downloaded = 1, total = 2), offlineCount(songs, setOf("a")))
    }

    @Test
    fun missingDownloadsFetchesOnlyWhatIsNotOnTheDevice() {
        val songs = listOf(song("a"), song("l", local = true), song("u", unavailable = true), song("b"), song("a"), song("c"))
        assertEquals(listOf("a", "c"), missingDownloads(songs, setOf("b")).map { it.id })
        assertEquals(emptyList<SongItem>(), missingDownloads(songs, setOf("a", "b", "c")))
    }

    @Test
    fun aCompleteListShowsItsDownloadState() {
        assertEquals(DownloadView.DOWNLOADED, downloadView(OfflineCount(3, 3), listComplete = true, flaggedDownloaded = false, requested = false))
        assertEquals(DownloadView.PROGRESS, downloadView(OfflineCount(1, 3), listComplete = true, flaggedDownloaded = false, requested = false))
        assertEquals(DownloadView.NONE, downloadView(OfflineCount(0, 3), listComplete = true, flaggedDownloaded = false, requested = false))
        assertEquals(DownloadView.PROGRESS, downloadView(OfflineCount(0, 3), listComplete = true, flaggedDownloaded = false, requested = true))
        assertEquals(DownloadView.HIDDEN, downloadView(offlineCount(listOf(song("l", local = true)), emptySet()), listComplete = true, flaggedDownloaded = false, requested = false))
        assertEquals(DownloadView.HIDDEN, downloadView(offlineCount(emptyList(), emptySet()), listComplete = true, flaggedDownloaded = false, requested = false))
    }

    @Test
    fun aPagedPlaylistTrustsOnlyItsDownloadedFlag() {
        assertEquals(DownloadView.NONE, downloadView(OfflineCount(5, 5), listComplete = false, flaggedDownloaded = false, requested = false))
        assertEquals(DownloadView.NONE, downloadView(OfflineCount(2, 5), listComplete = false, flaggedDownloaded = false, requested = true))
        assertEquals(DownloadView.DOWNLOADED, downloadView(OfflineCount(2, 5), listComplete = false, flaggedDownloaded = true, requested = false))
    }

    @Test
    fun aTapDownloadsWhereShellCanAndOpensTheMenuOtherwise() {
        assertEquals(DownloadTap.DOWNLOAD_MISSING, downloadTap(DownloadView.NONE, listComplete = true, canDownload = true, hasMore = true))
        assertEquals(DownloadTap.DOWNLOAD_MISSING, downloadTap(DownloadView.PROGRESS, listComplete = true, canDownload = true, hasMore = false))
        assertEquals(DownloadTap.OPEN_MORE, downloadTap(DownloadView.DOWNLOADED, listComplete = true, canDownload = true, hasMore = true))
        assertEquals(DownloadTap.OPEN_MORE, downloadTap(DownloadView.NONE, listComplete = false, canDownload = true, hasMore = true))
        assertEquals(DownloadTap.OPEN_MORE, downloadTap(DownloadView.NONE, listComplete = true, canDownload = false, hasMore = true))
        assertEquals(DownloadTap.NONE, downloadTap(DownloadView.NONE, listComplete = true, canDownload = false, hasMore = false))
        assertEquals(DownloadTap.NONE, downloadTap(DownloadView.DOWNLOADED, listComplete = true, canDownload = true, hasMore = false))
    }

    @Test
    fun anEmptyCountIsNeitherDoneNorDividedByZero() {
        val empty = OfflineCount(0, 0)
        assertEquals(0f, empty.fraction)
        assertFalse(empty.complete)
        assertTrue(OfflineCount(2, 2).complete)
        assertEquals(0.5f, OfflineCount(1, 2).fraction)
    }

    @Test
    fun theQueueTellsWaitingRunningPausedAndFailedApart() {
        fun view(downloaded: Int, vararg stages: DownloadStage) =
            downloadView(OfflineCount(downloaded, 5), listComplete = true, flaggedDownloaded = false, requested = false, stages = stages.toList())
        assertEquals(DownloadView.WAITING, view(0, DownloadStage.WAITING))
        assertEquals(DownloadView.PROGRESS, view(0, DownloadStage.WAITING, DownloadStage.RUNNING))
        assertEquals(DownloadView.PROGRESS, view(1, DownloadStage.WAITING, DownloadStage.FAILED), "between two songs")
        assertEquals(DownloadView.PAUSED, view(1, DownloadStage.PAUSED, DownloadStage.FAILED))
        assertEquals(DownloadView.FAILED, view(3, DownloadStage.FAILED))
        assertEquals(DownloadView.NONE, view(0))
    }

    @Test
    fun nothingButStoredSongsCountsAsDownloaded() {
        for (stage in DownloadStage.entries) {
            for (requested in listOf(true, false)) {
                assertFalse(downloadView(OfflineCount(4, 5), true, flaggedDownloaded = true, requested, listOf(stage)) == DownloadView.DOWNLOADED, "$stage, requested $requested")
            }
        }
    }

    @Test
    fun aTapOnAFailedDownloadRetriesOnlyWhatFailed() = shellShots(400.dp, 200.dp) {
        val songs = listOf(song("a"), song("b"), song("c"), song("new"))
        val asked = mutableListOf<List<String>>()
        var queue by mutableStateOf(mapOf("b" to DownloadStage.FAILED, "c" to DownloadStage.FAILED))
        render { ShellTheme { rememberCollectionDownload("p", songs, setOf("a"), true, false, null, queue) { asked += it.map(SongItem::id) }?.let { DownloadButton(it) } } }
        clickLabel("2 songs didn’t download. Try them again")
        assertEquals(listOf(listOf("b", "c")), asked)
        label("1 of 4 downloaded").assertExists()
        // The queue took them, and one fails again: said at once, without waiting for the tap to time out.
        onUi { queue = mapOf("b" to DownloadStage.RUNNING, "c" to DownloadStage.WAITING) }
        label("1 of 4 downloaded").assertExists()
        onUi { queue = mapOf("b" to DownloadStage.FAILED) }
        label("1 song didn’t download. Try it again").assertExists()
    }

    @Test
    fun aTapTheQueueNeverTakesDoesNotSpinForever() = shellShots(400.dp, 200.dp) {
        val songs = listOf(song("a"), song("b"))
        render { ShellTheme { rememberCollectionDownload("p", songs, emptySet(), true, false, null, emptyMap()) {}?.let { DownloadButton(it) } } }
        clickLabel("Download")
        label("0 of 2 downloaded").assertExists()
        advance(7_000)
        idle()
        label("Download").assertExists()
    }
}
