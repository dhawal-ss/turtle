package com.metrolist.shared.playback

import com.metrolist.shared.turtle.TurtleBrokenFiles
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class TurtleBrokenFilesTest {
    @Test
    fun aBrokenFileStaysOutUntilItChanges() {
        TurtleBrokenFiles.mark("test/a", "300:1")
        assertTrue(TurtleBrokenFiles.isBroken("test/a") { "300:1" })
        assertFalse(TurtleBrokenFiles.isBroken("test/a") { "4000:2" }, "downloaded again")
        TurtleBrokenFiles.mark("test/a", "4000:2")
        assertTrue(TurtleBrokenFiles.isBroken("test/a") { "4000:2" }, "broken again")
    }

    @Test
    fun aFileThatNeverFailedIsNotLookedAt() {
        assertFalse(TurtleBrokenFiles.isBroken("test/fine") { fail("read the file") })
    }
}
