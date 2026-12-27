package app.turtleplayer.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.currentCompositeKeyHashCode
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import app.turtleplayer.ui.generated.resources.shell_dismiss
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.utils.sizedArtworkUrl
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellShapes
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_more
import app.turtleplayer.ui.generated.resources.shell_play
import app.turtleplayer.ui.generated.resources.shell_sp_loading
import org.jetbrains.compose.resources.stringResource
import coil3.compose.AsyncImage
import com.metrolist.shared.ui.menu.onSecondaryClick
import com.metrolist.shared.ui.navigation.navigationPopupSource

/**
 * Press feedback shared by every tappable Shell element: scale to 0.96 over the tap duration, a hand
 * cursor on desktop, and a lime focus ring in [focusShape] for keyboard users (H-Search's focus
 * language). [onLongClick] opens the item menu on phones, so cards never need `combinedClickable`;
 * screen readers announce it as [onLongClickLabel], which callers whose long press does something
 * else override. Tabs and chips pass [selected] so screen readers announce which one is on. A
 * right-click runs [onRightClick] on desktop (usually the same item menu).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.shellPressable(
    onClick: () -> Unit,
    role: Role = Role.Button,
    label: String? = null,
    onLongClick: (() -> Unit)? = null,
    focusShape: Shape = RoundedCornerShape(8.dp),
    selected: Boolean? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = if (onLongClick != null) stringResource(Res.string.shell_more) else null,
    onRightClick: (() -> Unit)? = null,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed && !Shell.reducedMotion) 0.96f else 1f, ShellMotion.timed(ShellMotion.TAP_MS))
    // Across a room the mark has to carry further than it does at a desk, and show on lime too.
    val mark =
        when {
            !focused -> Modifier
            isTv() -> Modifier.tvFocusRing(focusShape, Shell.colors.accent, Shell.colors.ground)
            else -> Modifier.border(2.dp, Shell.colors.accent, focusShape)
        }
    val remembered = if (isTv()) Modifier.tvRemembered(currentCompositeKeyHashCode) else Modifier
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(mark)
        .then(remembered)
        .pointerHoverIcon(PointerIcon.Hand)
        .combinedClickable(
            interactionSource = interaction, indication = null, role = role, onClickLabel = onClickLabel,
            onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = onClick,
        )
        .onSecondaryClick(onRightClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)
}

private val LetterboxedVideoArt = Regex("""/(hq|sd)default(\.\w+)""")

/**
 * Candidate URLs for a piece of artwork, best first. YouTube's hqdefault and sddefault video stills
 * bake letterbox bars into the image, which show once cropped square; mqdefault is the bar-free frame.
 * With [sizePx], upstream's sizing asks for a larger image (maxres for videos), falling back if absent.
 */
internal fun artCandidates(url: String?, sizePx: Int?): List<String> {
    if (url == null) return emptyList()
    val barFree = if ("ytimg.com" in url) LetterboxedVideoArt.replace(url) { "/mqdefault${it.groupValues[2]}" } else url
    val sized = sizePx?.let { runCatching { sizedArtworkUrl(barFree, it) }.getOrNull() } ?: barFree
    return listOf(sized, barFree).distinct()
}

/** Artwork with a tonal placeholder while it loads. Pass [sizePx] for large art (Now Playing). */
@Composable
fun ShellArt(url: String?, modifier: Modifier = Modifier, shape: Shape = ShellShapes.Art, fallback: Color = Shell.colors.surface3, sizePx: Int? = null) {
    val candidates = remember(url, sizePx) { artCandidates(url, sizePx) }
    var attempt by remember(candidates) { mutableIntStateOf(0) }
    Box(modifier.clip(shape).background(fallback)) {
        candidates.getOrNull(attempt)?.let { src ->
            AsyncImage(
                model = src, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (attempt < candidates.lastIndex) attempt++ },
            )
        }
    }
}

/**
 * A 32 dp pill. Pass a Boolean [selected] for a tab or filter (announced as a tab, on or off) and null
 * for an action (announced as a button). [lit] draws it lime without claiming a selection. Phones get
 * a 48 dp target around the pill; desktop keeps its 32 dp layout.
 */
@Composable
fun ShellChip(label: String, selected: Boolean?, onClick: () -> Unit, modifier: Modifier = Modifier, lit: Boolean = selected == true) {
    val c = Shell.colors
    val bg by animateColorAsState(if (lit) c.accent else c.surface2, ShellMotion.emphasized())
    val fg by animateColorAsState(if (lit) c.onAccent else c.ink, ShellMotion.emphasized())
    Box(
        modifier.heightIn(min = if (ShellPlatform.desktop) 32.dp else 48.dp).clip(CircleShape)
            .shellPressable(onClick, if (selected == null) Role.Button else Role.Tab, selected = selected, focusShape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.heightIn(min = 32.dp).clip(CircleShape).background(bg).padding(horizontal = 14.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(label, style = Shell.type.label, color = fg)
        }
    }
}

/** Capitals for the mono index style, cased by [locale] so Turkish "i" becomes "İ", not "I". */
internal fun indexCase(text: String, locale: Locale): String = text.toUpperCase(locale)

/** Mono index label. [caps] off keeps the text's own casing, such as a song title inside it. */
@Composable
fun IndexLabel(text: String, modifier: Modifier = Modifier, color: Color = Shell.colors.index, caps: Boolean = true) {
    Text(if (caps) indexCase(text, LocalLocale.current) else text, style = Shell.type.index, color = color, modifier = modifier)
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier, actionLabel: String? = null) {
    val hasAction = action != null && onAction != null
    // With an action the end padding shrinks, so its text lines up with Search's See all.
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = if (hasAction) 8.dp else 16.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = Shell.type.sectionTitle, color = Shell.colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null && onAction != null) {
            // A 48 dp target, as Search's See all; [actionLabel] names the section it acts on.
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape)
                    .shellPressable(onAction, label = actionLabel, focusShape = CircleShape).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(action, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = Shell.colors.ink2)
            }
        }
    }
}

/**
 * Three bars bouncing out of phase: the "this is playing" mark. Still bars of three heights under reduced motion.
 * It is on screen for as long as music plays, so it moves [EQUALIZER_STEP_MS] apart instead of on every frame: a
 * phone or TV then redraws about 12 times a second, not 60 to 120. Every mark on screen steps in the same frame, and
 * the ones under an open player hold still.
 */
@Composable
fun Equalizer(color: Color = Shell.colors.accent, height: Dp = 14.dp, modifier: Modifier = Modifier) {
    val still = Shell.reducedMotion
    val step = remember { mutableIntStateOf(0) }
    val seen = shellVisible() && (LocalInPlayer.current || !ShellTv.playerOpen)
    if (!still && seen) {
        LaunchedEffect(Unit) {
            while (true) {
                // Waits here, not in the timer, while the app is in the background: no frames come then.
                val now = withFrameMillis { it }
                step.intValue = (now / EQUALIZER_STEP_MS % EQUALIZER_STEPS).toInt()
                delay(EQUALIZER_STEP_MS - now % EQUALIZER_STEP_MS)
            }
        }
    }
    Canvas(modifier.size(13.dp, height)) {
        val bar = 3.dp.toPx()
        for (i in 0 until 3) {
            val h = size.height * if (still) StillBars[i] else equalizerBar(i, step.intValue)
            drawRect(color, Offset(i * (bar + 2.dp.toPx()), size.height - h), Size(bar, h))
        }
    }
}

/** True inside the full player, where its own marks are the ones in view. */
internal val LocalInPlayer = androidx.compose.runtime.staticCompositionLocalOf { false }

/** How tall bar [bar] stands at [step], as a part of the whole: each swings at its own pace, and all meet again after [EQUALIZER_STEPS]. */
internal fun equalizerBar(bar: Int, step: Int): Float {
    val swings = EqualizerSwings[bar]
    val at = kotlin.math.sin(2.0 * kotlin.math.PI * (swings * step.toDouble() / EQUALIZER_STEPS + bar / 3.0))
    return (0.65 + 0.35 * at).toFloat()
}

private const val EQUALIZER_STEP_MS = 80L
internal const val EQUALIZER_STEPS = 60
private val EqualizerSwings = intArrayOf(5, 7, 6)

/** The Equalizer's bar heights when it stands still. */
private val StillBars = floatArrayOf(0.55f, 1f, 0.75f)

/** Hover state for desktop micro-interactions (always false on touch screens). */
@Composable
fun rememberHover(): Pair<MutableInteractionSource, Boolean> {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    return source to hovered
}

/** Spotify's hover play button: a lime circle that rises into place over artwork or a tile. */
@Composable
fun HoverPlayButton(visible: Boolean, size: Dp, onClick: () -> Unit, modifier: Modifier = Modifier, touchSize: Dp = size) {
    AnimatedVisibility(
        visible,
        enter = fadeIn(ShellMotion.emphasized()) + slideInVertically(ShellMotion.emphasized()) { it / 3 },
        exit = fadeOut(ShellMotion.exit()) + slideOutVertically(ShellMotion.exit()) { it / 3 },
        modifier = modifier,
    ) {
        if (touchSize > size) {
            // A small visible button inside a full touch target (48 dp on phones).
            Box(
                Modifier.size(touchSize).shellPressable(onClick, label = stringResource(Res.string.shell_play), focusShape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(size).shadow(10.dp, CircleShape).clip(CircleShape).background(Shell.colors.accent), contentAlignment = Alignment.Center) {
                    PlayGlyph(Shell.colors.onAccent, size * 0.45f)
                }
            }
        } else {
            Box(
                Modifier.size(size).shadow(10.dp, CircleShape).clip(CircleShape).background(Shell.colors.accent)
                    .shellPressable(onClick, label = stringResource(Res.string.shell_play)),
                contentAlignment = Alignment.Center,
            ) { PlayGlyph(Shell.colors.onAccent, size * 0.45f) }
        }
    }
}

/**
 * A row's "⋯" More button for desktop: a 48 dp target shown on hover or keyboard focus. It stays in
 * the layout at alpha 0 otherwise, so rows don't re-flow and Tab still reaches it. The menu it opens
 * anchors beside it.
 */
@Composable
fun HoverMoreButton(visible: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.size(48.dp).onFocusChanged { focused = it.hasFocus }
            .graphicsLayer { alpha = if (visible || focused) 1f else 0f }
            .navigationPopupSource(CircleShape)
            .shellPressable(onClick, label = label, focusShape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(Glyphs.More, Shell.colors.ink2, 18.dp)
    }
}

/**
 * Spotify-style shortcut tile: art on the left, bold name, equalizer when it is what's playing. On
 * hover it lightens and, when it can play directly, shows a play button.
 */
@Composable
fun ShortcutTile(
    title: String,
    art: @Composable (Modifier) -> Unit,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPlay: (() -> Unit)? = null,
    onHover: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val c = Shell.colors
    val (source, hovered) = rememberHover()
    androidx.compose.runtime.LaunchedEffect(hovered) { onHover(hovered) }
    val bg by animateColorAsState(if (hovered) c.surface3 else c.surface2, ShellMotion.emphasized())
    Row(
        modifier.height(56.dp).clip(ShellShapes.Tile).background(bg).hoverable(source).shellPressable(onClick, onLongClick = onLongClick, onRightClick = onLongClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art(Modifier.size(56.dp))
        Text(title, style = Shell.type.title.copy(fontSize = 14.sp), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        AnimatedVisibility(playing && !hovered, enter = fadeIn(ShellMotion.emphasized()), exit = fadeOut(ShellMotion.exit())) {
            Equalizer(modifier = Modifier.padding(end = 10.dp))
        }
        if (onPlay != null) HoverPlayButton(hovered, 32.dp, onPlay, Modifier.padding(end = 10.dp))
    }
}

/** Padding and hover panel around a desktop card (Spotify's lifted card); plain on phones. */
@Composable
fun Modifier.cardHover(hovered: Boolean): Modifier {
    if (!ShellPlatform.desktop) return this
    val bg by animateColorAsState(if (hovered) Shell.colors.surface2 else Color.Transparent, ShellMotion.emphasized())
    return this.clip(RoundedCornerShape(8.dp)).background(bg).padding(10.dp)
}

/**
 * Square mix card with the name set on the artwork and a "who's in it" line below. The card opens
 * the mix ([onOpen]); its own Play button plays it ([onPlay]). On desktop Play shows on hover or
 * while the card or the button has keyboard focus; touch screens never hover, so it always shows
 * there. Screen readers get Play as a custom action on the card.
 */
@Composable
fun MixCard(
    title: String,
    subtitle: String,
    artUrl: String?,
    tint: Color,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val (source, hovered) = rememberHover()
    // Focus within, not on: moving focus from the card onto its Play button must keep the button shown.
    var focusWithin by remember { mutableStateOf(false) }
    val desktop = ShellPlatform.desktop
    val playLabel = stringResource(Res.string.shell_play)
    Column(
        modifier.onFocusChanged { focusWithin = it.hasFocus }.hoverable(source).cardHover(hovered)
            .semantics { customActions = listOf(CustomAccessibilityAction(playLabel) { onPlay(); true }) }
            .shellPressable(onOpen, label = title, onLongClick = onLongClick, onRightClick = onLongClick).tvRingRoom(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(ShellShapes.Art).background(tint)) {
            if (artUrl != null) {
                AsyncImage(model = artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f })
            }
            // The title keeps clear of Play's circle (8 dp inset) at both sizes: on desktop too, where Play
            // shows only on hover, so hovering never hides the end of the name. Line height scales with the size.
            val headline = Shell.type.headline
            val style = headline.copy(fontSize = headline.fontSize * 0.68f, lineHeight = headline.lineHeight * 0.68f)
            val measurer = rememberTextMeasurer()
            BoxWithConstraints(Modifier.matchParentSize()) {
                val besidePlay = if (desktop) 56.dp else 52.dp
                val room = with(LocalDensity.current) { (maxWidth - 10.dp - besidePlay).toPx() }
                // A long word ("Rediscover") doesn't fit beside Play, at any text size: then the title goes above it, whole.
                val above = remember(title, style, room, measurer) { measurer.measure(title, style).multiParagraph.minIntrinsicWidth > room }
                FittedText(
                    title, style = style, color = Color.White, maxLines = if (above) 2 else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(start = 10.dp, top = 10.dp, bottom = if (above) besidePlay - 4.dp else 10.dp, end = if (above) 10.dp else besidePlay),
                )
            }
            // Phones: a 36 dp button in a 48 dp touch target, its circle where the 8 dp inset puts it.
            HoverPlayButton(
                !desktop || hovered || focusWithin, if (desktop) 44.dp else 36.dp, onPlay,
                Modifier.align(Alignment.BottomEnd).padding(if (desktop) 8.dp else 2.dp),
                touchSize = if (desktop) 44.dp else 48.dp,
            )
        }
        Text(subtitle, style = Shell.type.bodySmall, color = Shell.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Play/pause that morphs: the outgoing glyph rotates and shrinks away as the new one arrives.
 * While [busy] (loading, stalled, reconnecting, or a mix still starting) it shows only a spinning arc,
 * named [busyLabel] or Loading. A tap still runs [onClick]; upstream's toggle follows what the player
 * wants (Android's wantsPlayback, a cast receiver's state), which Shell can't see, so a busy button
 * shows neither Play nor Pause rather than one a tap might contradict.
 *
 * [reconnecting] is the exception: the player only reports it while it wants to play, so a tap always
 * pauses. That wait can last minutes, so the button says how to end it: a pause glyph inside the arc.
 */
@Composable
fun PlayPauseButton(
    playing: Boolean,
    onClick: () -> Unit,
    size: Dp,
    background: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    playLabel: String,
    pauseLabel: String,
    busy: Boolean = false,
    busyLabel: String? = null,
    reconnecting: Boolean = false,
) {
    val loadingLabel = stringResource(Res.string.shell_sp_loading)
    val label = when {
        reconnecting -> pauseLabel
        busy -> busyLabel ?: loadingLabel
        playing -> pauseLabel
        else -> playLabel
    }
    Box(
        modifier.size(size).clip(CircleShape).background(background).shellPressable(onClick, label = label, focusShape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Null while busy: no glyph under the spinner.
        Crossfade(if (reconnecting) true else playing.takeUnless { busy }, animationSpec = ShellMotion.emphasized()) { shown ->
            when (shown) {
                true -> PauseGlyph(contentColor, size * 0.42f)
                false -> PlayGlyph(contentColor, size * 0.42f)
                null -> Unit
            }
        }
        // Only a busy button runs the transition, so idle ones never animate.
        if (busy || reconnecting) {
            // Reduced motion keeps the ring as a still sign that something is loading; the label says what.
            val angle = if (Shell.reducedMotion) null else rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)))
            Canvas(Modifier.matchParentSize()) {
                val stroke = 2.dp.toPx()
                inset(2.dp.toPx() + stroke / 2) {
                    drawArc(
                        color = contentColor.copy(alpha = 0.9f), startAngle = angle?.value ?: -90f, sweepAngle = if (angle == null) 270f else 90f, useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

/** The Infinity Mix's cover: a 3×3 cube of the mix's artwork that springs in tile by tile. */
@Composable
fun InfinityCube(artUrls: List<String?>, playing: Boolean, modifier: Modifier = Modifier) {
    val fallbacks = listOf(0xFFC4577A, 0xFF3E6FD8, 0xFFE8B04B, 0xFF2E9E7A, 0xFFD4F55A, 0xFF8A4FD1, 0xFFD9704A, 0xFF2E7E9E, 0xFFF2F2F2).map { Color(it) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (row in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (col in 0 until 3) {
                    val i = row * 3 + col
                    val s by animateFloatAsState(if (playing) 1f else 0.88f, ShellMotion.spring(i * ShellMotion.STAGGER_MS))
                    ShellArt(artUrls.getOrNull(i), Modifier.weight(1f).aspectRatio(1f).scale(s), shape = RoundedCornerShape(0.dp), fallback = fallbacks[i])
                }
            }
        }
    }
}

/** Snackbar-style confirmation that springs up from the bottom; screen readers announce it politely. */
@Composable
fun ShellToast(message: String?, modifier: Modifier = Modifier) {
    // Keep the last text while the toast animates away, so it doesn't blank out mid-exit.
    val last = remember { arrayOf(message.orEmpty()) }
    if (message != null) last[0] = message
    val shown = message ?: last[0]
    // A polite live region that stays composed, so screen readers announce each toast as it appears.
    Box(modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        AnimatedVisibility(
            message != null,
            enter = slideInVertically(ShellMotion.spring()) { it * 2 } + fadeIn(ShellMotion.emphasized()),
            exit = slideOutVertically(ShellMotion.exit()) { it * 2 } + fadeOut(ShellMotion.exit()),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(10.dp)).background(Shell.colors.ink).padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Shell.colors.accent), contentAlignment = Alignment.Center) { CheckGlyph(Shell.colors.onAccent, 14.dp) }
                Spacer(Modifier.width(12.dp))
                Text(shown, style = Shell.type.label, color = Shell.colors.ground)
            }
        }
    }
}

/** One snackbar: a message and an optional action (Undo). [onDismiss] runs when it goes without its action. */
@Stable
class ShellSnack internal constructor(
    val message: String,
    val actionLabel: String?,
    internal val onAction: (() -> Unit)?,
    internal val onDismiss: (() -> Unit)?,
)

/**
 * App-wide snackbar with an action (Spotify's "Removed from queue · Undo"). Any surface can [show]
 * one; the most recently composed [ShellSnackbarHost] draws it, so it outlives the sheet or panel
 * that asked. A new snackbar replaces the old one, which counts as dismissed.
 */
object ShellSnackbar {
    var current by mutableStateOf<ShellSnack?>(null)
        private set

    internal val hosts = mutableStateListOf<Any>()

    fun show(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null, onDismiss: (() -> Unit)? = null) {
        dismiss()
        current = ShellSnack(message, actionLabel.takeIf { onAction != null }, onAction, onDismiss)
    }

    /** Shows [message] when a [ShellSnackbarHost] is on screen to draw it; false (and nothing shown) otherwise. */
    fun showIfHosted(message: String): Boolean = hosts.isNotEmpty().also { if (it) show(message) }

    /** Ends the snackbar showing (if [snack] is given, only when it is still that one) without its action. */
    fun dismiss(snack: ShellSnack? = null) {
        val shown = current ?: return
        if (snack != null && snack !== shown) return
        current = null
        shown.onDismiss?.invoke()
    }

    internal fun act(snack: ShellSnack) {
        if (current !== snack) return
        current = null
        snack.onAction?.invoke()
    }
}

private const val SNACK_MS = 4_000L
private const val SNACK_ACTION_MS = 7_000L

/**
 * Draws [ShellSnackbar] here when this is the newest host on screen. Times out after a few seconds,
 * longer with an action and as long as the platform asks when a screen reader is on; the text is a
 * polite live region, so it is announced without interrupting.
 */
@Composable
fun ShellSnackbarHost(modifier: Modifier = Modifier) {
    val token = remember { Any() }
    DisposableEffect(token) {
        ShellSnackbar.hosts.add(token)
        onDispose { ShellSnackbar.hosts.remove(token) }
    }
    val active = ShellSnackbar.hosts.lastOrNull() === token
    val snack = ShellSnackbar.current.takeIf { active }
    val a11y = LocalAccessibilityManager.current
    val (hover, hovered) = rememberHover()
    LaunchedEffect(snack, hovered) {
        if (snack == null || hovered) return@LaunchedEffect
        val base = if (snack.actionLabel != null) SNACK_ACTION_MS else SNACK_MS
        val timeout = a11y?.calculateRecommendedTimeoutMillis(base, containsIcons = false, containsText = true, containsControls = snack.actionLabel != null) ?: base
        if (timeout == Long.MAX_VALUE) return@LaunchedEffect
        delay(timeout)
        ShellSnackbar.dismiss(snack)
    }
    val last = remember { arrayOf<ShellSnack?>(null) }
    if (snack != null) last[0] = snack
    val shown = snack ?: last[0]
    AnimatedVisibility(
        snack != null,
        enter = slideInVertically(ShellMotion.spring()) { it * 2 } + fadeIn(ShellMotion.emphasized()),
        exit = slideOutVertically(ShellMotion.exit()) { it * 2 } + fadeOut(ShellMotion.exit()),
        modifier = modifier,
    ) {
        if (shown == null) return@AnimatedVisibility
        val c = Shell.colors
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp).shadow(8.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(c.ink)
                .hoverable(hover).padding(start = 14.dp, end = 6.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                shown.message, style = Shell.type.label, color = c.ground, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            val action = shown.actionLabel
            if (action != null) {
                Text(
                    action, style = Shell.type.label.copy(fontWeight = FontWeight.Bold), color = c.onAccent,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(c.accent)
                        .shellPressable({ ShellSnackbar.act(shown) }, focusShape = CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            Box(
                Modifier.size(40.dp).shellPressable({ ShellSnackbar.dismiss(shown) }, label = stringResource(Res.string.shell_dismiss), focusShape = CircleShape),
                contentAlignment = Alignment.Center,
            ) { Glyph(Glyphs.Close, c.ground.copy(alpha = 0.7f), 12.dp) }
        }
    }
}
