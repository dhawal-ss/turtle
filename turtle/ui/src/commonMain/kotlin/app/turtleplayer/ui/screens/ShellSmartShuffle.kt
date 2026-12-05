package app.turtleplayer.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_smart_shuffle
import app.turtleplayer.ui.generated.resources.shell_smart_shuffle_busy
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Smart Shuffle on a playlist or album page: the songs shuffled with taste-matched recommendations
 * mixed in, played as that page's queue. Runs outside the page, so leaving it doesn't cancel the
 * play. Music starts at once with the first shuffled songs; the radar stays lime ([busy]) until the
 * rest, recommendations included, is queued behind them, within about 3 s. Repeat taps meanwhile
 * are ignored.
 */
internal object ShellSmartShuffle {
    private val scope = MainScope()

    /** True from the tap until the recommendations are queued. */
    var busy by mutableStateOf(false)
        private set

    /**
     * [hasMore]: the page loaded only part of playlist [sourceId]; the bridge fetches the rest. [link]
     * is the page the player's "Playing from" opens.
     * [playlistId]: a playlist page's playlist, which every play of the shuffle is tagged with.
     */
    fun play(
        controller: PlaybackController,
        songs: List<SongItem>,
        title: String,
        sourceId: String?,
        hasMore: Boolean = false,
        link: QueueSource? = null,
        playlistId: String? = null,
    ) {
        val playable = songs.filterNot { it.isUnavailable }
        if (busy || playable.isEmpty()) return
        busy = true
        scope.launch {
            try {
                val run = TurtleBridge.smartShuffleOpen(playable, playlistId)
                if (run.head.isEmpty()) return@launch
                ShellQueue.play(controller, run.head, title, sourceId = sourceId)
                // The page shows pause while its smart-shuffled queue plays, recommendations included.
                if (sourceId != null) ShellQueue.markSource(sourceId, run.head, link)
                queueRest(controller, run.head, TurtleBridge.smartShuffleRest(run, sourceId?.takeIf { hasMore }), title, sourceId, link)
            } finally {
                busy = false
            }
        }
    }

    /**
     * Queues [more] right behind the shuffle's [head], ahead of any autoplay queued meanwhile, and
     * marks them as page [sourceId]'s. Only onto this shuffle's own queue, once the player shows it.
     */
    internal suspend fun queueRest(controller: PlaybackController, head: List<SongItem>, more: List<SongItem>, title: String, sourceId: String?, link: QueueSource? = null) {
        if (more.isEmpty() || !ShellQueue.landed(controller, head.first().id) || ShellQueue.activeTitle(controller.state.value) != title) return
        ShellQueue.appendBehindHead(controller, head.mapTo(HashSet()) { it.id }, more)
        if (sourceId != null) ShellQueue.markSource(sourceId, head + more, link)
    }
}

/** The discover radar beside Shuffle; lime while Smart Shuffle is gathering songs. */
@Composable
internal fun SmartShuffleButton(onClick: () -> Unit) {
    val c = Shell.colors
    val busy = ShellSmartShuffle.busy
    GlyphButton(
        Glyphs.Discover,
        stringResource(Res.string.shell_smart_shuffle),
        onClick,
        if (busy) c.accent else c.ink2,
        iconSize = 24.dp,
        state = if (busy) stringResource(Res.string.shell_smart_shuffle_busy) else null,
    )
}
