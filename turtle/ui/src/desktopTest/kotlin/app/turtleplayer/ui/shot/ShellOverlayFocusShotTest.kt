@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellBrowse
import app.turtleplayer.ui.screens.ShellDesktop
import app.turtleplayer.ui.screens.ShellDesktopPlayerBar
import app.turtleplayer.ui.screens.ShellNavigation
import app.turtleplayer.ui.screens.hiddenUnderBrowse
import app.turtleplayer.ui.screens.overlayFocus
import app.turtleplayer.ui.screens.rememberOverlayFocus
import app.turtleplayer.ui.theme.ShellThemes
import com.metrolist.shared.turtle.NavigationSlot
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Audit a11y-i18n-16: overlays contain keyboard focus. Tab skips the page hidden under Explore and
 * the page (and Explore) under the narrow-window panel, and focus follows Explore in and out when
 * it opens over a focused page. The page here holds focusable buttons that record any focus they get.
 */
class ShellOverlayFocusShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    @Test
    fun tabSkipsThePageUnderExplore() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        val reached = mutableListOf<String>()
        var focusManager: FocusManager? = null
        onUi { ShellBrowse.home = FakeHome().slot }
        render {
            focusManager = LocalFocusManager.current
            FocusFixture(shell) { PageButtons(reached) }
        }

        // Control: with nothing over it, Tab reaches the page's buttons.
        tabThrough(80)
        assertTrue(reached.isNotEmpty(), "Tab never reached the page's buttons: the test cannot see them")
        onUi { focusManager!!.clearFocus(force = true) }
        reached.clear()

        clickTab("Explore")
        text(EXPLORE_TITLE).assertIsDisplayed()
        ui.onAllNodes(hasContentDescription("Page button 0")).assertCountEquals(0)
        val labels = tabThrough(60)
        assertEquals(emptyList(), reached, "Tab focused the page hidden under Explore")
        assertTrue(labels.any { it.isExploreItem() }, "Tab never reached Explore (stopped at the hidden page?): $labels")
    }

    @Test
    fun tabSkipsThePageAndExploreUnderTheNarrowPanel() = shellShots(1080.dp, 720.dp) {
        val shell = ShellDesktopFixture()
        val reached = mutableListOf<String>()
        onUi { ShellBrowse.home = FakeHome().slot }
        render { FocusFixture(shell) { PageButtons(reached) } }
        ui.onAllNodes(hasContentDescription("Page button 0")).assertCountEquals(1)

        clickTab("Explore")
        text(EXPLORE_TITLE).assertIsDisplayed()
        clickLabel("Queue")
        assertTrue(ShellDesktop.panelState.overlayOpen, "Queue did not open the overlay")
        // Under the panel, neither the page nor Explore is in the semantics tree.
        ui.onAllNodes(hasText(EXPLORE_TITLE)).assertCountEquals(0)
        ui.onAllNodes(hasContentDescription("Page button 0")).assertCountEquals(0)

        val labels = tabThrough(60)
        assertEquals(emptyList(), reached, "Tab focused the page under the panel")
        assertFalse(labels.any { it.isExploreItem() }, "Tab focused Explore under the panel: $labels")
        assertTrue(labels.any { it.contains("Song ") }, "Tab never reached the queue or the player bar: $labels")
    }

    @Test
    fun focusMovesIntoTheOverlayAndBack() = shellShots(400.dp, 300.dp) {
        var covered by mutableStateOf(false)
        render {
            val focus = rememberOverlayFocus(covered)
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().hiddenUnderBrowse(covered, focus)) {
                    FocusButton("See all")
                    FocusButton("Page other")
                }
                if (covered) {
                    Column(Modifier.background(Color.DarkGray).overlayFocus(focus)) {
                        FocusButton("Overlay first")
                        FocusButton("Overlay second")
                    }
                }
            }
        }
        label("See all").requestFocus()
        idle()
        label("See all").assertIsFocused()

        // Opening the overlay over the focused page moves focus into it.
        onUi { covered = true }
        label("Overlay first").assertIsFocused()

        // Closing it with focus inside returns focus to the page.
        onUi { covered = false }
        val back = focusedLabels()
        assertEquals(1, back.size, "focus did not come back to one control: $back")
        assertTrue(back.single() in setOf("See all", "Page other"), "focus did not come back to the page: $back")
        var presses = 0
        while (focusedLabels() != listOf("See all")) {
            check(presses++ < 6) { "Tab never reached See all: ${focusedLabels()}" }
            pressKey(Key.Tab)
        }
    }

    /** Presses Tab [times] times and returns what was focused after each press. */
    private fun ShotScope.tabThrough(times: Int): List<String> = buildList {
        repeat(times) {
            pressKey(Key.Tab)
            addAll(focusedLabels())
        }
    }

    /** The content description and text of each focused node in the semantics tree. */
    private fun ShotScope.focusedLabels(): List<String> = ui.onAllNodes(isFocused()).fetchSemanticsNodes().map { node ->
        (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
            .joinToString(" ")
    }

    /** Explore's tiles and rows, from [FakeHome]'s data. */
    private fun String.isExploreItem() = ExploreItems.any { contains(it) }

    private companion object {
        const val EXPLORE_TITLE = "Wander off."
        val ExploreItems = listOf("Genre ", "New Release ", "Trending ", "Chart Album ")
    }
}

/** [ShellDesktopFixture]'s frame with [page] as the page, so the page can hold focusable controls. */
@Composable
private fun FocusFixture(shell: ShellDesktopFixture, page: @Composable () -> Unit) {
    remember {
        TurtleUiSlots.desktopLibrary = shell.library.slot
        TurtleUiSlots.desktopExtras = shell.extras?.extras
    }
    CompositionLocalProvider(LocalPlaybackController provides shell.controller, LocalNavigator provides shell.navigator) {
        Column(Modifier.fillMaxSize().background(ShellThemes.active.frame)) {
            Box(Modifier.weight(1f)) { ShellNavigation(fakeNavigationSlot(shell.navigator).withContent(page)) }
            ShellDesktopPlayerBar(shell.playerBarSlot)
        }
    }
}

private fun NavigationSlot.withContent(page: @Composable () -> Unit) = NavigationSlot(
    items = items, selectedIndex = selectedIndex, onSelect = onSelect, navigationVisible = navigationVisible,
    bottomBar = bottomBar, floating = floating, onOccupiedHeightChanged = onOccupiedHeightChanged, header = header,
    footer = footer, modifier = modifier, content = page, itemModifier = itemModifier,
)

/** A page with a title and three focusable buttons; [reached] records each one keyboard focus lands on. */
@Composable
private fun PageButtons(reached: MutableList<String>) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text("Focus page", color = Color.White)
        repeat(3) { i -> FocusButton("Page button $i", reached) }
    }
}

@Composable
private fun FocusButton(label: String, reached: MutableList<String>? = null) {
    Box(
        Modifier.size(48.dp).background(Color.Gray)
            .onFocusChanged { if (it.isFocused) reached?.add(label) }
            .semantics { contentDescription = label }
            .focusable(),
    )
}
