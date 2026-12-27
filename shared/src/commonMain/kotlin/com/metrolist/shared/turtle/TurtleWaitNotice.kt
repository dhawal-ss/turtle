package com.metrolist.shared.turtle

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The song Turtle stopped waiting for, because the connection stayed away too long (HOOKS.md #100, #103). The player
 * says so where it said "Reconnecting…", for as long as the song sits there: after two minutes of silence nobody is
 * looking at a message that goes away by itself.
 */
object TurtleWaitNotice {
    private val _songId = MutableStateFlow<String?>(null)
    val songId: StateFlow<String?> = _songId.asStateFlow()

    fun show(songId: String) {
        _songId.value = songId
    }

    /** Once the listener wants to play again, the notice has done its work. */
    suspend fun clearOnPlay(wantsPlayback: Flow<Boolean>) = wantsPlayback.collect { if (it) _songId.value = null }
}
