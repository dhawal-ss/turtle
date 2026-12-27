package com.metrolist.shared.deviceconnect

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import com.metrolist.shared.playback.MusicQueueSnapshot

/**
 * Turtle: music that comes back to this device while its song still opens (behavior patch #102 in `turtle/HOOKS.md`).
 *
 * The move is over, so nothing holds the listener's commands any more, and the player doesn't have the song yet. What is
 * pressed or changed now changes what it opens. Without this a pause was undone as soon as the song was there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class TurtleLocalResume {
    private val _opening = MutableStateFlow<DcPlaybackSnapshot?>(null)
    val opening: StateFlow<DcPlaybackSnapshot?> = _opening.asStateFlow()

    /**
     * Returns once [apply] has finished for the last word on what to play, or another song was chosen here. [begin] ends
     * the move, and what is pressed while it does counts already.
     */
    suspend fun play(
        snapshot: DcPlaybackSnapshot,
        begin: suspend () -> Unit = {},
        apply: suspend (DcPlaybackSnapshot, isWanted: () -> Boolean) -> Unit,
    ) {
        _opening.value = snapshot
        try {
            begin()
            while (true) {
                val applied =
                    _opening.mapLatest { wanted -> wanted?.also { apply(it) { _opening.value === it } } }.first() ?: return
                if (_opening.compareAndSet(applied, null)) return
            }
        } finally {
            _opening.value = null
        }
    }

    /**
     * True when [command] changed what is opening; otherwise the player has to deal with it, as always. A place in the
     * queue only counts in the queue the listener saw, [shown].
     */
    fun takes(
        command: DcPlaybackCommand,
        shown: MusicQueueSnapshot? = null,
    ): Boolean {
        while (true) {
            val now = _opening.value ?: return false
            if (command.action in OTHER_MUSIC) {
                if (_opening.compareAndSet(now, null)) return false
                continue
            }
            if (command.action in FOR_THE_PLAYER) return false
            if (command.isQueueIndexed() && (shown == null || !sameDcQueue(shown.forDeviceConnect(), now.playback.queue))) return false
            val change = reduceDcPlayback(now.playback, command) ?: return false
            if (command.action == DcPlaybackAction.NEXT && !change.trackChanged) {
                // The end of the queue, where only the player knows what comes next.
                if (_opening.compareAndSet(now, null)) return false
                continue
            }
            val next =
                now.copy(
                    revision = now.revision + 1,
                    trackRevision = now.trackRevision + if (change.trackChanged) 1 else 0,
                    playback = change.playback,
                )
            if (_opening.compareAndSet(now, next)) return true
        }
    }

    private companion object {
        val OTHER_MUSIC = setOf(DcPlaybackAction.SELECT, DcPlaybackAction.REPLACE_QUEUE, DcPlaybackAction.CLEAR)
        val FOR_THE_PLAYER = setOf(DcPlaybackAction.VOLUME, DcPlaybackAction.REPLACE_CURRENT)
    }
}
