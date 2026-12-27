package com.metrolist.shared.playback

import com.metrolist.shared.turtle.TurtleOfflineQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Offline, a queue goes on to a song that can play instead of stopping at one that can't (HOOKS.md #100). */
class TurtleOfflineQueueTest {
    // "x" is on the device, "-" needs a connection.
    private fun nearest(queue: String, current: Int, wrap: Boolean = false, backward: Boolean = false) =
        TurtleOfflineQueue.nearest(queue.toList(), current, wrap, backward) { it == 'x' }

    @Test
    fun passesOverSongsThatNeedAConnection() {
        assertEquals(3, nearest("x--x-x", 0))
        assertEquals(5, nearest("x--x-x", 3))
        assertEquals(0, nearest("x--x-x", 3, backward = true))
    }

    @Test
    fun endsWhenNothingElseCanPlay() {
        assertNull(nearest("x--", 0))
        assertNull(nearest("--x", 2))
        assertNull(nearest("--x", 2, wrap = true))
        assertNull(nearest("x", 0, wrap = true))
    }

    @Test
    fun aRepeatingQueueGoesRoundBothWays() {
        assertEquals(1, nearest("-x-x", 3, wrap = true))
        assertEquals(3, nearest("-x-x", 1, wrap = true, backward = true))
    }

    @Test
    fun aStaleOrEmptyPositionPicksNothing() {
        assertNull(nearest("", -1))
        assertNull(nearest("xx", -1, wrap = true))
        assertNull(nearest("xx", 2, wrap = true))
    }
}
