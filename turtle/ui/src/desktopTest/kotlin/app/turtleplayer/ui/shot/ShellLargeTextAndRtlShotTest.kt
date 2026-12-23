@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.DesktopPanel
import app.turtleplayer.ui.screens.InfinityProblem
import app.turtleplayer.ui.screens.ShellAlbumPage
import app.turtleplayer.ui.screens.ShellArtistPage
import app.turtleplayer.ui.screens.ShellDesktop
import app.turtleplayer.ui.screens.ShellHome
import app.turtleplayer.ui.screens.ShellInfinity
import app.turtleplayer.ui.screens.ShellMiniPlayer
import app.turtleplayer.ui.screens.ShellPodcastPage
import app.turtleplayer.ui.screens.ShellSlider
import app.turtleplayer.ui.screens.SwipeToRemove
import app.turtleplayer.ui.screens.sweepSpan
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.turtle.MiniPlayerSlot
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Text at twice the size keeps its letters whole, and right-to-left layouts keep their controls working. */
class ShellLargeTextAndRtlShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() {
        ShellInfinity.problem = null
        resetShellState()
    }

    private fun shell(fontScale: Float, direction: LayoutDirection, width: Int, height: Int, block: ShotScope.() -> Unit) =
        shellShots(width.dp, height.dp) {
            val shell = ShellDesktopFixture()
            render {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalLayoutDirection provides direction) { shell.Content() }
            }
            block()
        }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun ShotScope.boundsOf(text: String) = ui.onAllNodes(hasText(text), useUnmergedTree = true).onFirst().bounds()

    @Test
    fun libraryRowsGrowWithTheText() = shell(2f, LayoutDirection.Ltr, 1400, 900) {
        shot("large-text")
        val row = ui.onAllNodes(hasClickAction() and hasAnyDescendant(hasText("Road Trip")), useUnmergedTree = true).onFirst().bounds()
        val meta = boundsOf("Playlist · You")
        assertTrue(meta.bottom + 2f <= row.bottom, "the second line ends at ${meta.bottom}, its row at ${row.bottom}")
    }

    @Test
    fun infinityChipsGrowWithTheText() = shell(2f, LayoutDirection.Ltr, 1280, 720) {
        onUi {
            ShellInfinity.sheetOpen = true
            ShellInfinity.problem = InfinityProblem.NOTHING_TO_GO_ON
        }
        shot("large-text-infinity", ui.onNode(isDialog()))
        val chip = ui.onAllNodes(hasClickAction() and hasAnyDescendant(hasText("Hip-hop")), useUnmergedTree = true).onFirst().bounds()
        val label = boundsOf("Hip-hop")
        assertTrue(label.top - 2f >= chip.top && label.bottom + 2f <= chip.bottom, "label $label in chip $chip")
    }

    @Test
    fun playbackRunsLeftToRightInARightToLeftLayout() = shell(1f, LayoutDirection.Rtl, 1400, 900) {
        shot("rtl")
        val start = boundsOf("0:00")
        val seek = ui.onNode(hasContentDescription("Seek")).bounds()
        val end = boundsOf("3:20")
        assertTrue(start.right <= seek.left && seek.right <= end.left, "0:00 $start, bar $seek, 3:20 $end")
        val previous = ui.onNode(hasContentDescription("Previous")).bounds()
        val next = ui.onNode(hasContentDescription("Next")).bounds()
        assertTrue(previous.right <= next.left, "Previous $previous, Next $next")
        assertTrue(ui.onNode(hasContentDescription("Mute")).bounds().right <= ui.onNode(hasContentDescription("Volume")).bounds().left)
        // The layout itself is still mirrored: the library is on the right.
        assertTrue(boundsOf("Your Library").left > 700f)
    }

    @Test
    fun aRightToLeftSliderGoesWhereItIsTapped() = shellShots(400.dp, 200.dp) {
        var value by mutableStateOf(0f)
        render {
            ShellTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.width(400.dp)) { ShellSlider(value, 0f..100f, 0, true, "Level", { value = it }, { value = it }) }
                }
            }
        }
        val slider = ui.onNode(hasContentDescription("Level"))
        slider.performMouseInput { click(Offset(width * 0.25f, height / 2f)) }
        idle()
        shot("rtl-slider")
        assertEquals(75f, value, 2f)
    }

    private fun ShotScope.page(fontScale: Float, direction: LayoutDirection, content: @Composable () -> Unit) = render { PageFrame(fontScale, direction) { content() } }

    @Test
    fun theMiniPlayerKeepsTheArtistWhole() = shellShots(411.dp, 300.dp) {
        page(2f, LayoutDirection.Ltr) { ShellMiniPlayer(MiniPlayerSlot(Modifier) {}) }
        shot("large-text-mini")
        val artist = boundsOf("Artist 0")
        // 56 dp tall, with the 2 dp progress line along its foot.
        assertTrue(artist.bottom <= 54f, "the artist ends at ${artist.bottom}")
    }

    @Test
    fun aSwipedMiniPlayerFollowsTheFinger() = shellShots(411.dp, 300.dp) {
        page(1f, LayoutDirection.Rtl) { ShellMiniPlayer(MiniPlayerSlot(Modifier) {}) }
        assertFollows("Song 0")
    }

    @Test
    fun aSwipedQueueRowFollowsTheFinger() = shellShots(411.dp, 300.dp) {
        page(1f, LayoutDirection.Rtl) { ShellTheme { SwipeToRemove(true, { false }) { Text("Row") } } }
        assertFollows("Row")
    }

    /** Drags [text] to the right and leaves the finger down: it must be further right than it was. */
    private fun ShotScope.assertFollows(text: String) {
        val node = ui.onAllNodes(hasText(text), useUnmergedTree = true).onFirst()
        val before = node.bounds().left
        node.performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(15f, 0f)) }
        }
        idle()
        val after = node.bounds().left
        assertTrue(after > before + 5f, "a drag to the right moved it from $before to $after")
        node.performTouchInput { up() }
        idle()
    }

    @Test
    fun backPointsTheOtherWayRightToLeft() {
        for ((name, content) in listOf<Pair<String, @Composable () -> Unit>>("album" to { ShellAlbumPage(fakeAlbumSlot()) }, "artist" to { ShellArtistPage(fakeArtistSlot()) })) {
            fun back(direction: LayoutDirection): PixelMap {
                lateinit var pixels: PixelMap
                shellShots(411.dp, 891.dp) {
                    page(1f, direction, content)
                    pixels = shot("back-$name-$direction", ui.onAllNodes(hasContentDescription("Back")).onFirst()).image.toPixelMap()
                }
                return pixels
            }
            val ltr = back(LayoutDirection.Ltr)
            val rtl = back(LayoutDirection.Rtl)
            // The leftmost bright pixel is the chevron's tip in one and the ends of its arms in the other.
            fun PixelMap.tipX(): Float {
                val lit = (0 until width).flatMap { x -> (0 until height).filter { y -> this[x, y].luminance() > 0.5f }.map { y -> x to y } }
                val middle = lit.filter { it.second in height / 2 - 1..height / 2 + 1 }.map { it.first }.average()
                return (middle - lit.map { it.first }.average()).toFloat()
            }
            assertTrue(ltr.tipX() < -1f, "$name left to right: ${ltr.tipX()}")
            assertTrue(rtl.tipX() > 1f, "$name right to left: ${rtl.tipX()}")
        }
    }

    @Test
    fun theLyricSweepRunsFromTheRightInHebrew() = shellShots(400.dp, 100.dp) {
        lateinit var hebrew: TextLayoutResult
        lateinit var english: TextLayoutResult
        render {
            val measurer = rememberTextMeasurer()
            hebrew = measurer.measure("שלום עולם", constraints = Constraints.fixedWidth(300))
            english = measurer.measure("hello there", constraints = Constraints.fixedWidth(300))
        }
        val (left, right) = assertNotNull(sweepSpan(hebrew, 0, 0f, 4f, 300f), "nothing lit half way through")
        assertTrue(left > 0f && right == 300f, "lit $left to $right")
        assertTrue(assertNotNull(sweepSpan(hebrew, 0, 4f, 6f, 300f)).second <= left + 1f, "the next word lights to the left of the first")
        val (from, to) = assertNotNull(sweepSpan(english, 0, 0f, 5f, 300f))
        assertTrue(from == 0f && to < 300f, "lit $from to $to")
    }

    @Test
    fun everyControlHasAName() {
        for ((name, content) in listOf<Pair<String, @Composable () -> Unit>>(
            "album" to { ShellAlbumPage(fakeAlbumSlot()) }, "artist" to { ShellArtistPage(fakeArtistSlot()) },
            "podcast" to { ShellPodcastPage(fakePodcastSlot()) }, "home" to { ShellHome(FakeHome().slot) }, "mini player" to { ShellMiniPlayer(MiniPlayerSlot(Modifier) {}) },
        )) {
            shellShots(411.dp, 891.dp) {
                page(1f, LayoutDirection.Ltr, content)
                assertNamed(name)
            }
        }
        shell(1f, LayoutDirection.Ltr, 1400, 900) {
            for (panel in DesktopPanel.entries) {
                onUi { ShellDesktop.panelState.show(panel) }
                assertNamed("desktop $panel")
            }
            clickTab("Explore")
            assertNamed("Explore")
            onUi { ShellInfinity.sheetOpen = true }
            assertNamed("the Infinity sheet")
        }
    }

    private fun ShotScope.assertNamed(where: String) {
        val controls = ui.onAllNodes(hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes()
        assertTrue(controls.isNotEmpty(), "$where has no controls")
        val unnamed = controls.filter { node ->
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            SemanticsActions.SetText !in node.config && said.all { it.isBlank() }
        }
        assertTrue(unnamed.isEmpty(), "$where: no name for the control at ${unnamed.map { it.boundsInRoot }}")
    }
}
