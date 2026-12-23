package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How Now Playing arranges its art and controls for the window it has. */
internal enum class NowPlayingArrangement {
    /** Today's phone column: the art takes whatever height the controls leave. */
    COLUMN,

    /** A column too short for weighted art: a bounded square, and the whole column scrolls. */
    SCROLLING_COLUMN,

    /** Landscape: square art on the left, the controls beside it. */
    ROW,
}

/**
 * The arrangement and its sizes. [artSide] is [Dp.Unspecified] when the art takes the column's
 * leftover height; [contentMaxWidth] is [Dp.Infinity] when the controls may span the window.
 */
internal data class NowPlayingFrame(
    val arrangement: NowPlayingArrangement,
    val artSide: Dp,
    val contentMaxWidth: Dp,
)

// Window width where the controls stop stretching (tablets, unfolded foldables).
internal val NowPlayingWide = 600.dp

// The controls' widest, at NowPlayingWide and up.
internal val NowPlayingControlsMax = 560.dp

// The transport row's 52 + 60 + 72 + 60 + 52 dp, plus slack.
private val RowControlsMin = 320.dp

// Largest art in the row arrangement.
private val RowArtMax = 560.dp

// Between the art and the controls in the row arrangement.
private val RowGap = 32.dp

// Now Playing's horizontal padding.
private val SidePad = 24.dp

// The art's vertical padding.
private val ArtPad = 16.dp

// Header 56 + art padding 32 + title row ~80 + seek 48 + times 16 + spacer 8 + transport 72 + Devices row 48 + bottom spacer 12.
private val ColumnChrome = 380.dp

// The Steer dial with its captions and notes, or the spoken-word controls.
private val TallControlsAllowance = 150.dp

// What twice the text size adds: to the header, title and times, and to the dial.
private val ColumnText = 72.dp
private val TallControlsText = 60.dp

// Below this, weighted art is a sliver: the column scrolls instead.
private val ArtMin = 160.dp

// Largest art in the scrolling column, so the controls start near the fold.
private val ScrollArtMax = 280.dp

// Smallest art in the scrolling column.
private val ArtFloor = 96.dp

// Today's cap on the column's art.
private val ColumnArtMax = 480.dp

/**
 * Chooses Now Playing's arrangement for a [width] x [height] window, measured after system bars
 * and cutouts and before the side padding. [tallControls] when the Steer dial or spoken-word
 * controls show under the transport. [fontScale] above 1 makes the controls taller.
 */
internal fun nowPlayingFrame(width: Dp, height: Dp, tallControls: Boolean, fontScale: Float = 1f): NowPlayingFrame {
    if (width > height && width >= NowPlayingWide) {
        val art = minOf(height - ArtPad * 2, width - SidePad * 2 - RowGap - RowControlsMin, RowArtMax).coerceAtLeast(0.dp)
        return NowPlayingFrame(NowPlayingArrangement.ROW, art, NowPlayingControlsMax)
    }
    val cap = if (width >= NowPlayingWide) NowPlayingControlsMax else Dp.Infinity
    val larger = (fontScale - 1f).coerceAtLeast(0f)
    val needed = ColumnChrome + ColumnText * larger + (if (tallControls) TallControlsAllowance + TallControlsText * larger else 0.dp)
    if (height - needed >= ArtMin) return NowPlayingFrame(NowPlayingArrangement.COLUMN, Dp.Unspecified, cap)
    val art = minOf(minOf(width, cap) - SidePad * 2, ScrollArtMax, height * 0.5f).coerceAtLeast(ArtFloor)
    return NowPlayingFrame(NowPlayingArrangement.SCROLLING_COLUMN, art, cap)
}

/**
 * Now Playing's frame inside the system bars and cutouts, arranged by [nowPlayingFrame]:
 * - COLUMN: [header], the art as the largest square (up to 480 dp) the [controls] leave, then the
 *   controls. Capped at 560 dp and centred on wide windows.
 * - SCROLLING_COLUMN: the same column with a bounded square of art, scrolling as a whole.
 * - ROW (landscape): the art, sized to the window height, beside a column with the header pinned
 *   on top and the controls centred under it, scrolling when they don't fit.
 * The Steer dial at the end of [controls] is never clipped: it is on screen or a scroll away.
 * [art] gets the modifier that sizes it.
 */
@Composable
internal fun NowPlayingFrameLayout(
    tallControls: Boolean,
    header: @Composable () -> Unit,
    art: @Composable (Modifier) -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .windowInsetsPadding(WindowInsets.displayCutout),
        contentAlignment = Alignment.TopCenter,
    ) {
        val fontScale = LocalDensity.current.fontScale
        val frame = remember(maxWidth, maxHeight, tallControls, fontScale) { nowPlayingFrame(maxWidth, maxHeight, tallControls, fontScale) }
        val capped = if (frame.contentMaxWidth == Dp.Infinity) Modifier else Modifier.widthIn(max = frame.contentMaxWidth + SidePad * 2)
        when (frame.arrangement) {
            NowPlayingArrangement.COLUMN ->
                Column(
                    Modifier.fillMaxHeight().then(capped).fillMaxWidth().padding(horizontal = SidePad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    header()
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = ArtPad), contentAlignment = Alignment.Center) {
                        art(Modifier.widthIn(max = ColumnArtMax).aspectRatio(1f))
                    }
                    controls()
                }
            NowPlayingArrangement.SCROLLING_COLUMN ->
                Column(
                    Modifier.fillMaxHeight().then(capped).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = SidePad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    header()
                    Box(Modifier.padding(vertical = ArtPad).size(frame.artSide), contentAlignment = Alignment.Center) {
                        art(Modifier.fillMaxSize())
                    }
                    controls()
                }
            NowPlayingArrangement.ROW ->
                Row(
                    Modifier.fillMaxSize().padding(horizontal = SidePad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RowGap, Alignment.CenterHorizontally),
                ) {
                    Box(Modifier.size(frame.artSide), contentAlignment = Alignment.Center) { art(Modifier.fillMaxSize()) }
                    Column(
                        Modifier.weight(1f, fill = false).widthIn(max = frame.contentMaxWidth).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Pinned, so Minimize is always on screen.
                        header()
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                                controls()
                            }
                        }
                    }
                }
        }
    }
}
