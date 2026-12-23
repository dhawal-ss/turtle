package app.turtleplayer.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.modifier.ModifierLocalModifierNode
import androidx.compose.ui.modifier.modifierLocalMapOf
import androidx.compose.ui.modifier.modifierLocalOf
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.ui.LocalIsTv
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Television: a remote and a couch instead of fingers. The rail stays on every page and carries what
 * is playing, so there is no mini player to step over; every layer takes focus when it shows.
 */
internal object ShellTv {
    /** Opens Now Playing. Upstream hands it to the mini player, which the TV rail stands in for. */
    var openPlayer: (() -> Unit)? by mutableStateOf(null)

    /** True while Now Playing covers the screen, on phones too: the rail takes focus back when it closes, and marks under it hold still. */
    var playerOpen by mutableStateOf(false)

    /** Room kept clear at the screen's left edge, for sets that still crop the picture. */
    val EdgeH = 20.dp

    /** The rail's own focus group: Left from a page lands here, on the item it was last on. */
    val rail = FocusRequester()

    /** The themes button in Home's top bar: Up from the top of Home lands here, and Right goes on to History and the account. */
    val topBar = FocusRequester()

    /** True while Shell shows its TV layout; [isTv] for code that is not composable. Compose state. */
    var active by mutableStateOf(false)

    /** How many layers ([tvLayer]: a sheet, the queue) are showing over the page right now. */
    var layers by mutableStateOf(0)

    /** True when the player opened by itself from a page (a song was picked), so closing it goes back there. */
    var playerFromPage = false

    private var okAt: TimeMark? = null

    /** Notes an OK press in a page or a layer, so a song that starts right after it can open the player. */
    fun pressed() { okAt = TimeSource.Monotonic.markNow() }

    /** True for a moment after an OK press: long enough for the song it picked to become the one playing. */
    fun pressedJustNow(): Boolean = okAt?.let { it.elapsedNow() < PRESS_WINDOW } ?: false

    private val PRESS_WINDOW = 2500.milliseconds

    /** True while the rail is on screen, so [rail] has something to give focus to. */
    var railShown by mutableStateOf(false)

    private val pages = mutableStateListOf<TvPage>()

    /** The page on screen (the newest, while one slides over another); null on a page that is not Shell's. */
    val page: TvPage? get() = pages.lastOrNull()

    fun attach(page: TvPage) { pages += page }

    fun detach(page: TvPage) { pages -= page }

    /** How many Shell pages are on screen: two while one shows inside another (a mix inside Home). */
    val pageCount: Int get() = pages.size

    /** True while focus is inside any Shell page on screen. */
    fun pagesHeld(): Boolean = pages.any { it.held }

    /**
     * "TV layout" in Settings: the TV's layout on a device that does not say it is one (a box, a
     * projector, an emulator). Saved in our database; a real TV never needs it. Compose state.
     */
    var forced by mutableStateOf(false)
        private set

    private val scope = MainScope()

    /** Reads the saved choice; called once at startup. */
    fun restore() {
        scope.launch { if (runCatching { TurtleBridge.uiPref(PREF_KEY) }.getOrNull() == ON) forced = true }
    }

    fun choose(on: Boolean) {
        forced = on
        scope.launch { runCatching { TurtleBridge.setUiPref(PREF_KEY, if (on) ON else OFF) } }
    }

    private const val PREF_KEY = "tv_layout"
    private const val ON = "on"
    private const val OFF = "off"
}

/** True where Shell shows its TV layout: a television (upstream's [LocalIsTv]), or [ShellTv.forced]. Never desktop. */
@Composable
@ReadOnlyComposable
internal fun isTv(): Boolean = !ShellPlatform.desktop && (LocalIsTv.current || ShellTv.forced)

/**
 * Takes focus when it shows on a TV, and again whenever [key] changes while [enabled], so the remote
 * always has somewhere to start. A few frames are tried: a layer that slides in attaches late.
 * With [once] it asks a single time for the page's life, so a list header that scrolls away and back
 * does not pull focus up from the rows.
 */
@Composable
internal fun Modifier.tvStartFocus(key: Any? = Unit, enabled: Boolean = true, once: Boolean = false): Modifier {
    if (!isTv()) return this
    val requester = remember { FocusRequester() }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(key, enabled) {
        if (!enabled || (once && asked)) return@LaunchedEffect
        repeat(START_TRIES) {
            withFrameNanos { }
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                asked = true
                return@LaunchedEffect
            }
        }
    }
    return focusRequester(requester)
}

/**
 * The control a TV page should come back to: set when a tile opens something that replaces the page,
 * and taken (once) by that tile when the page shows again, so Back lands where you were and not on
 * the page's first control.
 */
internal class TvReturn {
    var id by mutableStateOf<String?>(null)
}

/** Takes focus once when this control is the one [back] names; see [TvReturn]. */
@Composable
internal fun Modifier.tvReturnFocus(back: TvReturn, id: String): Modifier {
    if (!isTv() || back.id != id) return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(RETURN_TRIES) {
            withFrameNanos { }
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                back.id = null
                return@LaunchedEffect
            }
        }
        back.id = null
    }
    return focusRequester(requester)
}

/**
 * One Shell page on a TV: where focus goes to enter it, whether focus is inside it now, and the
 * control focus was last on. [memory] keeps that control's id, so a page that is taken away and
 * built again (Back from an album) still knows it.
 */
internal class TvPage(private val memory: LongArray = LongArray(1)) {
    val focus = FocusRequester()
    var held = false
    private var last: TvControl? = null

    fun focused(control: TvControl) {
        last = control
        memory[0] = control.id
    }

    fun shown(control: TvControl) {
        if (last == null && memory[0] != 0L && memory[0] == control.id) last = control
    }

    fun gone(control: TvControl) {
        if (last === control) last = null
    }

    /**
     * Gives the page focus: on the control it was last on if that still shows, else where a page
     * starts. With [plain] it skips the remembered control, for a caller whose asks for it did not hold.
     */
    fun enter(plain: Boolean = false): Boolean = (!plain && enterLast()) || runCatching { focus.requestFocus() }.getOrDefault(false)

    private var entering = false

    /**
     * Puts focus on the control it was last on, if that still shows. Also what the page's own group
     * does whenever focus comes in from outside it (the rail, Explore opening over it), and asking a
     * control for focus enters the group again, hence the guard.
     */
    fun enterLast(): Boolean {
        if (entering) return false
        val control = last ?: return false
        entering = true
        try {
            return runCatching { control.take() }.getOrDefault(false)
        } finally {
            entering = false
        }
    }

    /** True while the control focus was last on is still showing. */
    val remembers: Boolean get() = last != null
}

/** A control a [TvPage] can come back to; [id] is the same each time the page is built. */
internal interface TvControl {
    val id: Long

    fun take(): Boolean
}

/** The TV page a control sits in; null outside one, and in a layer over one. */
private val TvPageLocal = modifierLocalOf<TvPage?> { null }

private data class TvPageElement(val page: TvPage?) : ModifierNodeElement<TvPageNode>() {
    override fun create() = TvPageNode(page)

    override fun update(node: TvPageNode) = node.provide(TvPageLocal, page)
}

private class TvPageNode(page: TvPage?) : Modifier.Node(), ModifierLocalModifierNode {
    override val providedValues = modifierLocalMapOf(TvPageLocal to page)
}

/**
 * Tells the TV page it sits in when this control takes focus, so the page can hand focus back to it:
 * after the player or a sheet closes, and after Back from a page it opened. Goes before the
 * control's own focus target. [id] comes from where the control is in the page, not from its content.
 */
internal fun Modifier.tvRemembered(id: Long): Modifier = this then TvControlElement(id)

private data class TvControlElement(val id: Long) : ModifierNodeElement<TvControlNode>() {
    override fun create() = TvControlNode(id)

    override fun update(node: TvControlNode) = node.rename(id)
}

private class TvControlNode(override var id: Long) :
    Modifier.Node(), TvControl, ModifierLocalModifierNode, FocusEventModifierNode, FocusRequesterModifierNode {
    private var page: TvPage? = null

    override fun onAttach() {
        page = runCatching { TvPageLocal.current }.getOrNull()
        page?.shown(this)
    }

    override fun onDetach() {
        page?.gone(this)
        page = null
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused) page?.focused(this)
    }

    fun rename(to: Long) {
        if (to == id) return
        page?.gone(this)
        id = to
        page?.shown(this)
    }

    override fun take(): Boolean = requestFocus()
}

/**
 * A page's root on a TV. Focus enters it from the rail (Right) and comes back to the control it was
 * last on; Left at the page's edge goes to the rail; Up, Down and Right stop at the edge instead of
 * wandering to whatever else is on screen. Right to left the rail is on the right, and Left and Right swap. With [topBar] (Home), Up at the top goes to the top bar's
 * themes button instead. The page remembers its controls itself ([TvPage], [tvRemembered]). [kept]
 * is a page held outside the composition (Explore's), for a host that drops its saved state when hidden.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.tvPage(topBar: Boolean = false, kept: TvPage? = null): Modifier {
    if (!isTv()) return this
    val memory = rememberSaveable { LongArray(1) }
    val page = kept ?: remember { TvPage(memory) }
    DisposableEffect(page) {
        ShellTv.attach(page)
        onDispose { ShellTv.detach(page) }
    }
    val toRail = towardsRail(LocalLayoutDirection.current)
    return tvOkWatch().focusRequester(page.focus)
        .onFocusChanged { page.held = it.hasFocus }
        .focusProperties {
            // Asking for focus inside the callback sends it there instead of to the page's first
            // control. Compose's own focusRestorer cannot do this job: what it remembers is the list
            // the control sat in, so it hands focus to that list's first item every time.
            onEnter = { page.enterLast() }
            onExit = {
                when (requestedFocusDirection) {
                    toRail -> if (ShellTv.railShown) runCatching { ShellTv.rail.requestFocus() }
                    // Only to the themes button, which Shell holds a handle to. Left to find its own
                    // way, Up lands on whatever is nearest above, which can be a control out of view.
                    FocusDirection.Up ->
                        if (!topBar || !runCatching { ShellTv.topBar.requestFocus() }.getOrDefault(false)) cancelFocusChange()
                    FocusDirection.Down, FocusDirection.Left, FocusDirection.Right -> cancelFocusChange()
                    else -> Unit
                }
            }
        }
        .focusGroup()
        .then(TvPageElement(page))
}

/**
 * The rail's column on a TV: it remembers the item focus left from and starts on [start], and only
 * Right (Left when mirrored) leaves it. Two groups, as in [tvPage]: the outer holds the edges, the inner remembers.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.tvRail(start: FocusRequester, direction: LayoutDirection = LayoutDirection.Ltr): Modifier =
    focusRequester(ShellTv.rail)
        .focusProperties {
            onExit = {
                when (requestedFocusDirection) {
                    FocusDirection.Up, FocusDirection.Down, towardsRail(direction) -> cancelFocusChange()
                    else -> Unit
                }
            }
        }
        .focusGroup()
        .focusRestorer(start)
        .focusGroup()

/** The arrow that points from the page to the rail. */
private fun towardsRail(direction: LayoutDirection): FocusDirection = if (direction == LayoutDirection.Rtl) FocusDirection.Right else FocusDirection.Left

/** Tells [ShellTv] about each OK press under it; never consumes the key. */
private fun Modifier.tvOkWatch(): Modifier = onPreviewKeyEvent {
    if (it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter) ShellTv.pressed()
    false
}

/**
 * How a list follows focus on a TV. Android TV's own rule moves every focused control to a point 30%
 * down the list, which pushes a page's header under the top bar the moment its Play button takes
 * focus. This one leaves a control alone while it is in view with [margin] to spare, and otherwise
 * scrolls only as far as that takes, so the next row is always showing.
 */
internal class TvBringIntoView(private val margin: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val room = margin.coerceAtMost(((containerSize - size) / 2).coerceAtLeast(0f))
        val lead = offset - room
        val trail = offset + size + room
        return when {
            lead >= 0 && trail <= containerSize -> 0f
            lead < 0 && trail > containerSize -> 0f
            lead < 0 -> lead
            else -> trail - containerSize
        }
    }
}

/** A rail item on a TV: Right (Left when mirrored) goes into the page on screen, to where focus last was in it. */
internal fun Modifier.tvRailItem(): Modifier = focusProperties { end = ShellTv.page?.focus ?: FocusRequester.Default }

/**
 * A layer over the page (the player, a sheet, the queue): on a TV the arrow keys stay inside it while
 * it shows. With [takeFocus] it also takes focus as it opens, at its top-left control; pass false
 * when a control inside asks for it with [tvStartFocus].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.tvLayer(takeFocus: Boolean = true): Modifier {
    if (!isTv()) return this
    DisposableEffect(Unit) {
        ShellTv.layers++
        onDispose { ShellTv.layers-- }
    }
    // Its controls are not the page's: the page comes back to the control that opened the layer.
    val held = Modifier.tvOkWatch().focusProperties { onExit = { cancelFocusChange() } }.focusGroup().then(TvPageElement(null))
    return if (takeFocus) tvStartFocus().then(held) else then(held)
}

/**
 * Room inside a card for the TV's focus ring, which otherwise runs through the first letters of the
 * caption under the cover. Goes after the card's pressable. Nothing off a TV.
 */
@Composable
internal fun Modifier.tvRingRoom(): Modifier = if (isTv()) padding(6.dp) else this

/**
 * The TV's focus mark: a lime ring with a dark one just inside it. Lime alone vanishes on a lime
 * button (Play, the selected rail item); the dark ring shows there, and the lime one everywhere else.
 */
internal fun Modifier.tvFocusRing(shape: Shape, outer: Color, inner: Color): Modifier =
    drawWithContent {
        drawContent()
        val wide = 3.dp.toPx()
        val thin = 2.dp.toPx()
        ring(shape, inset = wide / 2, width = wide, color = outer)
        ring(shape, inset = wide + thin / 2, width = thin, color = inner)
    }

private fun ContentDrawScope.ring(shape: Shape, inset: Float, width: Float, color: Color) {
    val inside = Size(size.width - 2 * inset, size.height - 2 * inset)
    if (inside.width <= 0f || inside.height <= 0f) return
    val outline = shape.createOutline(inside, layoutDirection, this)
    translate(inset, inset) { drawOutline(outline, color, style = Stroke(width)) }
}

private const val START_TRIES = 90
private const val RETURN_TRIES = 30
