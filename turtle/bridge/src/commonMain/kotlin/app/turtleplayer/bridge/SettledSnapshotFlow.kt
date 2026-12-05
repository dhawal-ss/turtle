package app.turtleplayer.bridge

import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen

/**
 * [snapshotFlow] for a watcher that starts off the main thread while the app is still starting.
 *
 * Such a read can meet a state another thread created an instant ago. Compose refuses it ("Reading
 * a state that was created after the snapshot was taken or in a snapshot that has not yet been
 * applied") and the exception ends the flow for good: on the first iPhone simulator run (5 Dec
 * 2026) it stopped the like watcher for the whole session, so likes would not have reached taste.
 * The state is readable a moment later, so the read is made again, a few times, before giving up.
 * Each new start emits the current value, as the first one does. (Upstream's liked songs became a
 * flow of its own in the merge of the same day; the watchers that still read Compose state use this.)
 */
internal fun <T> settledSnapshotFlow(block: () -> T): Flow<T> =
    snapshotFlow(block).retryWhen { cause, attempt ->
        val again = cause is IllegalStateException && attempt < SNAPSHOT_RETRIES
        if (again) delay(SNAPSHOT_RETRY_MS * (attempt + 1))
        again
    }

private const val SNAPSHOT_RETRIES = 5L
private const val SNAPSHOT_RETRY_MS = 50L
