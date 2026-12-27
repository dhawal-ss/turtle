package com.metrolist.android.ui

import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.components.BottomSheetState
import com.metrolist.shared.ui.components.EXPANDED_ANCHOR

/**
 * Puts the player off screen for its opening animation, unless it was open when Android rebuilt the screen
 * (a new text size, light or dark): then it stays open. It would still count as open, so nothing would bring it back.
 */
internal suspend fun BottomSheetState.startOffScreenUnlessOpen() {
    if (targetAnchor != EXPANDED_ANCHOR) snapTo(0.dp)
}
