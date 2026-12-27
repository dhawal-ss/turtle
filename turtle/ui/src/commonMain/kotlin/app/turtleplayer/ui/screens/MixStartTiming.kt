package app.turtleplayer.ui.screens

import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/** Capture before saving picks, since even that step can suspend. */
internal class MixStartIntent(controller: PlaybackController) {
    val before = controller.state.value
    private val command = controller.playbackCommandGeneration
    private val anchor = ShellQueue.mark()

    fun superseded(controller: PlaybackController): Boolean {
        val now = controller.state.value
        return command != controller.playbackCommandGeneration || anchor !== ShellQueue.mark() ||
            startedElsewhere(before, now) || (before.isPlaying && !now.isPlaying && !now.isLoading && !now.isReconnecting)
    }
}

internal enum class MixOutcome { PLAYING, EMPTY, SUPERSEDED, UNCONFIRMED, ERROR, CANCELLED, TIMEOUT }

/** Elapsed milliseconds from the tap. Playing is controller confirmation, never an acoustic measurement. */
internal data class MixStartReport(
    val lookupFinishedMs: Long?,
    val dispatchMs: Long?,
    val acceptedMs: Long?,
    val elapsedMs: Long,
    val bufferingEpisodes: Int,
    val casting: Boolean?,
    val outcome: MixOutcome,
)

/** Only the latest anonymous result stays in memory for local debugging. */
internal class MixStartTiming(
    private val clock: TimeSource = TimeSource.Monotonic,
    private val publish: (MixStartReport) -> Unit = { latest.value = it },
) {
    companion object {
        val latest = MutableStateFlow<MixStartReport?>(null)
    }

    private val start = clock.markNow()
    private fun elapsed() = start.elapsedNow().inWholeMilliseconds
    private var lookup: Long? = null
    private var sent: Long? = null
    private var landed: Long? = null
    private var buffering = 0
    private var casting: Boolean? = null
    private var done = false

    fun lookupFinished() { lookup = elapsed() }
    fun dispatch() { sent = elapsed() }
    fun accepted() { landed = elapsed() }

    fun finishIfPending() {
        if (landed == null) finish(MixOutcome.CANCELLED)
    }

    fun finish(outcome: MixOutcome) {
        if (done) return
        done = true
        publish(MixStartReport(lookup, sent, landed, elapsed(), buffering, casting, outcome))
    }

    suspend fun observe(controller: PlaybackController, ids: Set<String>, timeoutMs: Long = 15_000) {
        var waiting = false
        try {
            val state = withTimeoutOrNull(timeoutMs) {
                controller.state.first { state ->
                    if (state.currentSong?.id !in ids) return@first true
                    casting = state.castState.isConnected
                    val busy = state.isLoading || state.isReconnecting
                    if (busy && !waiting) buffering++
                    waiting = busy
                    state.error != null || (state.isPlaying && !busy)
                }
            }
            finish(
                when {
                    state == null -> MixOutcome.TIMEOUT
                    state.currentSong?.id !in ids -> MixOutcome.SUPERSEDED
                    state.error != null -> MixOutcome.ERROR
                    else -> MixOutcome.PLAYING
                },
            )
        } finally {
            finish(MixOutcome.CANCELLED)
        }
    }
}
