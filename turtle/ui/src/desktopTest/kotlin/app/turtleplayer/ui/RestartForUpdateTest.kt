package app.turtleplayer.ui

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/** "Restart now" for an update: Turtle has to be gone before its files can be replaced. */
class RestartForUpdateTest {
    /** Closing needs the window's thread, and the click is on it: waiting there is how Turtle used to hang. */
    @Test
    fun theClickIsOverBeforeTurtleCloses() {
        val closed = CountDownLatch(1)
        val closer = AtomicReference<Thread>()
        SwingUtilities.invokeAndWait {
            TurtleDesktopUpdates.quitForUpdate(
                quit = {
                    closer.set(Thread.currentThread())
                    SwingUtilities.invokeAndWait { }
                    closed.countDown()
                },
                patience = 10.minutes,
                end = { },
            )
        }
        assertTrue(closed.await(10, TimeUnit.SECONDS), "closing never got the window's thread")
        assertNotEquals("AWT-EventQueue-0", closer.get().name)
    }

    @Test
    fun aCloseThatGetsStuckIsEnded() {
        val ended = CountDownLatch(1)
        TurtleDesktopUpdates.quitForUpdate(quit = { }, patience = 50.milliseconds, end = { ended.countDown() })
        assertTrue(ended.await(10, TimeUnit.SECONDS))
    }
}
