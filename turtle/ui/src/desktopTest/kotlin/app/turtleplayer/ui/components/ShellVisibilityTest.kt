package app.turtleplayer.ui.components

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShellVisibilityTest {
    // createUnsafe skips the main-thread check, so the test can drive it from runBlocking.
    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val events = Channel<String>(Channel.UNLIMITED)

    /** Stands in for the playhead poll: reports when it starts and when it is cancelled. */
    private suspend fun poll() {
        events.send("start")
        try {
            awaitCancellation()
        } finally {
            events.trySend("stop")
        }
    }

    private suspend fun next(): String = withTimeout(5_000) { events.receive() }

    private suspend fun nothingFor(ms: Long = 200) = assertNull(withTimeoutOrNull(ms) { events.receive() })

    @Test
    fun doesNotRunBelowStarted(): Unit = runBlocking {
        val owner = TestOwner().apply { registry.currentState = Lifecycle.State.CREATED }
        val job = launch { owner.lifecycle.whileStarted { poll() } }
        nothingFor()
        job.cancelAndJoin()
    }

    @Test
    fun startsOnStartedStopsOnStopAndResumes(): Unit = runBlocking {
        val owner = TestOwner().apply { registry.currentState = Lifecycle.State.CREATED }
        val job = launch { owner.lifecycle.whileStarted { poll() } }

        owner.registry.currentState = Lifecycle.State.STARTED
        assertEquals("start", next())

        // Screen off: the activity drops to CREATED.
        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals("stop", next())

        // Unlock: the poll runs again.
        owner.registry.currentState = Lifecycle.State.STARTED
        assertEquals("start", next())

        job.cancelAndJoin()
    }

    @Test
    fun startedToResumedDoesNotRestart(): Unit = runBlocking {
        val owner = TestOwner().apply { registry.currentState = Lifecycle.State.STARTED }
        val job = launch { owner.lifecycle.whileStarted { poll() } }
        assertEquals("start", next())

        owner.registry.currentState = Lifecycle.State.RESUMED
        nothingFor()

        job.cancelAndJoin()
    }
}
