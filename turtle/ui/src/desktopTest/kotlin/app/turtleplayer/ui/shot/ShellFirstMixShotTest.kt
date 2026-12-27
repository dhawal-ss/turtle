@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.InfinityProblem
import app.turtleplayer.ui.screens.MixOutcome
import app.turtleplayer.ui.screens.MixStartTiming
import app.turtleplayer.ui.screens.ShellInfinity
import app.turtleplayer.ui.screens.ShellQueue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The first Infinity Mix on a clean profile: Start either plays something or says, in the sheet, what
 * to do next. The bridge has no runtime here, so it never has songs of its own, as on that profile.
 */
class ShellFirstMixShotTest {
    @BeforeTest
    fun reset() {
        ShellInfinity.cancelOpening()
        resetShellState()
        MixStartTiming.latest.value = null
        ShellInfinity.starters = emptyList()
        ShellInfinity.problem = null
    }

    @AfterTest
    fun cleanUp() {
        ShellInfinity.cancelOpening()
        ShellInfinity.starters = emptyList()
        ShellInfinity.problem = null
        resetShellState()
    }

    @Test
    fun withNothingToGoOnTheSheetStaysAndSaysWhatToDo() = shellShots(1280.dp, 720.dp) {
        val shell = ShellDesktopFixture(controller = FakePlaybackController(emptyList()))
        render { shell.Content() }
        onUi { ShellInfinity.sheetOpen = true }
        // Twice: a repeat gets the same answer as the first.
        repeat(2) {
            ui.waitUntil(timeoutMillis = 5_000) { !ShellInfinity.opening }
            onUi { ShellInfinity.problem = null }
            clickLabel("Start Infinity Mix")
            ui.waitUntil(timeoutMillis = 5_000) { ShellInfinity.problem != null }
            assertEquals(InfinityProblem.NOTHING_TO_GO_ON, ShellInfinity.problem)
            assertEquals(MixOutcome.EMPTY, MixStartTiming.latest.value?.outcome)
            assertTrue(ShellInfinity.sheetOpen, "the sheet closed without a word")
            ui.onNode(hasText("Pick a mood or genre to start", substring = true)).fetchSemanticsNode()
        }
        shot("first-mix-nothing", ui.onNode(isDialog()))
        assertTrue(shell.controller.calls.none { it.startsWith("play") })
    }

    @Test
    fun songsOnHomeStartIt() = shellShots(1280.dp, 720.dp) {
        val shell = ShellDesktopFixture(controller = FakePlaybackController(emptyList()))
        render { shell.Content() }
        val songs = fakeQueue()
        onUi {
            ShellInfinity.starters = songs
            ShellInfinity.sheetOpen = true
        }
        clickLabel("Start Infinity Mix")
        ui.waitUntil(timeoutMillis = 5_000) { !ShellInfinity.sheetOpen }
        val state = shell.controller.state.value
        assertTrue(state.isPlaying)
        ui.waitUntil(timeoutMillis = 5_000) { MixStartTiming.latest.value?.outcome == MixOutcome.PLAYING }
        assertEquals(songs.map { it.id }.toSet(), state.queue.map { it.id }.toSet())
        assertEquals("Infinity Mix", ShellQueue.activeTitle(state))
        assertFalse(ShellInfinity.opening)
    }

    @Test
    fun closingTheSheetLeavesNoStartBehind() = shellShots(1280.dp, 720.dp) {
        val shell = ShellDesktopFixture(controller = FakePlaybackController(emptyList()))
        render { shell.Content() }
        onUi { ShellInfinity.sheetOpen = true }
        assertTrue(ui.onAllNodes(hasContentDescription("Start Infinity Mix")).fetchSemanticsNodes().isNotEmpty())
        // Escape while nothing has started leaves no start behind.
        escape()
        ui.waitUntil(timeoutMillis = 5_000) { !ShellInfinity.sheetOpen }
        assertFalse(ShellInfinity.opening)
    }
}
