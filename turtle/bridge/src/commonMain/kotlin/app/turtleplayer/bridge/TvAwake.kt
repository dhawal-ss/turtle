package app.turtleplayer.bridge

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * Keeps a TV's screen on while something plays.
 *
 * A TV starts its screensaver after a stretch with no remote input (ten minutes on the owner's TCL
 * Google TV), and the TV's own media service pauses whatever is playing when it does: the TCL's log
 * reads "TclMediaSessionService: paused media controller" the moment the dream starts (7 Dec 2026).
 * Music then stopped 10 to 20 minutes into every listen. A screen wake lock keeps the screensaver
 * away while music plays; on pause it is let go, so the TV's usual timer runs from there.
 *
 * Phones, tablets and desktops get no lock: [tvScreenLock] is null there.
 */
internal object TvAwake {
    /** How long one hold lasts. Renewed well before it runs out, so a dead coroutine can't keep the screen on for good. */
    const val HOLD_MS = 20 * 60_000L
    const val RENEW_MS = 10 * 60_000L

    suspend fun whilePlaying(isPlaying: StateFlow<Boolean>, lock: ScreenLock? = tvScreenLock()) {
        if (lock == null) return
        try {
            isPlaying.collectLatest { playing ->
                if (!playing) {
                    lock.letGo()
                    return@collectLatest
                }
                while (true) {
                    lock.hold(HOLD_MS)
                    delay(RENEW_MS)
                }
            }
        } finally {
            lock.letGo()
        }
    }
}

/** A platform lock that keeps the screen (and so the TV) awake. Both calls may repeat. */
internal interface ScreenLock {
    fun hold(forMs: Long)
    fun letGo()
}

/** The screen lock on a TV; null on anything else. */
internal expect fun tvScreenLock(): ScreenLock?
