package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_next
import app.turtleplayer.ui.generated.resources.shell_previous
import app.turtleplayer.ui.theme.ShellMotion
import com.metrolist.shared.model.RepeatMode
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** Past this far into a song, Previous replays it (PlaybackUiState.canSkipPrevious, ExoPlayer's default). */
internal const val RESTART_PREVIOUS_MS = 3_000L

/** Share of the art's width a drag must cover to skip without a flick. */
internal const val ART_SWIPE_SHARE = 0.3f

/** How much of a drag toward a side with nothing to skip to moves the art. */
internal const val ART_RESISTANCE = 0.25f

/** How long a swipe waits for the player to show the song it skipped to before springing back. */
private const val LANDING_WAIT_MS = 2_000L

/** The space between the cover and the covers beside it. */
private val ArtGap = 16.dp

/** A flick this fast (per second) skips even when short. */
private val ArtFling = 800.dp

/** The songs a swipe on the cover goes to: [previous] from the left, [next] from the right; null where it goes nowhere. */
internal data class ArtPeek(val previous: SongItem?, val next: SongItem?)

/**
 * What swiping the cover would play, in the order Up next shows ([PlaybackUiState.queue] around the
 * current entry): the next entry, the queue's start under repeat-all, or the first suggestion; back,
 * the entry before, the queue's end under repeat-all, or this song again past 3 s, as Previous does.
 * [repeat] is the mode the player shows, which on phones comes from upstream's view model.
 */
internal fun artPeek(state: PlaybackUiState, positionMs: Long, repeat: RepeatMode = state.repeatMode): ArtPeek {
    val queue = state.queue
    val i = state.currentQueueIndex
    if (i !in queue.indices) return ArtPeek(null, null)
    val next = queue.getOrNull(i + 1)
        ?: queue.firstOrNull().takeIf { repeat == RepeatMode.ALL }
        ?: state.suggestedTracks.firstOrNull()
    val previous = when {
        positionMs > RESTART_PREVIOUS_MS -> state.currentSong ?: queue[i]
        i > 0 -> queue[i - 1]
        repeat == RepeatMode.ALL -> queue.lastOrNull()
        else -> null
    }
    return ArtPeek(previous, next)
}

/** Where a released swipe goes. */
internal enum class ArtSwipe { NEXT, PREVIOUS, NONE }

/**
 * A swipe of [dx] released at [velocityX] skips when it covered [ART_SWIPE_SHARE] of [distancePx]
 * (the art's width and the gap), or was a flick of at least [flingPx] per second over [minPx], and
 * [peek] has a song on that side.
 */
internal fun artSwipeOutcome(dx: Float, velocityX: Float, distancePx: Float, minPx: Float, flingPx: Float, peek: ArtPeek): ArtSwipe {
    if (distancePx <= 0f) return ArtSwipe.NONE
    val far = abs(dx) >= ART_SWIPE_SHARE * distancePx
    if (dx < 0f && peek.next != null && (far || (-velocityX >= flingPx && -dx >= minPx))) return ArtSwipe.NEXT
    if (dx > 0f && peek.previous != null && (far || (velocityX >= flingPx && dx >= minPx))) return ArtSwipe.PREVIOUS
    return ArtSwipe.NONE
}

/**
 * The art's offset after a drag of [amount] from [current]: it follows the finger toward a side with
 * a song, and gives only [ART_RESISTANCE] of the way toward a side with none. Never past [limit].
 */
internal fun artDrag(current: Float, amount: Float, peek: ArtPeek, limit: Float = Float.POSITIVE_INFINITY): Float {
    val target = current + amount
    val open = when {
        target < 0f -> peek.next != null
        target > 0f -> peek.previous != null
        else -> true
    }
    // Back toward the middle always follows the finger.
    val moved = if (open || abs(target) < abs(current)) target else current + amount * ART_RESISTANCE
    return if (limit > 0f && limit.isFinite()) moved.coerceIn(-limit, limit) else moved
}

/**
 * The phone player's cover, swiped sideways to skip as in Spotify: the next or previous cover slides
 * in beside it, a light tick marks the point where letting go skips, and the new cover settles in the
 * middle before the song changes, so it never slides twice. A short drag springs back. Screen readers
 * get Next and Previous as actions instead.
 *
 * Shell has no reduced-motion setting of its own: the settle animations are Animatable tweens, which
 * follow Android's animator duration scale ("Remove animations" makes them instant), and the drag
 * itself is direct manipulation.
 */
@Composable
internal fun SwipeableArt(
    song: SongItem,
    state: PlaybackUiState,
    live: LivePosition,
    controller: PlaybackController,
    artScale: () -> Float,
    repeat: RepeatMode,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val gapPx = with(LocalDensity.current) { ArtGap.toPx() }
    val offset = remember { Animatable(0f) }
    var artWidth by remember { mutableIntStateOf(0) }
    // The song a swipe is moving to, from the end of its slide until the player shows it.
    var landing by remember { mutableStateOf<String?>(null) }
    val currentId = rememberUpdatedState(song.id)
    // Re-read as the position ticks, but changes (and recomposes) only at the 3 s restart mark. One
    // state object for the whole composition, so the running gesture always reads the latest.
    val stateNow = rememberUpdatedState(state)
    val repeatNow = rememberUpdatedState(repeat)
    val peek by remember(live) { derivedStateOf { artPeek(stateNow.value, live.ms, repeatNow.value) } }
    val distance = artWidth + gapPx
    // The landed song is drawn centred from its first frame, before the offset is reset.
    val shown = { if (landing != null && landing == currentId.value) 0f else offset.value }
    LaunchedEffect(song.id) {
        if (landing == song.id) {
            offset.snapTo(0f)
            landing = null
        } else if (landing == null) {
            // The song changed under a drag (it ended, or a button skipped).
            offset.snapTo(0f)
        }
    }
    val nextLabel = stringResource(Res.string.shell_next)
    val previousLabel = stringResource(Res.string.shell_previous)
    val actions = listOfNotNull(
        peek.next?.let { CustomAccessibilityAction(nextLabel) { controller.skipToNext(); true } },
        peek.previous?.let { CustomAccessibilityAction(previousLabel) { controller.skipToPrevious(); true } },
    )
    val art = Modifier.widthIn(max = 480.dp).aspectRatio(1f)
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .pointerInput(song.id, distance) {
                val minPx = SkipSwipe.toPx()
                val flingPx = ArtFling.toPx()
                val tracker = VelocityTracker()
                var armed = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        armed = false
                    },
                    onDragCancel = {
                        if (landing == null) scope.launch { offset.animateTo(0f, ShellMotion.spring()) }
                    },
                    onDragEnd = {
                        if (landing == null) {
                            val velocity = tracker.calculateVelocity().x
                            val from = currentId.value
                            // Decided after the drag's last moves have been applied.
                            scope.launch {
                                val outcome = artSwipeOutcome(offset.value, velocity, distance, minPx, flingPx, peek)
                                val target = when (outcome) {
                                    ArtSwipe.NEXT -> peek.next
                                    ArtSwipe.PREVIOUS -> peek.previous
                                    ArtSwipe.NONE -> null
                                }
                                if (target == null) {
                                    offset.animateTo(0f, ShellMotion.spring())
                                    return@launch
                                }
                                // A flick that never reached the threshold still ticks as it skips.
                                if (!armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                val forward = outcome == ArtSwipe.NEXT
                                if (target.id == from) {
                                    // Previous past 3 s (or a one-song repeat): the same song restarts.
                                    if (forward) controller.skipToNext() else controller.skipToPrevious()
                                    offset.animateTo(0f, ShellMotion.spring())
                                    return@launch
                                }
                                landing = target.id
                                offset.animateTo(if (forward) -distance else distance, tween(ShellMotion.EMPHASIZED_MS, easing = ShellMotion.Emphasized))
                                if (currentId.value != from) {
                                    // The song moved on during the slide: skipping now would skip two.
                                    landing = null
                                    offset.snapTo(0f)
                                    return@launch
                                }
                                // Only after the slide, so the cover never swaps mid-way.
                                if (forward) controller.skipToNext() else controller.skipToPrevious()
                                val now = withTimeoutOrNull(LANDING_WAIT_MS) { snapshotFlow { currentId.value }.first { it != from } }
                                when {
                                    // Refused (Device Connect took the skip, say): back to the middle.
                                    now == null -> {
                                        landing = null
                                        offset.animateTo(0f, ShellMotion.spring())
                                    }
                                    // Another song than the one shown came on: show it plainly.
                                    now != target.id && landing == target.id -> {
                                        landing = null
                                        offset.snapTo(0f)
                                    }
                                }
                            }
                        }
                    },
                ) { change, amount ->
                    if (landing == null) {
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        scope.launch {
                            offset.snapTo(artDrag(offset.value, amount, peek, distance))
                            val dx = offset.value
                            val crossing = abs(dx) >= ART_SWIPE_SHARE * distance && (if (dx < 0f) peek.next else peek.previous) != null
                            if (crossing && !armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            armed = crossing
                        }
                    }
                }
            }
            .semantics { customActions = actions },
        contentAlignment = Alignment.Center,
    ) {
        // The covers either side, hidden at rest (wide and landscape screens would show them).
        peek.previous?.let { s -> NeighbourArt(s, art, shape, { shown() }, -distance, artScale) }
        peek.next?.let { s -> NeighbourArt(s, art, shape, { shown() }, distance, artScale) }
        AnimatedContent(
            song to state.currentQueueIndex,
            modifier = Modifier.graphicsLayer { translationX = shown() },
            // Button skips slide in from their side (H-Motion 04); a swipe has already moved the cover.
            transitionSpec = {
                if (targetState.first.id == landing) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    skipTransition(targetState.second >= initialState.second)
                }
            },
            contentKey = { it.first.id },
            contentAlignment = Alignment.Center,
        ) { (s, _) ->
            ShellArt(
                s.displayThumbnailUrl,
                art.onSizeChanged { artWidth = it.width }.graphicsLayer {
                    val k = artScale()
                    scaleX = k
                    scaleY = k
                },
                shape = shape,
                sizePx = 720,
            )
        }
    }
}

/** A cover beside the current one, [at] px from it, following the drag ([shown]). */
@Composable
private fun NeighbourArt(song: SongItem, art: Modifier, shape: RoundedCornerShape, shown: () -> Float, at: Float, artScale: () -> Float) {
    ShellArt(
        song.displayThumbnailUrl,
        art.graphicsLayer {
            val x = shown()
            translationX = x + at
            alpha = if (x == 0f) 0f else 1f
            val k = artScale()
            scaleX = k
            scaleY = k
        },
        shape = shape,
        sizePx = 720,
    )
}
