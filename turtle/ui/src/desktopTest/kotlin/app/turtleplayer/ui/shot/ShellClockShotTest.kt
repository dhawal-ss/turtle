@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.DesktopPanel
import app.turtleplayer.ui.screens.ShellDesktop
import app.turtleplayer.ui.screens.ShellDesktopPlayerBar
import app.turtleplayer.ui.screens.ShellNavigation
import app.turtleplayer.ui.theme.ShellThemes
import com.metrolist.shared.cast.CastConnectionStatus
import com.metrolist.shared.cast.CastDevice
import com.metrolist.shared.cast.CastProtocol
import com.metrolist.shared.cast.CastState
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Every surface showing the playback position agrees, playing or paused, whoever moved it. The player
 * bar and the docked lyrics are the two on screen here; lyric line n of the fake lyrics is at n x 4 s.
 */
class ShellClockShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    /**
     * The fake player with the position a real one has: [currentPositionMs] is the native read (counted),
     * and a seek can be refused or left waiting for another device.
     */
    private class Player(val fake: FakePlaybackController = FakePlaybackController()) : PlaybackController by fake {
        var reads = 0

        /** What the native clock says when it is not what the state says (a restored song, a playing one). */
        var native: Long? = null
        var onSeek: (Long) -> Unit = { fake.seekTo(it) }
        val seeks = mutableListOf<Long>()

        override fun currentPositionMs(): Long {
            reads++
            return native ?: fake.mutable.value.positionMs
        }

        override fun seekTo(positionMs: Long) {
            seeks += positionMs
            onSeek(positionMs)
        }
    }

    private val windowShowing = MutableStateFlow(true)

    @Composable
    private fun Frame(player: Player) {
        val navigator = remember { fakeNavigator() }
        remember {
            TurtleUiSlots.desktopLibrary = FakeLibrary().slot
            TurtleUiSlots.desktopExtras = FakeExtras(player.fake).extras
        }
        CompositionLocalProvider(LocalPlaybackController provides player, LocalNavigator provides navigator, LocalVisualWorkActive provides windowShowing) {
            Column(Modifier.fillMaxSize().background(ShellThemes.active.frame)) {
                Box(Modifier.weight(1f)) { ShellNavigation(fakeNavigationSlot(navigator)) }
                ShellDesktopPlayerBar(fakePlayerBarSlot())
            }
        }
    }

    private fun ShotScope.open(player: Player, panel: DesktopPanel = DesktopPanel.LYRICS) {
        render { Frame(player) }
        onUi { ShellDesktop.panelState.show(panel) }
    }

    /** What the player bar tells screen readers, "0:40 of 3:20" or similar; its first time is the elapsed one. */
    private fun ShotScope.barTime(): String {
        val spoken = label("Seek").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        return Regex("\\d+:\\d\\d").find(spoken)!!.value
    }

    private fun ShotScope.seekBar(): SemanticsNodeInteraction =
        ui.onNode(hasAnyChild(hasContentDescription("Seek")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused), useUnmergedTree = true)

    /** Where a lyric line sits; the pane scrolls the active line to about 30% of its height. */
    private fun ShotScope.lineTop(n: Int): Float = text("Lyric line $n").fetchSemanticsNode().positionInRoot.y

    @Test
    fun pausedLyricTapMovesThePlayerBar() = shellShots(1400.dp, 720.dp) {
        val player = Player()
        open(player)
        assertEquals("0:00", barTime())

        clickText("Lyric line 10")

        assertEquals(listOf(40_000L), player.seeks)
        assertEquals("0:40", barTime(), "the bar kept the old time after a paused lyric tap")
    }

    @Test
    fun pausedBarSeekMovesTheLyrics() = shellShots(1400.dp, 720.dp) {
        val player = Player()
        open(player)
        val before = lineTop(10)

        seekBar().performTouchInput { this.click(Offset(width * 0.2f, height / 2f)) }
        idle()

        assertEquals(1, player.seeks.size)
        assertEquals("0:40", barTime())
        assertNotEquals(before, lineTop(10), "the lyrics stayed where they were")
    }

    @Test
    fun pausedSystemSeekMovesBoth() = shellShots(1400.dp, 720.dp) {
        val player = Player()
        open(player)
        val before = lineTop(10)

        onUi { player.fake.seekTo(40_000) }

        assertEquals("0:40", barTime(), "the bar missed a seek made outside Shell")
        assertNotEquals(before, lineTop(10), "the lyrics missed a seek made outside Shell")
    }

    /** Desktop's restored song: a seek moves what the player reads back, but not its state. */
    @Test
    fun pausedSeekTheStateNeverShowsStillMovesBoth() = shellShots(1400.dp, 720.dp) {
        val player = Player().apply { onSeek = { native = it } }
        open(player)

        clickText("Lyric line 10")

        assertEquals("0:40", barTime())
    }

    @Test
    fun pausedDuplicateRetiresTheOldPosition() = shellShots(1400.dp, 720.dp) {
        val song = fakeSong(1)
        val player = Player(FakePlaybackController(queue = listOf(song, song), index = 0))
        open(player)
        onUi { player.fake.seekTo(40_000) }
        assertEquals("0:40", barTime())

        // The same song again: only the queue index says it is another play. The native clock is already at its start.
        player.native = 0L
        onUi { player.fake.update { it.copy(currentQueueIndex = 1) } }

        assertEquals("0:00", barTime(), "the first copy's position stayed on the second")
    }

    @Test
    fun aSeekAnotherDeviceRefusesGoesBack() = shellShots(1400.dp, 720.dp) {
        val player = Player().apply { onSeek = {} }
        player.fake.seekTo(8_000)
        open(player)
        ui.mainClock.autoAdvance = false

        clickText("Lyric line 10")
        advance(100)
        assertEquals("0:40", barTime(), "the seek did not show straight away")

        advance(2_000)
        assertEquals("0:08", barTime(), "a refused seek kept showing")
    }

    @Test
    fun aSlowAcceptedCastSeekNeverJumpsBack() = shellShots(1400.dp, 720.dp) {
        val player = Player().apply { onSeek = {} }
        player.fake.update { it.copy(castState = CastState(status = CastConnectionStatus.CONNECTED, device = CastDevice("tv", "TV", CastProtocol.DLNA, "127.0.0.1", 1), positionMs = 8_000)) }
        open(player)
        ui.mainClock.autoAdvance = false

        clickText("Lyric line 10")
        advance(500)
        assertEquals("0:40", barTime())
        ui.runOnUiThread { player.fake.update { it.copy(castState = it.castState.copy(positionMs = 40_000)) } }
        advance(3_000)
        assertEquals("0:40", barTime())
    }

    @Test
    fun aDragShowsOnlyOnItsOwnBarAndSeeksOnce() = shellShots(1400.dp, 720.dp) {
        val player = Player()
        open(player)
        val before = lineTop(10)

        seekBar().performTouchInput {
            down(Offset(width * 0.05f, height / 2f))
            repeat(5) { moveBy(Offset(width * 0.03f, 0f)) }
        }
        idle()
        assertEquals(emptyList(), player.seeks, "a drag seeked before it was let go")
        assertEquals(before, lineTop(10), "the lyrics followed a drag")

        seekBar().performTouchInput { up() }
        idle()
        assertEquals(1, player.seeks.size)
        assertEquals("0:39", barTime(), "39,999 ms")
    }

    @Test
    fun aDragEndsWithTheSongItBeganOn() = shellShots(1400.dp, 720.dp) {
        val song = fakeSong(1)
        val player = Player(FakePlaybackController(queue = listOf(song, song), index = 0))
        open(player)

        seekBar().performTouchInput {
            down(Offset(width * 0.05f, height / 2f))
            repeat(5) { moveBy(Offset(width * 0.03f, 0f)) }
        }
        onUi { player.fake.update { it.copy(currentQueueIndex = 1) } }
        seekBar().performTouchInput { up() }
        idle()

        assertEquals(emptyList(), player.seeks, "a drag on the old song seeked the new one")
        val shown = label("Seek").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertEquals(0f, shown, "the old song's drag stayed on the bar")
    }

    /** One native read per 250 ms however many surfaces show the time; none while paused or hidden. */
    @Test
    fun readsDoNotGrowWithPanelsAndStopWhenPausedOrHidden() = shellShots(1400.dp, 720.dp) {
        val player = Player(FakePlaybackController(playing = true)).apply { native = 1_000L }
        ui.mainClock.autoAdvance = false
        open(player, DesktopPanel.NOW_PLAYING)
        advance(1_000)

        fun readsIn(ms: Long): Int {
            val from = player.reads
            advance(ms)
            return player.reads - from
        }
        val barOnly = readsIn(5_000)
        assertTrue(barOnly in 18..22, "$barOnly reads in 5 s with the bar alone")

        onUi { ShellDesktop.panelState.show(DesktopPanel.LYRICS) }
        advance(1_000)
        val withLyrics = readsIn(5_000)
        assertTrue(withLyrics in 18..22, "$withLyrics reads in 5 s with the bar and lyrics, $barOnly with the bar alone")

        ui.runOnUiThread { windowShowing.value = false }
        advance(500)
        assertEquals(0, readsIn(5_000), "reads with no window showing")

        ui.runOnUiThread { player.native = 40_000L; windowShowing.value = true }
        advance(100)
        assertEquals("0:40", barTime(), "the bar was not read again when the window came back")

        ui.runOnUiThread { player.fake.update { it.copy(isPlaying = false) } }
        advance(500)
        assertEquals(0, readsIn(5_000), "reads while paused")
    }
}
