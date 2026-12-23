package app.turtleplayer.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.theme.ShellMotion
import kotlinx.coroutines.delay

/**
 * Now Playing on a TV: the cover on the left, what is playing and the transport on the right. Left
 * alone while music plays, it rests: the controls fade and the cover, the title and a thin line of
 * progress stay, so the set shows something worth looking at from across the room. Any key wakes it,
 * and the press that wakes it does nothing else.
 *
 * [text] stays through the rest; [controls] fade; [resting] replaces them with the progress line.
 */
@Composable
internal fun TvNowPlayingFrame(
    tint: Color,
    canRest: Boolean,
    home: FocusRequester,
    holdFocus: Boolean,
    art: @Composable (Modifier, Dp) -> Unit,
    text: @Composable ColumnScope.() -> Unit,
    resting: @Composable () -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
    overlays: @Composable BoxScope.() -> Unit,
) {
    // The remote always has a control under it: whenever nothing here holds focus (the player just
    // opened and upstream's sheet cleared it, or lyrics or the queue closed), [home] takes it.
    // Counted, not a flag: upstream's sheet clears focus in the very frame it settles open, so focus
    // can be taken and lost between two compositions, and a flag would read the same before and after.
    val inside = remember { booleanArrayOf(false) }
    var lost by remember { mutableIntStateOf(0) }
    LaunchedEffect(lost, holdFocus) {
        if (!holdFocus) return@LaunchedEffect
        repeat(TvRest.FOCUS_TRIES) {
            withFrameNanos { }
            if (inside[0]) return@LaunchedEffect
            runCatching { home.requestFocus() }
        }
    }
    var rest by remember { mutableStateOf(false) }
    var presses by remember { mutableIntStateOf(0) }
    LaunchedEffect(presses, canRest) {
        rest = false
        if (canRest) {
            delay(TvRest.AFTER_MS)
            rest = true
        }
    }
    // A still picture left on for hours marks some panels, so the resting screen shifts a little now and then.
    var drift by remember { mutableIntStateOf(0) }
    LaunchedEffect(rest) {
        drift = 0
        while (rest) {
            delay(TvRest.DRIFT_EVERY_MS)
            drift = (drift + 1) % TvRest.DRIFTS.size
        }
    }
    val shift = TvRest.DRIFTS[drift]
    val dx by animateDpAsState(shift.first.dp, ShellMotion.timed(TvRest.DRIFT_MS))
    val dy by animateDpAsState(shift.second.dp, ShellMotion.timed(TvRest.DRIFT_MS))
    val shown by animateFloatAsState(if (rest) 0f else 1f, ShellMotion.timed(if (rest) TvRest.FADE_OUT_MS else ShellMotion.EMPHASIZED_MS))
    val dark = remember(tint) { lerp(tint, Color.Black, 0.6f) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(Brush.linearGradient(listOf(tint, dark), Offset.Zero, Offset(size.width, size.height))) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val woke = rest
                presses++
                // Back still closes the player, and the media keys still do their job; an arrow or OK only wakes.
                woke && event.key in TvRest.WAKE_ONLY
            }
            .onFocusChanged {
                if (inside[0] && !it.hasFocus) lost++
                inside[0] = it.hasFocus
            }
            .focusGroup(),
    ) {
        val side = minOf(maxHeight - TvRest.EDGE_V * 2, maxWidth * 0.34f)
        Row(
            Modifier.fillMaxSize().offset { androidx.compose.ui.unit.IntOffset(dx.roundToPx(), dy.roundToPx()) }
                .padding(horizontal = TvRest.EDGE_H, vertical = TvRest.EDGE_V),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            art(Modifier.size(side), side)
            Spacer(Modifier.width(48.dp))
            // With large text it can be taller than the screen: it scrolls to whatever the remote is on.
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                text()
                Spacer(Modifier.height(20.dp))
                Box {
                    Column(Modifier.graphicsLayer { alpha = shown }) { controls() }
                    // Only composed once the controls are nearly gone: one fewer thing to draw while awake.
                    if (shown < 0.5f) Box(Modifier.graphicsLayer { alpha = 1f - shown * 2f }) { resting() }
                }
            }
        }
        overlays()
    }
}

/** The resting screen's progress: a thin line, drawn in its own layer so a tick redraws nothing else. */
@Composable
internal fun TvProgressLine(ms: () -> Long, durationMs: Long, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(top = 22.dp).height(3.dp).clip(CircleShape).drawBehind {
            drawRect(color.copy(alpha = 0.25f))
            val part = if (durationMs > 0) (ms().toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            drawRect(color, size = Size(size.width * part, size.height))
        },
    )
}

internal object TvRest {
    /** How long the controls stay after the last key press while something plays. */
    const val AFTER_MS = 12_000L
    const val FADE_OUT_MS = 900
    const val DRIFT_EVERY_MS = 90_000L
    const val DRIFT_MS = 4_000

    /** Small steps around the resting position, in dp. */
    val DRIFTS = listOf(0 to 0, 10 to 6, 0 to 12, -10 to 6, -10 to -6, 0 to -12, 10 to -6)

    /** Frames to keep asking for focus while the sheet is still opening (about ten seconds). */
    const val FOCUS_TRIES = 600

    /** Kept clear at the picture's edges, for sets that crop it. */
    val EDGE_H = 56.dp
    val EDGE_V = 40.dp

    /** Keys that only wake a resting screen. */
    val WAKE_ONLY = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
}
