package app.turtleplayer.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.shot.ShotScope
import app.turtleplayer.ui.shot.shellShots
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.LocalIsTv
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The TV's focus plan, on a model of the screen: a rail beside a page of two rows. Run twice, bare
 * and inside a focusable box, which is what upstream wraps the page area in on a device that does
 * not call itself a TV (the "TV layout" switch). The remote must never land on that box.
 */
class TvFocusTest {
    private var focused = ""
    private lateinit var focus: FocusManager

    @Test
    fun rightEntersThePageAndLeftReturnsToTheRail() = model(wrapped = false) { walk() }

    @Test
    fun theSameInsideUpstreamsFocusableBox() = model(wrapped = true) { walk() }

    /** Every real page is a scrolling list, which is a focus group of its own between the page and its controls. */
    @Test
    fun theSameWithThePageInAList() = model(wrapped = false, list = true) { walk() }

    private fun ShotScope.walk() {
        onUi { ShellTv.rail.requestFocus() }
        assertEquals("home", focused, "the rail starts on the selected item")
        press(FocusDirection.Up, "playing")
        press(FocusDirection.Up, "playing") // the rail holds its ends too
        press(FocusDirection.Left, "playing")
        press(FocusDirection.Down, "home")
        press(FocusDirection.Down, "library")
        press(FocusDirection.Down, "library")
        press(FocusDirection.Right, "a1")
        press(FocusDirection.Right, "a2")
        press(FocusDirection.Right, "a2") // the right edge holds
        press(FocusDirection.Up, "a2") // so does the top
        press(FocusDirection.Down, "b2")
        press(FocusDirection.Down, "b2") // and the bottom
        press(FocusDirection.Left, "b1")
        press(FocusDirection.Left, "library") // back to the rail item it left from
        press(FocusDirection.Right, "b1") // and back to where it was in the page
    }

    private fun ShotScope.press(key: FocusDirection, lands: String) {
        // What a D-pad press does on Android; the desktop scene the tests run in maps only Tab to a move.
        onUi { focus.moveFocus(key) }
        assertEquals(lands, focused, "after $key")
    }

    private fun model(wrapped: Boolean, list: Boolean = false, block: ShotScope.() -> Unit) {
        TurtleUiSlots.desktopLibrary = null
        focused = ""
        shellShots(960.dp, 540.dp) {
            render {
                CompositionLocalProvider(LocalIsTv provides true) {
                    focus = LocalFocusManager.current
                    val selected = remember { FocusRequester() }
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.tvRail(selected)) {
                            Item("playing", Modifier.tvRailItem())
                            Item("home", Modifier.focusRequester(selected).tvRailItem())
                            Item("library", Modifier.tvRailItem())
                        }
                        Box(if (wrapped) Modifier.fillMaxSize().focusable() else Modifier.fillMaxSize()) {
                            if (list) {
                                LazyColumn(Modifier.fillMaxSize().tvPage()) {
                                    item { Row { Control("a1"); Control("a2") } }
                                    item { Row { Control("b1"); Control("b2") } }
                                }
                            } else {
                                Column(Modifier.fillMaxSize().tvPage()) {
                                    Row { Control("a1"); Control("a2") }
                                    Row { Control("b1"); Control("b2") }
                                }
                            }
                        }
                    }
                }
            }
            block()
        }
    }

    /** A control in a page: what [shellPressable] is there, so the page can come back to it. */
    @Composable
    private fun Control(name: String) = Item(name, Modifier.tvRemembered(name.hashCode().toLong()))

    @Composable
    private fun Item(name: String, modifier: Modifier = Modifier) {
        Box(modifier.padding(8.dp).size(80.dp).onFocusChanged { if (it.isFocused) focused = name }.focusable())
    }
}
