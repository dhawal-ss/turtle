package com.metrolist.android.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.components.BottomSheetState
import com.metrolist.shared.ui.components.COLLAPSED_ANCHOR
import com.metrolist.shared.ui.components.EXPANDED_ANCHOR
import com.metrolist.shared.ui.components.rememberBottomSheetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Android rebuilds the screen for a new text size or theme. The player sheet comes back the way it was (HOOKS.md #104). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TurtlePlayerSheetTest {
    private lateinit var sheet: BottomSheetState

    private fun ComponentActivity.show(expandedBound: Dp = 800.dp) =
        setContent {
            MaterialTheme {
                sheet = rememberBottomSheetState(dismissedBound = 0.dp, expandedBound = expandedBound, collapsedBound = 64.dp)
                LaunchedEffect(Unit) { sheet.startOffScreenUnlessOpen() }
            }
        }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))

    @Test
    fun anOpenPlayerIsStillOpenAfterTheScreenIsRebuilt() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().show()
        settle()
        assertEquals("a first start keeps the player off screen", 0.dp, sheet.value)
        sheet.expandSoft()
        settle()
        assertEquals(800.dp, sheet.value)

        val before = sheet
        activity.recreate()
        // A larger text size or another orientation also changes how tall the sheet is.
        activity.get().show(expandedBound = 640.dp)
        settle()
        assertNotSame("the screen was not rebuilt", before, sheet)
        assertEquals(EXPANDED_ANCHOR, sheet.targetAnchor)
        assertEquals("the player counts as open but isn't on screen", 640.dp, sheet.value)
        assertTrue(sheet.isExpanded)
    }

    @Test
    fun aClosedPlayerDoesNotOpenByItself() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().show()
        settle()
        sheet.collapseSoft()
        settle()
        assertEquals(64.dp, sheet.value)
        activity.recreate()
        activity.get().show()
        settle()
        assertEquals(COLLAPSED_ANCHOR, sheet.targetAnchor)
        assertTrue("opened by itself: ${sheet.value}", sheet.value <= 64.dp)
    }
}
