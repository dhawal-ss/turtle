package app.turtleplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Whether anything Shell draws is actually on screen.
 *
 * Upstream's desktop reports this per window and gates its own samplers on it — its playback sampler
 * drops from 20 Hz to 1 Hz with no window showing. Shell replaced the whole visible UI and read none
 * of it, so work Shell started kept running with the app hidden to the tray, which matters for an app
 * meant to sit in the background all day.
 *
 * The signal's default is a flow that is always true, so phones, iOS and tests never see false here:
 * phones stop their polling through the lifecycle instead, in [whileStarted].
 */
@Composable
internal fun shellVisible(): Boolean {
    val visible by LocalVisualWorkActive.current.collectAsState()
    return visible
}

/**
 * Runs [block] only while the host (the Android activity or the desktop window) is at least STARTED:
 * cancels it on stop and runs it again on start.
 *
 * It follows the lifecycle from inside the coroutine because Android pauses recomposition while the
 * activity is stopped, so a composable state gate would not re-key the effect until it was back.
 */
internal suspend fun Lifecycle.whileStarted(block: suspend () -> Unit) {
    currentStateFlow
        .map { it.isAtLeast(Lifecycle.State.STARTED) }
        .distinctUntilChanged()
        .collectLatest { started -> if (started) block() }
}
