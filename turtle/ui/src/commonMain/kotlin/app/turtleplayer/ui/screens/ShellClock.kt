package app.turtleplayer.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.turtleplayer.ui.components.shellVisible
import app.turtleplayer.ui.components.whileStarted
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

private fun PlaybackUiState.calm() = copy(
    positionMs = 0L,
    bufferedPositionMs = 0L,
    sleepTimerState = sleepTimerState.copy(remainingMs = null),
    castState = castState.copy(positionMs = 0L),
)

/**
 * Playback state without the position (a cast receiver's too) and the sleep-timer countdown, which
 * update continuously: screens that collect this recompose on song, queue, play/pause and mode changes
 * only. Read the position in a leaf with [rememberLivePosition], and the countdown from
 * `controller.state` in a leaf.
 */
@Composable
internal fun PlaybackController.rememberCalmState(): State<PlaybackUiState> {
    val flow = remember(this) { state.map { it.calm() }.distinctUntilChanged() }
    return flow.collectAsState(remember(this) { state.value.calm() })
}

/** The playback position on screen; only composables that read [ms] recompose. */
@Stable
internal class LivePosition(initial: Long) {
    var ms by mutableLongStateOf(initial)
}

/**
 * The one playback position every surface of a controller shows. However many are on screen, one of
 * them samples it for all (see [follow]): on desktop a read takes the player lock and asks the native
 * audio clock, so panels must not each add their own.
 */
internal class ShellClock private constructor(private val controller: PlaybackController) {
    val live = LivePosition(read())
    private val sampler = Mutex()

    /** A seek made here that the player does not show yet: another device has it, or it was refused. */
    private class Asked(val ms: Long, val songId: String?, val index: Int)

    private val asked = MutableStateFlow<Asked?>(null)

    /** What makes the position jump. While playing the samples follow it, so only a pause carries it. */
    private data class Mark(val songId: String?, val index: Int, val playing: Boolean, val pausedMs: Long, val pausedCastMs: Long)

    private fun mark(s: PlaybackUiState) = Mark(
        s.currentSong?.id, s.currentQueueIndex, s.isPlaying,
        if (s.isPlaying) 0L else s.positionMs, if (s.isPlaying) 0L else s.castState.positionMs,
    )

    /** The real position. A cast receiver's own: Android's controller reads the silent local player then. */
    private fun read(): Long = controller.state.value.castState.let { if (it.isConnected) it.positionMs else controller.currentPositionMs() }

    /** Reads the position for a surface about to draw, unless a visible one is keeping it fresh already. */
    fun refreshIfIdle() {
        if (!sampler.isLocked && asked.value == null) live.ms = read()
    }

    /**
     * Seeks, and shows [ms] on every surface straight away. Should the player not get there (a remote
     * device or a room's host said no), they go back to the real position after [ASKED_MS].
     */
    fun seekTo(ms: Long) {
        controller.seekTo(ms)
        val now = read()
        val s = controller.state.value
        val there = near(now, ms)
        asked.value = if (there) null else Asked(ms, s.currentSong?.id, s.currentQueueIndex)
        live.ms = if (there) now else ms
    }

    /**
     * Keeps [live] right while the caller is on screen. Every visible surface calls this; the first
     * samples and the rest wait, and when it leaves the next takes over. It reads four times a second
     * while playing. Paused, it reads only when the state says something moved: a seek from the lyrics,
     * the system's controls or another device, or another song (or another copy of it) coming on.
     */
    suspend fun follow(): Unit = sampler.withLock {
        combine(controller.state.map(::mark).distinctUntilChanged(), asked) { mark, ask -> mark to ask }.collectLatest { (mark, ask) ->
            if (ask != null) {
                if (ask.songId == mark.songId && ask.index == mark.index) awaitArrival(ask, mark.playing)
                asked.compareAndSet(ask, null)
            }
            // A newer seek has its own turn.
            if (asked.value != null) return@collectLatest
            live.ms = read()
            while (mark.playing) {
                delay(SAMPLE_MS)
                live.ms = read()
            }
        }
    }

    /** Waits until the player is where [ask] wanted it, or has had long enough. Paused, a change of state starts this over. */
    private suspend fun awaitArrival(ask: Asked, playing: Boolean) {
        if (!playing) {
            if (!near(read(), ask.ms)) delay(ASKED_MS)
            return
        }
        repeat((ASKED_MS / SAMPLE_MS).toInt()) {
            if (near(read(), ask.ms)) return
            delay(SAMPLE_MS)
        }
    }

    private fun near(at: Long, target: Long) = abs(at - target) <= NEAR_MS

    companion object {
        private const val SAMPLE_MS = 250L
        private const val ASKED_MS = 1_500L
        private const val NEAR_MS = 1_000L

        private var current: ShellClock? = null

        /** The clock of [controller]; there is one controller at a time, so only the latest is kept. */
        fun of(controller: PlaybackController): ShellClock =
            current?.takeIf { it.controller === controller } ?: ShellClock(controller).also { current = it }
    }
}

/** Seeks and moves every surface that shows the position with it: Shell's controls seek through this. */
internal fun PlaybackController.seekShown(ms: Long) = ShellClock.of(this).seekTo(ms)

/**
 * The shared position of [controller], kept right while this surface is on screen: not with every
 * window hidden, and on Android not while the activity is stopped (screen off, app in the background).
 * It is read again as soon as either comes back, so the seek bar is right after unlock.
 */
@Composable
internal fun rememberLivePosition(controller: PlaybackController): LivePosition {
    val clock = remember(controller) { ShellClock.of(controller).also { it.refreshIfIdle() } }
    val visible = shellVisible()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(clock, visible, lifecycle) {
        if (visible) lifecycle.whileStarted { clock.follow() }
    }
    return clock.live
}
