package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Video for podcast episodes, and only for them. Turtle is not a music-video app: songs stay audio,
 * and a show that films its episodes is shown filmed.
 *
 * Upstream resolves and draws the video (its "video mode"), behind one sticky switch that applies
 * to whatever plays next (`Settings.videoViewerVisible`, read when a queue item is requested). This
 * object sets that switch per queue: on before an episode starts, off before music does. An episode
 * asked for this way plays its video if it has one and its audio if not, without a message.
 *
 * Phones only. Desktop draws video in `desktopApp`, which Shell cannot reach without a hook line,
 * and upstream has no video on iOS (`supportsVideoPlayback` is false there).
 */
internal object ShellPodcastVideo {
    private const val PREF = "podcast_video"
    private val scope = MainScope()
    private var loaded = false

    /** The listener's choice: episodes play with video until they turn it off in Now Playing. */
    var wanted by mutableStateOf(true)
        private set

    private suspend fun load() {
        if (loaded) return
        loaded = true
        if (TurtleBridge.uiPref(PREF) == "off") wanted = false
    }

    /** True when a queue item should be asked for with its video. */
    internal fun asksForVideo(isPodcast: Boolean, wanted: Boolean, videoEnabled: Boolean): Boolean = isPodcast && wanted && videoEnabled

    private fun reaches(controller: PlaybackController): Boolean = !ShellPlatform.desktop && controller.supportsVideoPlayback

    /** Before a queue starts: an episode is asked for with its video, anything else without. */
    fun beforePlay(controller: PlaybackController, first: SongItem) {
        if (!reaches(controller)) return
        val settings = Settings.shared
        val ask = asksForVideo(first.isPodcast, wanted, settings.musicVideoPlaybackEnabled)
        if (settings.videoViewerVisible != ask) settings.videoViewerVisible = ask
    }

    /**
     * Follows the playing item, for queues Shell did not start (a restored queue, the next episode
     * of a show, music queued after an episode): the switch is put where the next item needs it.
     * The playing item is left alone, so nothing re-buffers.
     */
    @Composable
    fun Keep(controller: PlaybackController) {
        if (!reaches(controller)) return
        val state by controller.rememberCalmState()
        val song = state.currentSong
        val active = state.isVideoModeActive
        LaunchedEffect(song?.id, active, wanted) {
            load()
            val current = song ?: return@LaunchedEffect
            val settings = Settings.shared
            val ask = asksForVideo(current.isPodcast, wanted, settings.musicVideoPlaybackEnabled)
            when {
                ask == settings.videoViewerVisible -> Unit
                ask -> settings.videoViewerVisible = true
                // Through the controller when nothing is showing, so upstream's own copy of the switch follows.
                !active -> controller.setVideoMode(false)
                else -> settings.videoViewerVisible = false
            }
        }
    }

    /** True when Now Playing should offer the video button for [song]. */
    fun offers(controller: PlaybackController, song: SongItem?): Boolean =
        song != null && song.isPodcast && reaches(controller) && Settings.shared.musicVideoPlaybackEnabled

    /** True when the episode's video is playing and Now Playing should draw it in place of the cover. */
    fun shows(song: SongItem, state: PlaybackUiState): Boolean = song.isPodcast && state.isVideoModeActive && !ShellPlatform.desktop

    /**
     * The button: video on or off for this episode, and remembered for the ones after it. Turning
     * it on asks upstream for the video outright, which says so when the episode has none.
     */
    fun toggle(controller: PlaybackController, state: PlaybackUiState) {
        if (state.isVideoResolving) return
        val on = !state.isVideoModeActive
        wanted = on
        scope.launch { TurtleBridge.setUiPref(PREF, if (on) "on" else "off") }
        controller.setVideoMode(on)
    }
}

/** The playing episode's video, 16:9 and centred in the space the cover has. */
@Composable
internal fun PodcastVideo(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        LocalPlayerPlatform.current.MusicVideoSurface(
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            cornerRadius = 12.dp,
            fillContainer = false,
            showControls = false,
            useSurfaceView = false,
            onFullscreenClick = null,
            onPiPClick = null,
        )
    }
}
