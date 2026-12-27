package com.metrolist.android.playback

import android.media.AudioManager
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Turtle: keeps the phone's audio focus while a song waits for the connection (behavior patches #103 and #107 in
 * `turtle/HOOKS.md`).
 *
 * The player has nothing loaded then, so Media3 gives the focus back. Without it nobody tells Turtle that another app
 * started playing or that the headphones were pulled out, and the song would start over that app or on the speaker.
 */
internal class TurtleWaitFocus(
    private val audioManager: AudioManager,
    private val mayTake: () -> Boolean,
    /** Another app plays now, or a call goes on. */
    private val onLost: () -> Unit,
) {
    private var held = false
    private var playerTookOver: () -> Boolean = { false }
    private val _interrupted = MutableStateFlow(false)

    /** Another app needs the sound for a moment: the song waits for that too. */
    val interrupted: StateFlow<Boolean> = _interrupted.asStateFlow()

    private val listener =
        AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> _interrupted.value = false
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> _interrupted.value = held && !playerTookOver()
                AudioManager.AUDIOFOCUS_LOSS -> {
                    // The song is loading: the one who took the focus is our own player.
                    val lost = held && !playerTookOver()
                    release()
                    if (lost) onLost()
                }
            }
        }

    /** Called with every change of the player. Holds on from the start of a wait until the player has something to play. */
    fun update(
        wantsPlayback: Boolean,
        playbackState: Int,
        waiting: Boolean,
        playsHere: Boolean,
        currentState: () -> Int = { playbackState },
    ) {
        playerTookOver = { currentState() != Player.STATE_IDLE }
        if (wantsPlayback && playsHere && playbackState == Player.STATE_IDLE && (waiting || held)) hold() else release()
    }

    @Suppress("DEPRECATION") // The newer call needs Android 8.
    private fun hold() {
        if (held || !mayTake()) return
        held = true
        val granted =
            audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!granted) {
            held = false
            onLost()
        }
    }

    @Suppress("DEPRECATION")
    fun release() {
        if (!held) return
        held = false
        _interrupted.value = false
        audioManager.abandonAudioFocus(listener)
    }
}
