package app.turtleplayer.bridge

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A state watcher outlives the read Compose refuses while the app is still starting. */
class SettledSnapshotFlowTest {
    private val refused = "Reading a state that was created after the snapshot was taken or in a snapshot that has not yet been applied"

    @Test
    fun aReadRefusedAtStartIsMadeAgain() = runTest {
        var reads = 0
        val value = settledSnapshotFlow {
            reads++
            if (reads <= 2) throw IllegalStateException(refused)
            "liked"
        }.first()
        assertEquals("liked", value)
        assertEquals(3, reads)
    }

    @Test
    fun itStillFollowsTheStateAfterwards() = runTest {
        val state = mutableStateOf(1)
        var refuse = true
        val seen = mutableListOf<Int>()
        val job = launch {
            settledSnapshotFlow {
                if (refuse) {
                    refuse = false
                    throw IllegalStateException(refused)
                }
                state.value
            }.take(2).toList(seen)
        }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1), seen)
        state.value = 2
        Snapshot.sendApplyNotifications()
        testScheduler.advanceUntilIdle()
        job.join()
        assertEquals(listOf(1, 2), seen)
    }

    @Test
    fun aReadThatNeverWorksStillFails() = runTest {
        var reads = 0
        assertFailsWith<IllegalStateException> {
            settledSnapshotFlow<String> {
                reads++
                throw IllegalStateException(refused)
            }.first()
        }
        // The first read and five more.
        assertEquals(6, reads)
    }

    @Test
    fun anotherKindOfFailureIsNotRetried() = runTest {
        var reads = 0
        assertFailsWith<IllegalArgumentException> {
            settledSnapshotFlow<String> {
                reads++
                throw IllegalArgumentException("not a snapshot matter")
            }.first()
        }
        assertEquals(1, reads)
    }
}
