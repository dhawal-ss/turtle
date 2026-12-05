package app.turtleplayer.ui.screens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NowPlayingFrameTest {
    @Test
    fun phonePortraitKeepsTodaysColumn() {
        val frame = nowPlayingFrame(411.dp, 819.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.COLUMN, frame.arrangement)
        assertTrue(frame.artSide.isUnspecified, "art should take the column's leftover height: ${frame.artSide}")
        assertEquals(Dp.Infinity, frame.contentMaxWidth)
    }

    @Test
    fun landscapePhoneIsARowWithHeightBoundArt() {
        val frame = nowPlayingFrame(800.dp, 360.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.ROW, frame.arrangement)
        assertEquals(328.dp, frame.artSide)
        assertEquals(560.dp, frame.contentMaxWidth)
    }

    @Test
    fun narrowLandscapePhoneStillLeavesTheControlsRoom() {
        val frame = nowPlayingFrame(640.dp, 360.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.ROW, frame.arrangement)
        // Side padding 48, gap 32 and the transport's 320 come first.
        assertTrue(frame.artSide <= 640.dp - 48.dp - 32.dp - 320.dp, "art ${frame.artSide} crowds the controls")
        assertTrue(frame.artSide > 0.dp)
    }

    @Test
    fun tabletLandscapeCapsArtAndControls() {
        val frame = nowPlayingFrame(1280.dp, 752.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.ROW, frame.arrangement)
        assertEquals(560.dp, frame.artSide)
        assertEquals(560.dp, frame.contentMaxWidth)
    }

    @Test
    fun tabletPortraitCentresCappedColumn() {
        val frame = nowPlayingFrame(800.dp, 1232.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.COLUMN, frame.arrangement)
        assertEquals(560.dp, frame.contentMaxWidth)
    }

    @Test
    fun wideThresholdIs600() {
        assertEquals(Dp.Infinity, nowPlayingFrame(599.dp, 1000.dp, tallControls = false).contentMaxWidth)
        assertEquals(560.dp, nowPlayingFrame(600.dp, 1000.dp, tallControls = false).contentMaxWidth)
    }

    @Test
    fun shortPortraitScrollsWithBoundedArt() {
        val frame = nowPlayingFrame(411.dp, 420.dp, tallControls = true)
        assertEquals(NowPlayingArrangement.SCROLLING_COLUMN, frame.arrangement)
        assertTrue(frame.artSide <= 280.dp, "art ${frame.artSide}")
        assertTrue(frame.artSide <= 210.dp, "art ${frame.artSide} is more than half the height")
        assertTrue(frame.artSide >= 96.dp, "art ${frame.artSide}")
    }

    @Test
    fun steerAllowanceDecidesTheSmallPhone() {
        assertEquals(NowPlayingArrangement.COLUMN, nowPlayingFrame(360.dp, 568.dp, tallControls = false).arrangement)
        // With the dial, weighted art would shrink to a sliver: the column scrolls instead.
        assertEquals(NowPlayingArrangement.SCROLLING_COLUMN, nowPlayingFrame(360.dp, 568.dp, tallControls = true).arrangement)
    }

    @Test
    fun neverNegative() {
        assertTrue(nowPlayingFrame(200.dp, 120.dp, tallControls = true).artSide >= 0.dp)
        assertTrue(nowPlayingFrame(601.dp, 40.dp, tallControls = true).artSide >= 0.dp)
    }
}
