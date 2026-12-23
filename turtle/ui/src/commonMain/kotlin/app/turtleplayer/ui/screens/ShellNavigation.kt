package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.FittedText
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.components.TvPage
import kotlinx.coroutines.Job
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.ui.components.tvRail
import app.turtleplayer.ui.components.tvRailItem
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.turtleplayer.ui.generated.resources.shell_open_player
import app.turtleplayer.ui.generated.resources.shell_tv_playing
import kotlinx.coroutines.delay
import com.metrolist.shared.generated.resources.Res as SharedRes
import com.metrolist.shared.generated.resources.action_login
import com.metrolist.shared.generated.resources.settings
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.model.displayThumbnailUrl
import app.turtleplayer.ui.components.ShellSnackbarHost
import app.turtleplayer.ui.theme.FollowSystemMotion
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.turtle.NavigationSlot
import com.metrolist.shared.turtle.NavigationSlotItem
import com.metrolist.shared.turtle.TurtleUiSlots
import androidx.compose.runtime.rememberCoroutineScope
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_explore
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Our glyph for well-known destinations; upstream's own icon for everything else. */
private fun glyphFor(item: NavigationSlotItem, selected: Boolean): ImageVector {
    val key = item.key.substringAfterLast('.').lowercase()
    return when {
        key.startsWith("home") -> if (selected) Glyphs.HomeFilled else Glyphs.Home
        key.startsWith("search") -> Glyphs.Search
        key.startsWith("library") -> Glyphs.Library
        key.startsWith("explore") -> Glyphs.Explore
        else -> item.icon
    }
}

/**
 * Shell's top-level navigation: a Spotify-style tab bar on phones, a calm rail on desktop and
 * tablets. Upstream's header and footer (desktop sidebar extras) are kept in the rail.
 *
 * Desktop always gets Shell's three-panel layout: upstream's "Force bottom navigation bar" applies to
 * phones and tablets only, since on desktop it would swap the layout for phone tabs.
 */
@Composable
fun ShellNavigation(slot: NavigationSlot) = ShellTheme {
    // Composed for the app's whole life on every platform: the one reader of the OS reduce-motion setting.
    FollowSystemMotion()
    // The TV layout is the rail, whatever shape of screen upstream thinks it has.
    if (slot.bottomBar && !ShellPlatform.desktop && !isTv()) BottomTabs(slot) else Rail(slot)
}

@Composable
private fun BottomTabs(slot: NavigationSlot) {
    val c = Shell.colors
    // Always composed on phones, so Infinity opens from any page.
    InfinitySheetHost()
    val density = LocalDensity.current
    LaunchedEffect(slot.navigationVisible) { if (!slot.navigationVisible) slot.onOccupiedHeightChanged(0.dp) }
    var barHeight by remember { mutableStateOf<Dp>(0.dp) }
    // Browse: a stable tab whose page sits over the tab content, anchored to the route history.
    val position = rememberNavPosition()
    val browseSelected = ShellBrowse.nav.selected(position.top, position.stack)
    val browseLabel = stringResource(Res.string.shell_explore)
    val openBrowse = rememberBrowseTab(position)
    val browseCovers = ShellBrowse.nav.visible(position.top, position.stack)
    // The player's "Playing from" opens a mix's page, which sits on the Home tab.
    val nowSlot by rememberUpdatedState(slot)
    val nowPosition by rememberUpdatedState(position)
    DisposableEffect(Unit) {
        ShellMixDetails.showHome = { showHomeTab(nowSlot, nowPosition) }
        onDispose { ShellMixDetails.showHome = null }
    }
    val browseFocus = rememberOverlayFocus(browseCovers)
    val bar: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedVisibility(
            slot.navigationVisible,
            enter = slideInVertically(ShellMotion.emphasized()) { it } + fadeIn(ShellMotion.emphasized()),
            exit = slideOutVertically(ShellMotion.exit()) { it } + fadeOut(ShellMotion.exit()),
            modifier = modifier,
        ) {
            // Report the full height, system navigation bar included, so the mini player sits above the tabs.
            Row(
                Modifier.fillMaxWidth().onSizeChanged { with(density) { barHeight = it.height.toDp(); slot.onOccupiedHeightChanged(barHeight) } }
                    // Content fades out behind the mini player above the tabs, as in Spotify.
                    .drawBehind {
                        val fade = 88.dp.toPx()
                        drawRect(
                            Brush.verticalGradient(0f to Color.Transparent, 0.6f to c.ground.copy(alpha = 0.9f), 1f to c.ground.copy(alpha = 0.96f), startY = -fade, endY = 0f),
                            topLeft = Offset(0f, -fade), size = Size(size.width, fade),
                        )
                    }
                    .background(c.ground.copy(alpha = 0.96f)).windowInsetsPadding(WindowInsets.navigationBars).height(68.dp),
            ) {
                slot.items.forEachIndexed { i, item ->
                    // While Browse (or a page opened from it) shows, its tab is the selected one.
                    val selected = !browseSelected && i == slot.selectedIndex
                    BottomTab(glyphFor(item, selected), item.label, selected, Modifier.weight(1f).fillMaxHeight().then(slot.itemModifier(i))) {
                        leaveBrowseOrSelect(slot, i, browseSelected)
                    }
                }
                // Turtle's Browse tab, after upstream's: never passed to upstream's itemModifier or onSelect.
                BottomTab(Glyphs.Explore, browseLabel, browseSelected, Modifier.weight(1f).fillMaxHeight(), onClick = openBrowse)
            }
        }
    }
    // Snackbars sit above the mini player and the tabs (or the gesture area where the tabs are hidden).
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val mini = if (rememberHasSong()) MiniPlayerClearance else 0.dp
    if (slot.floating) {
        Box(slot.modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hiddenUnderBrowse(browseCovers, browseFocus)) { SlotContent(slot) }
            BrowseOverlay(position, bottom = (if (slot.navigationVisible) barHeight else navInset) + mini, focus = browseFocus)
            HiddenBarScrim(slot, Modifier.align(Alignment.BottomCenter))
            bar(Modifier.align(Alignment.BottomCenter))
            ShellSnackbarHost(Modifier.align(Alignment.BottomCenter).padding(bottom = (if (slot.navigationVisible) barHeight else navInset) + mini))
        }
    } else {
        Column(slot.modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                Box(Modifier.fillMaxSize().hiddenUnderBrowse(browseCovers, browseFocus)) { SlotContent(slot) }
                BrowseOverlay(position, bottom = (if (slot.navigationVisible) 0.dp else navInset) + mini, focus = browseFocus)
                HiddenBarScrim(slot, Modifier.align(Alignment.BottomCenter))
                ShellSnackbarHost(Modifier.align(Alignment.BottomCenter).padding(bottom = (if (slot.navigationVisible) 0.dp else navInset) + mini))
            }
            bar(Modifier)
        }
    }
}

/** One phone tab: glyph over label, with a soft pill behind the selected glyph. */
@Composable
private fun BottomTab(
    glyph: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = Shell.colors
    val tint by animateColorAsState(if (selected) c.ink else c.ink2, ShellMotion.emphasized())
    val pop by animateFloatAsState(if (selected) 1f else 0.94f, ShellMotion.spring())
    // A soft pill grows behind the selected glyph (H-Motion 07); lime stays for "yours / now".
    val pill by animateFloatAsState(if (selected) 1f else 0f, ShellMotion.emphasized())
    Column(
        modifier.shellPressable(onClick, Role.Tab, label, selected = selected),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(56.dp, 32.dp).graphicsLayer { scaleX = 0.6f + 0.4f * pill; alpha = pill }.clip(CircleShape).background(c.surface3))
            Glyph(glyph, tint, 24.dp, Modifier.scale(pop))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label, style = navLabelStyle(selected),
            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * An upstream tab tapped: Browse closes first. While Browse (or a page opened from it) shows, tapping
 * the tab under it returns to that tab without Shell's reselect signal (upstream's own onSelect still
 * scrolls Home and Library to the top when they are already the top route); any other tab switches.
 */
private fun leaveBrowseOrSelect(
    slot: NavigationSlot,
    index: Int,
    browseSelected: Boolean,
) {
    if (!browseSelected) return selectTab(slot, index)
    ShellBrowse.nav.close()
    ShellMixDetails.close()
    slot.onSelect(index)
}

/**
 * Shows the Home tab as tapping it would, leaving Browse first, but never as a reselect: Home closes
 * an open mix on reselect, and this is how a mix's page is reached. The key is matched as
 * [ShellReselect] normalises it.
 */
private fun showHomeTab(slot: NavigationSlot, position: NavPosition) {
    val home = slot.items.indexOfFirst { it.key.substringAfterLast('.').lowercase().startsWith("home") }
    if (home < 0) return
    if (ShellBrowse.nav.selected(position.top, position.stack)) {
        ShellBrowse.nav.close()
        slot.onSelect(home)
    } else if (home != slot.selectedIndex) {
        slot.onSelect(home)
    }
}

/**
 * The Browse tab: opens Browse over the current page, or, when it already shows, leaves a category or
 * a See all page for Browse's main page, then scrolls that to the top.
 */
@Composable
private fun rememberBrowseTab(position: NavPosition): () -> Unit {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(position)
    return remember {
        {
            val p = now
            val entry = ShellBrowse.nav.entry
            if (entry != null && ShellBrowse.nav.visible(p.top, p.stack)) {
                when {
                    entry.categories.isNotEmpty() -> entry.closeCategories()
                    entry.seeAll != null -> entry.closeSeeAll()
                    else -> scope.launch { entry.list.animateScrollToItem(0) }
                }
            } else {
                ShellBrowse.nav.open(p.top, p.stack)
            }
        }
    }
}

/** Room the mini player takes above the tabs, so a snackbar never covers it. */
private val MiniPlayerClearance = 72.dp

@Composable
private fun rememberHasSong(): Boolean {
    val controller = com.metrolist.shared.ui.playback.LocalPlaybackController.current
    val list by controller.listState.collectAsState(null)
    return list?.currentSongId != null
}

/** Selects a tab; tapping the tab already showing also asks its page to scroll back to the top. */
private fun selectTab(slot: NavigationSlot, index: Int) {
    // Switching tabs leaves an open mix (ShellMixDetails) closed, so Home comes back as Home.
    if (index == slot.selectedIndex) slot.items.getOrNull(index)?.let { ShellReselect.fire(it.key) } else ShellMixDetails.close()
    slot.onSelect(index)
}

/**
 * "Tab tapped again". Upstream scrolls Home and Library to the top on Android itself; pages that own
 * their scroll elsewhere (Search, desktop Home) listen with [OnTabReselected].
 */
internal object ShellReselect {
    class Event(val seq: Long, val key: String)

    var event by mutableStateOf(Event(0L, ""))
        private set

    fun fire(key: String) {
        event = Event(event.seq + 1, key.substringAfterLast('.').lowercase())
    }
}

/** Runs [onReselect] when the tab whose key starts with [keyPrefix] is tapped again while showing. */
@Composable
internal fun OnTabReselected(keyPrefix: String, onReselect: suspend () -> Unit) {
    var seen by rememberSaveable { mutableLongStateOf(ShellReselect.event.seq) }
    val event = ShellReselect.event
    val action by rememberUpdatedState(onReselect)
    LaunchedEffect(event) {
        if (event.seq <= seen) return@LaunchedEffect
        seen = event.seq
        if (event.key.startsWith(keyPrefix)) action()
    }
}

@Composable
private fun Rail(slot: NavigationSlot) {
    TurtleUiSlots.desktopLibrary?.let { return ShellDesktopLayout(slot, it) }
    val c = Shell.colors
    // Tablets get the phone's Browse destination as a rail item.
    val position = rememberNavPosition()
    val browseSelected = ShellBrowse.nav.selected(position.top, position.stack)
    val browseLabel = stringResource(Res.string.shell_explore)
    val openBrowse = rememberBrowseTab(position)
    // A TV has no mini player (the rail carries what is playing), so nothing needs clearing.
    val tv = isTv()
    val mini = if (!tv && rememberHasSong()) MiniPlayerClearance else 0.dp
    val browseCovers = ShellBrowse.nav.visible(position.top, position.stack)
    val browseFocus = rememberOverlayFocus(browseCovers)
    val tvFocus = if (tv) rememberTvRailFocus(position, browseCovers, browseFocus) else null
    // Settings and signing in have their own entries at the rail's foot, so no tab is selected on them.
    val tvElsewhere = tv && (ShellTvSignIn.open || position.stack.lastOrNull().let { it is Screen.Settings || it is Screen.SettingsPage || it is Screen.Login })
    if (tv) {
        DisposableEffect(Unit) {
            ShellTv.railShown = true
            onDispose { ShellTv.railShown = false }
        }
    }
    Row(slot.modifier.fillMaxSize()) {
        // The remote has no other way home from a detail page, so a TV keeps the rail on every page.
        if (slot.navigationVisible || tv) {
            Column(
                Modifier.width(if (tv) 92.dp + ShellTv.EdgeH else 92.dp).fillMaxHeight().background(c.ground)
                    .padding(start = if (tv) ShellTv.EdgeH else 0.dp, top = 12.dp, bottom = 12.dp)
                    .then(tvFocus?.rail ?: Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                slot.header()
                Spacer(Modifier.height(8.dp))
                if (tvFocus != null) TvPlayingItem(tvFocus.playing, tvFocus.item)
                // A TV's rail is Home, Search, Library and Explore, whatever tabs upstream's wide layout lists (History, Statistics, Settings).
                val tabs = remember(slot.items, tv) { if (tv) tvTabs(slot.items) else slot.items.indices.toList() }
                tabs.forEach { i ->
                    val item = slot.items[i]
                    val selected = !browseSelected && !tvElsewhere && i == slot.selectedIndex
                    // Upstream's own modifier takes a hidden rail's items out of focus; a TV's rail never hides.
                    val focus = when {
                        tvFocus == null -> slot.itemModifier(i)
                        selected -> tvFocus.item.focusRequester(tvFocus.selected)
                        else -> tvFocus.item
                    }
                    RailItem(glyphFor(item, selected), item.label, selected, focus) {
                        ShellTvSignIn.open = false
                        leaveBrowseOrSelect(slot, i, browseSelected)
                    }
                }
                // Explore is where a TV browses everything: genres, moods, charts and new releases.
                val exploreFocus = when {
                    tvFocus == null -> Modifier
                    browseSelected -> tvFocus.item.focusRequester(tvFocus.selected)
                    else -> tvFocus.item
                }
                RailItem(Glyphs.Explore, browseLabel, browseSelected && !tvElsewhere, exploreFocus) {
                    ShellTvSignIn.open = false
                    openBrowse()
                }
                Spacer(Modifier.weight(1f))
                slot.footer?.invoke()
                if (tvFocus != null) TvRailFooter(position, tvFocus.item)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().then(tvFocus?.content ?: Modifier)) {
            Box(Modifier.fillMaxSize().hiddenUnderBrowse(browseCovers, browseFocus)) { SlotContent(slot) }
            BrowseOverlay(position, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + mini, focus = browseFocus)
            if (tvFocus != null) {
                val navigator = com.metrolist.shared.ui.navigation.LocalNavigator.current
                TvSignInLayer(onRemote = { navigator.navigate(Screen.Login) }, onSignedIn = tvFocus.intoPage)
            }
            ShellSnackbarHost(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + mini),
            )
        }
    }
}

/**
 * The Shell page the remote is on: the sign-in page while it covers the others, else Explore while
 * it covers the page under it (which may be the newer of the two), else the newest page.
 */
private fun tvPageNow(browseCovers: Boolean): TvPage? =
    when {
        ShellTvSignIn.open -> ShellTvSignIn.page
        browseCovers -> ShellBrowse.nav.entry?.page
        else -> ShellTv.page
    }

/** One rail item on tablets: glyph over label in a rounded, accent-filled selection. */
@Composable
private fun RailItem(
    glyph: ImageVector,
    label: String,
    selected: Boolean,
    itemModifier: Modifier,
    onClick: () -> Unit,
) {
    val c = Shell.colors
    val bg by animateColorAsState(if (selected) c.accent else c.ground, ShellMotion.emphasized())
    val fg by animateColorAsState(if (selected) c.onAccent else c.ink2, ShellMotion.emphasized())
    Column(
        Modifier.padding(vertical = 4.dp).size(72.dp, 64.dp).clip(RailItemShape).background(bg).then(itemModifier)
            .shellPressable(onClick, Role.Tab, label, selected = selected, focusShape = RailItemShape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(glyph, fg, 22.dp)
        Spacer(Modifier.height(4.dp))
        FittedText(label, style = navLabelStyle(selected), color = fg, oneLine = true, overflow = TextOverflow.Ellipsis)
    }
}

private val RailItemShape = RoundedCornerShape(18.dp)

/**
 * A navigation label, the same on the bottom bar, the rail and the TV: Inter, a step heavier when
 * selected. Mono (`Shell.type.index`) is for index labels, tags and time codes, never for words here.
 */
@Composable
private fun navLabelStyle(selected: Boolean): TextStyle =
    Shell.type.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)

/** The indices of Home, Search and Library in upstream's tabs, in that order. */
internal fun tvTabs(items: List<NavigationSlotItem>): List<Int> =
    listOf("home", "search", "library").mapNotNull { name ->
        items.indexOfFirst { it.key.substringAfterLast('.').lowercase().startsWith(name) }.takeIf { it >= 0 }
    }

/**
 * The foot of the TV rail. Upstream's account button sits in a top bar the remote does not reach, so
 * signing in gets an entry here while nobody is signed in; Settings is the short TV list.
 */
@Composable
private fun TvRailFooter(position: NavPosition, item: Modifier) {
    val navigator = com.metrolist.shared.ui.navigation.LocalNavigator.current
    val top = position.stack.lastOrNull()
    // Read as the rail recomposes (every page change), which is when signing in can have changed it.
    val signedIn = runCatching { com.metrolist.shared.auth.AuthManager().isLoggedIn }.getOrDefault(true)
    // Reading [ShellTvSignIn.open] here also redraws the rail when the sign-in page closes itself.
    val signingIn = ShellTvSignIn.open
    if (!signedIn) {
        // A phone signs the TV in (ShellTvSignIn); upstream's page, a Google password typed with the
        // remote, is a button on that page.
        val onLogin = top is Screen.Login
        RailItem(Glyphs.Artist, stringResource(SharedRes.string.action_login), onLogin || signingIn, item.focusRequester(ShellTvSignIn.opener)) {
            if (!onLogin) ShellTvSignIn.open = true
        }
    }
    val inSettings = !signingIn && (top is Screen.Settings || top is Screen.SettingsPage)
    RailItem(Glyphs.Sliders, stringResource(SharedRes.string.settings), inSettings, item) {
        ShellTvSignIn.open = false
        if (top !is Screen.Settings && top !is Screen.SettingsPage) navigator.navigate(Screen.Settings)
    }
}

/**
 * The TV rail's focus wiring: [content] wraps the page area, [rail] the rail's column (it remembers
 * the item focus left from, and starts on the [selected] one), [item] sends Right into the page, and
 * [playing] is the entry for what is playing.
 */
/** What a Back press started from, and the check that follows it; see [rememberTvRailFocus]. */
private class TvBackWatch {
    var page: TvPage? = null
    var count = 0
    var job: Job? = null
}

private class TvRailFocus(
    val content: Modifier,
    val rail: Modifier,
    val item: Modifier,
    val selected: FocusRequester,
    val playing: FocusRequester,
    /** Sends focus into the page showing now, where it last was. */
    val intoPage: () -> Unit,
)

/**
 * On a TV, focus follows the page: it moves into each page as it opens (a rail item pressed, a tile
 * opened, Back), to its top-left control. When the player closes, focus returns to what opened it:
 * the rail's Playing entry, or the page a song was picked on. Focus that is already inside the page
 * is left where it is.
 */
@Composable
private fun rememberTvRailFocus(position: NavPosition, browseCovers: Boolean, browseFocus: OverlayFocus): TvRailFocus {
    val content = remember { FocusRequester() }
    val playing = remember { FocusRequester() }
    val selected = remember { FocusRequester() }
    val direction = LocalLayoutDirection.current
    // The page is to the right of the rail, or to its left when the layout is mirrored.
    val toPage = if (direction == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    val held = remember { booleanArrayOf(false) }
    val playerOpen = ShellTv.playerOpen
    val wasOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(position, browseCovers, playerOpen) {
        val closed = wasOpen[0] && !playerOpen
        wasOpen[0] = playerOpen
        if (playerOpen) return@LaunchedEffect
        // The page slides in first; the one leaving still holds its controls until then.
        if (!closed) delay(TV_PAGE_SETTLE_MS)
        repeat(TV_FOCUS_TRIES) {
            withFrameNanos { }
            // A Shell page has its own group (tvPage); any other page is entered through the whole content area.
            // Explore covers the page under it, which may be the newer of the two.
            val page = tvPageNow(browseCovers)
            val inside = if (browseCovers && !ShellTvSignIn.open) browseFocus.overlayHasFocus else page?.held ?: held[0]
            if (!closed && inside) return@LaunchedEffect
            // The player goes back to what opened it: the rail's Playing entry, or the page a song was
            // picked on, at the control that picked it.
            val toRail = closed && !ShellTv.playerFromPage
            val took =
                when {
                    toRail -> runCatching { playing.requestFocus() }.getOrDefault(false)
                    page != null -> page.enter()
                    else -> runCatching { (if (browseCovers) browseFocus.overlay else content).requestFocus() }.getOrDefault(false)
                }
            if (took) return@LaunchedEffect
        }
    }
    // Back can leave the page on screen without focus, and [position] does not change to say so: a
    // page that shows inside another (a mix inside Home) takes the focused control with it when it
    // closes, and Back with nothing to close only drops focus. What has it then is whatever the
    // system finds first, which is never where the remote was.
    val scope = rememberCoroutineScope()
    val covers = rememberUpdatedState(browseCovers)
    val back = remember { TvBackWatch() }
    val afterBack: () -> Unit = {
        val before = back.page
        val count = back.count
        back.job?.cancel()
        back.job =
            scope.launch {
                delay(TV_BACK_SETTLE_MS)
                repeat(TV_FOCUS_TRIES) {
                    withFrameNanos { }
                    // The player and sheets hold focus themselves; Back moved it, or lost nothing.
                    if (ShellTv.playerOpen || ShellTv.layers > 0 || ShellTv.pagesHeld()) return@launch
                    val now = tvPageNow(covers.value) ?: return@launch
                    // Nothing closed and the control is still there: Back had nothing to do, and the
                    // rail is the way out. So it is from the sign-in page, which the rail opened.
                    // Otherwise the page showing now takes focus where it last was.
                    val nothingClosed = now === before && ShellTv.pageCount == count && now.remembers
                    val fromSignIn = before === ShellTvSignIn.page && ShellTv.railShown
                    val took =
                        when {
                            // To the entry itself: the rail's own memory can hand back its first entry instead.
                            fromSignIn -> runCatching { ShellTvSignIn.opener.requestFocus() || ShellTv.rail.requestFocus() }.getOrDefault(false)
                            nothingClosed && ShellTv.railShown -> runCatching { ShellTv.rail.requestFocus() }.getOrDefault(false)
                            else -> now.enter()
                        }
                    if (took) return@launch
                }
            }
    }
    val intoPage: () -> Unit = {
        scope.launch {
            delay(TV_BACK_SETTLE_MS)
            repeat(TV_FOCUS_TRIES) {
                withFrameNanos { }
                if (ShellTv.playerOpen || ShellTv.layers > 0 || ShellTv.pagesHeld()) return@launch
                if (tvPageNow(covers.value)?.enter() == true) return@launch
            }
        }
    }
    return remember(content, playing, selected) {
        TvRailFocus(
            intoPage = intoPage,

            content = Modifier
                // Upstream's top bar sits over the page, so no control under it counts as "below" its
                // buttons and Down from them finds nothing. Sent back into the page here instead.
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Back) {
                        if (event.type == KeyEventType.KeyDown) {
                            back.page = tvPageNow(covers.value)
                            back.count = ShellTv.pageCount
                        } else if (event.type == KeyEventType.KeyUp) {
                            afterBack()
                        }
                    }
                    val page = ShellTv.page
                    val fromTopBar = event.key == Key.DirectionDown && held[0] && page != null && !page.held && !ShellTv.playerOpen && ShellTv.layers == 0
                    if (!fromTopBar) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) page.enter()
                    true
                }
                .focusRequester(content).onFocusChanged { held[0] = it.hasFocus }.focusGroup(),
            // That arrow goes into the page at the control focus was last on. Done on the key and not left
            // to the focus search: when that search is redirected, Android runs its own after it and
            // lands on whatever is nearest the rail entry.
            rail = Modifier
                .onPreviewKeyEvent { event ->
                    if (event.key != toPage || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    tvPageNow(covers.value)?.enter() ?: false
                }
                .tvRail(selected, direction),
            item = Modifier.tvRailItem(),
            selected = selected,
            playing = playing,
        )
    }
}

private const val TV_PAGE_SETTLE_MS = 450L
private const val TV_FOCUS_TRIES = 90
private const val TV_BACK_SETTLE_MS = 200L

/** The TV rail's first entry while something is loaded: its cover, moving while it plays. Opens the player. */
@Composable
private fun TvPlayingItem(focus: FocusRequester, item: Modifier) {
    val open = ShellTv.openPlayer ?: return
    val c = Shell.colors
    val controller = com.metrolist.shared.ui.playback.LocalPlaybackController.current
    val state by controller.rememberCalmState()
    val song = state.currentSong ?: return
    val art = RoundedCornerShape(6.dp)
    Column(
        Modifier.padding(vertical = 4.dp).size(72.dp, 64.dp).clip(RailItemShape).focusRequester(focus).then(item)
            .shellPressable({ ShellTv.playerFromPage = false; open() }, label = stringResource(Res.string.shell_open_player), focusShape = RailItemShape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            ShellArt(song.displayThumbnailUrl, Modifier.size(34.dp), shape = art)
            if (state.isPlaying) {
                Box(Modifier.size(34.dp).clip(art).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) { Equalizer(height = 12.dp) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(Res.string.shell_tv_playing), style = navLabelStyle(state.isPlaying),
            color = if (state.isPlaying) c.accent else c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Upstream pages read their text colour from [LocalContentColor]; upstream's own scaffold provides
 * it, so our takeover must too or their titles render black on the dark ground.
 */
@Composable
internal fun SlotContent(slot: NavigationSlot) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
        content = slot.content,
    )
}

/**
 * Where upstream hides the tabs (search results, detail pages), the mini player still floats at the
 * bottom: fade content out behind it and the gesture area, as the tab bar does elsewhere.
 */
@Composable
private fun HiddenBarScrim(slot: NavigationSlot, modifier: Modifier) {
    val c = Shell.colors
    val controller = com.metrolist.shared.ui.playback.LocalPlaybackController.current
    val list by controller.listState.collectAsState(null)
    val show = !slot.navigationVisible && list?.currentSongId != null
    AnimatedVisibility(show, enter = fadeIn(ShellMotion.emphasized()), exit = fadeOut(ShellMotion.exit()), modifier = modifier) {
        // Mini player height plus the system bar inset, fading to the ground.
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to c.ground.copy(alpha = 0.9f), 1f to c.ground.copy(alpha = 0.96f)))) {
            Spacer(Modifier.height(84.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}
