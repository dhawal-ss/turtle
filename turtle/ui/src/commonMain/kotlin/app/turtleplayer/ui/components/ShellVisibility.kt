package app.turtleplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.metrolist.shared.ui.components.LocalVisualWorkActive

/**
 * Whether anything Shell draws is actually on screen.
 *
 * Upstream's desktop reports this per window and gates its own samplers on it — its playback sampler
 * drops from 20 Hz to 1 Hz with no window showing. Shell replaced the whole visible UI and read none
 * of it, so work Shell started kept running with the app hidden to the tray, which matters for an app
 * meant to sit in the background all day.
 *
 * The signal's default is a flow that is always true, so phones, iOS and tests behave as before: only
 * desktop, which provides a real one, ever sees false.
 */
@Composable
internal fun shellVisible(): Boolean {
    val visible by LocalVisualWorkActive.current.collectAsState()
    return visible
}
