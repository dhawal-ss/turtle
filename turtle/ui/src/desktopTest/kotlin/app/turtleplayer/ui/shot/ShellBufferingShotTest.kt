@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellNowPlaying
import com.metrolist.shared.turtle.TurtleWaitNotice
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Audit playback-03 and its follow-ups: while the player resolved, stalled or reconnected, the play
 * button showed a glyph a tap could contradict. togglePlayPause follows what the player wants
 * (Android's wantsPlayback, a cast receiver's state), which Shell can't see, and a remembered latch
 * guessed wrong for a button composed while busy and for a song started while paused. A busy button
 * now spins with neither Play nor Pause, is named Loading, and a tap still reaches togglePlayPause.
 *
 * Reconnecting is known: both players report it only while they want to play (PlaybackNetworkRecovery and
 * TurtleConnectionWait end it on a pause), and it can last two minutes. There the button is Pause, so the
 * listener can see how to stop waiting (27 Dec 2026).
 */
class ShellBufferingShotTest {
    private companion object {
        const val GAVE_UP = "Lost the connection. Press play to try again."
    }

    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() {
        gaveUp(null)
        resetShellState()
    }

    private val transport =
        (hasContentDescription("Play") or hasContentDescription("Pause") or hasContentDescription("Loading")) and hasClickAction()

    /** The player bar's play button: the lowest Play, Pause or Loading button in the window. */
    private fun ShotScope.barButton(): SemanticsNode =
        ui.onAllNodes(transport).fetchSemanticsNodes().maxByOrNull { it.boundsInRoot.top } ?: error("no play button")

    private fun SemanticsNode.label(): String? = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    private fun ShotScope.count(label: String) = ui.onAllNodes(hasContentDescription(label) and hasClickAction()).fetchSemanticsNodes().size

    @Test
    fun aStallDuringPlaybackShowsLoading() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture(FakePlaybackController(playing = true))
        render { shell.Content() }
        onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = true) } }
        assertEquals("Loading", barButton().label())
        assertEquals(0, count("Pause"), "a busy button shows Pause")
        assertTrue(shot("buffering-bar").distinctColors() > 20, "buffering-bar looks blank")
    }

    @Test
    fun reconnectingCanBePaused() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture(FakePlaybackController(playing = true))
        render { shell.Content() }
        // A song that waits for the connection is loading as well.
        for (loading in listOf(false, true)) {
            onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = loading, isReconnecting = true) } }
            val bar = barButton()
            assertEquals("Pause", bar.label(), "loading $loading")
            assertEquals(0, count("Play"), "a reconnecting button shows Play")
            shell.controller.calls.clear()
            click(ui.onNode(SemanticsMatcher("node ${bar.id}") { it.id == bar.id }))
            assertEquals(1, shell.controller.calls.count { it == "togglePlayPause" }, "calls: ${shell.controller.calls}")
        }
        onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = true, isReconnecting = true) } }
        assertTrue(ui.onAllNodes(hasText("Reconnecting…"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "nothing says what it waits for")
        shot("reconnecting-bar")
    }

    /**
     * A song started while paused: the button was Play before the tap, the player now wants playback
     * and a tap would pause it on Android. The latch kept Play here; the button must show neither.
     */
    @Test
    fun aSongStartedWhilePausedShowsLoadingNotPlay() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        render { shell.Content() }
        assertEquals("Play", barButton().label())
        onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = true) } }
        assertEquals("Loading", barButton().label(), "a busy button kept Play")
        // Loaded and playing: Pause, and nothing is named Loading.
        onUi { shell.controller.update { it.copy(isPlaying = true, isLoading = false) } }
        assertEquals("Pause", barButton().label())
        assertEquals(0, count("Loading"), "a button says Loading after loading")
    }

    /**
     * A button composed while the player is already busy (a page opened, or its header scrolled back,
     * during a stall) has no earlier state to go by: the latch seeded Play from isPlaying = false.
     */
    @Test
    fun aButtonComposedWhileBusyShowsLoading() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture(FakePlaybackController(playing = true))
        shell.controller.update { it.copy(isPlaying = false, isLoading = true) }
        render { shell.Content() }
        val bar = barButton()
        assertEquals("Loading", bar.label(), "a button composed while busy guessed a glyph")
        shell.controller.calls.clear()
        click(ui.onNode(SemanticsMatcher("node ${bar.id}") { it.id == bar.id }))
        assertEquals(1, shell.controller.calls.count { it == "togglePlayPause" }, "calls: ${shell.controller.calls}")
    }

    private fun ShotScope.announced(words: String) =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true).fetchSemanticsNodes().count { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() == words ||
                node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text == words
        }

    private fun gaveUp(songId: String?) = TurtleWaitNotice.show(songId ?: "none")

    /** After two minutes the song stays, paused: the bar says why, screen readers hear what to do, and the button is Play. */
    @Test
    fun aWaitThatEndedSaysWhyAndOffersPlay() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture(FakePlaybackController(playing = true))
        render { shell.Content() }
        onUi {
            shell.controller.update { it.copy(isPlaying = false, isLoading = false, isReconnecting = false) }
            gaveUp(shell.controller.state.value.currentSong?.id)
        }
        idle()
        assertEquals("Play", barButton().label())
        assertEquals(1, announced(GAVE_UP))
        assertTrue(ui.onAllNodes(hasText("Lost the connection"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        shot("gave-up-bar")
        onUi { gaveUp("another song") }
        idle()
        assertEquals(0, announced(GAVE_UP), "the notice belongs to its song")
    }

    @Test
    fun theFullPlayerSaysItInFullOnASmallScreen() {
        for (direction in LayoutDirection.entries) shellShots(320.dp, 891.dp) {
            val player = PhonePlayerFixture("song")
            render { PageFrame(2f, direction, player.controller) { ShellNowPlaying(player.slot) } }
            onUi {
                player.controller.update { it.copy(isPlaying = false) }
                gaveUp(player.controller.state.value.currentSong?.id)
            }
            idle()
            assertEquals(1, announced(GAVE_UP))
            val results = mutableListOf<TextLayoutResult>()
            ui.onNode(hasText(GAVE_UP), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
            shot("gave-up-player-320-$direction-2.0")
            assertFalse(results.single().hasVisualOverflow, "the sentence is cut off")
            val play = ui.onAllNodes(hasContentDescription("Play") and hasClickAction()).fetchSemanticsNodes().single().boundsInRoot
            assertTrue(play.bottom <= 891f && play.height >= 48f, "Play is at $play")
        }
    }

    /** The busy state must not leak: a plainly paused player shows Play and nothing is named Loading. */
    @Test
    fun idlePausedShowsPlay() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        render { shell.Content() }
        onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = false, isReconnecting = false) } }
        assertEquals(0, count("Loading"), "a button says Loading while idle")
        assertEquals("Play", barButton().label())
    }

    /**
     * A tap while busy reaches the player once, as togglePlayPause. Only the routing: what the player
     * then does (pause, or restart a load it began from idle) is the platform's; the fake just flips.
     */
    @Test
    fun tapWhileBusyRoutesToggleOnce() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture(FakePlaybackController(playing = true))
        render { shell.Content() }
        onUi { shell.controller.update { it.copy(isPlaying = false, isLoading = true) } }
        val bar = barButton()
        assertEquals("Loading", bar.label())
        shell.controller.calls.clear()
        click(ui.onNode(SemanticsMatcher("node ${bar.id}") { it.id == bar.id }))
        assertEquals(1, shell.controller.calls.count { it == "togglePlayPause" }, "calls: ${shell.controller.calls}")
    }
}
