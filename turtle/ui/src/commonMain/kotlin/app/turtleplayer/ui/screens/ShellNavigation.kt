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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.ShellSnackbarHost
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
    if (slot.bottomBar && !ShellPlatform.desktop) BottomTabs(slot) else Rail(slot)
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
            Box(Modifier.fillMaxSize().hiddenUnderBrowse(browseCovers)) { SlotContent(slot) }
            BrowseOverlay(position, bottom = (if (slot.navigationVisible) barHeight else navInset) + mini)
            HiddenBarScrim(slot, Modifier.align(Alignment.BottomCenter))
            bar(Modifier.align(Alignment.BottomCenter))
            ShellSnackbarHost(Modifier.align(Alignment.BottomCenter).padding(bottom = (if (slot.navigationVisible) barHeight else navInset) + mini))
        }
    } else {
        Column(slot.modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                Box(Modifier.fillMaxSize().hiddenUnderBrowse(browseCovers)) { SlotContent(slot) }
                BrowseOverlay(position, bottom = (if (slot.navigationVisible) 0.dp else navInset) + mini)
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
            label, style = Shell.type.bodySmall.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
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

/** The Browse tab: opens Browse over the current page, or scrolls it to the top when it already shows. */
@Composable
private fun rememberBrowseTab(position: NavPosition): () -> Unit {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(position)
    return remember {
        {
            val p = now
            val entry = ShellBrowse.nav.entry
            if (entry != null && ShellBrowse.nav.visible(p.top, p.stack)) {
                scope.launch { entry.list.animateScrollToItem(0) }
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
    val mini = if (rememberHasSong()) MiniPlayerClearance else 0.dp
    Row(slot.modifier.fillMaxSize()) {
        if (slot.navigationVisible) {
            Column(Modifier.width(92.dp).fillMaxHeight().background(c.ground).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                slot.header()
                Spacer(Modifier.height(8.dp))
                slot.items.forEachIndexed { i, item ->
                    val selected = !browseSelected && i == slot.selectedIndex
                    RailItem(glyphFor(item, selected), item.label, selected, slot.itemModifier(i)) { leaveBrowseOrSelect(slot, i, browseSelected) }
                }
                RailItem(Glyphs.Explore, browseLabel, browseSelected, Modifier, openBrowse)
                Spacer(Modifier.weight(1f))
                slot.footer?.invoke()
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.fillMaxSize().hiddenUnderBrowse(ShellBrowse.nav.visible(position.top, position.stack))) { SlotContent(slot) }
            BrowseOverlay(position, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + mini)
            ShellSnackbarHost(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (rememberHasSong()) MiniPlayerClearance else 0.dp),
            )
        }
    }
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
        Modifier.padding(vertical = 4.dp).size(72.dp, 64.dp).clip(RoundedCornerShape(18.dp)).background(bg).then(itemModifier).shellPressable(onClick, Role.Tab, label, selected = selected),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(glyph, fg, 22.dp)
        Spacer(Modifier.height(4.dp))
        Text(label, style = Shell.type.index.copy(letterSpacing = Shell.type.bodySmall.letterSpacing), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
