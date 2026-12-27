@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.ui.components.FittedText
import app.turtleplayer.ui.components.MixCard
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.screens.EpisodeCard
import app.turtleplayer.ui.screens.ShellAlbumPage
import app.turtleplayer.ui.screens.ShellArtistPage
import app.turtleplayer.ui.screens.ExploreEntry
import app.turtleplayer.ui.screens.RouteAnchor
import app.turtleplayer.ui.screens.ShellExplorePage
import app.turtleplayer.ui.screens.ShellHome
import app.turtleplayer.ui.screens.ShellNowPlaying
import app.turtleplayer.ui.screens.ShellPodcastPage
import app.turtleplayer.ui.screens.ShellSettingsScreen
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsPlatform
import com.metrolist.shared.ui.settings.SharedSettingsHost
import com.metrolist.shared.ui.settings.SharedSettingsScreen
import com.russhwolf.settings.MapSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings, the full-screen player, the TV and podcast episodes with text at twice the size and laid out right to left. */
class ShellLargeTextScreensShotTest {
    private var previous: Settings? = null

    @BeforeTest
    fun reset() {
        resetShellState()
        previous = Settings.sharedOverrideForTest()
        Settings.replaceSharedForTest(Settings(MapSettings()))
        TurtleUiSlots.settingsScreen = { ShellSettingsScreen(it) }
    }

    @AfterTest
    fun cleanUp() {
        TurtleUiSlots.settingsScreen = null
        Settings.replaceSharedForTest(previous)
        resetShellState()
    }

    private val ltr = LayoutDirection.Ltr
    private val rtl = LayoutDirection.Rtl

    private fun ShotScope.settings(fontScale: Float, direction: LayoutDirection, page: SettingsPageId? = null) = render {
        PageFrame(fontScale, direction) { SharedSettingsScreen(SharedSettingsHost(SettingsPlatform.ANDROID, onClose = {}, initialPage = page)) }
    }

    private fun ShotScope.player(kind: String, fontScale: Float, direction: LayoutDirection = ltr, tv: Boolean = false) {
        val player = PhonePlayerFixture(kind)
        render { CompositionLocalProvider(LocalIsTv provides tv) { PageFrame(fontScale, direction, player.controller) { ShellNowPlaying(player.slot) } } }
        idle()
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun ShotScope.control(name: String) = ui.onAllNodes(hasContentDescription(name) and hasClickAction()).onFirst()

    private fun ShotScope.text(words: String) = ui.onAllNodes(hasText(words), useUnmergedTree = true).onFirst()

    /** Text that reads [words]; numbers are glued to their units with no-break spaces, which read the same. */
    private fun spelled(words: String) = SemanticsMatcher("reads '$words'") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace('\u00a0', ' ') == words }
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    /** The words of [words] stand whole: none is split between two lines, and nothing is cut off. */
    private fun ShotScope.assertWhole(words: String) {
        val found = ui.onAllNodes(spelled(words), useUnmergedTree = true)
        val count = found.fetchSemanticsNodes().size
        assertTrue(count > 0, "\"$words\" is not on screen")
        for (i in 0 until count) {
            val layout = found[i].layout()
            val split = (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }.filter { words[it - 1].isLetterOrDigit() && words.getOrNull(it)?.isLetterOrDigit() == true }
            assertTrue(split.isEmpty(), "\"$words\" is split after ${split.map { words.take(it) }}")
            val last = layout.lineCount - 1
            assertTrue(layout.getLineEnd(last) == words.length && !layout.isLineEllipsized(last), "\"$words\" is cut short in ${layout.size}")
        }
    }

    /** The words on screen that are split between two lines, with where. */
    private fun ShotScope.splitWords(where: String): List<String> =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!(results)
            results.flatMap { layout ->
                val text = layout.layoutInput.text.text
                (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }
                    .filter { it in 1 until text.length && text[it - 1].isLetterOrDigit() && text[it].isLetterOrDigit() }
                    .map { "$where: '${text.take(it).takeLast(12)}|${text.drop(it).take(12)}'" }
            }
        }

    /** Home's cards are narrow: long words used to break in the middle, "Rediscover" even at the normal text size. */
    @Test
    fun wordsOnHomeCardsStayWhole() {
        val split = mutableListOf<String>()
        for (width in listOf(320, 360, 411)) for (direction in LayoutDirection.entries) for (scale in listOf(1f, 1.8f, 2f)) {
            shellShots(width.dp, 891.dp) {
                render { PageFrame(scale, direction) { ShellHome(remember { FakeHome() }.slot) } }
                idle()
                shot("large-text-home-$width-$direction-$scale")
                split += splitWords("home $width $direction $scale")
            }
            shellShots(width.dp, 891.dp) {
                render {
                    PageFrame(scale, direction) {
                        ShellTheme { Column {
                            for (title in listOf("Rediscover", "Concentration", "Late-night listening", "Throwback")) {
                                MixCard(title, "Gypsy Quartet and more", null, Color(0xFF3E6FD8), {}, {}, Modifier.width(142.dp))
                            }
                        } }
                    }
                }
                idle()
                shot("large-text-mix-card-$width-$direction-$scale")
                split += splitWords("mix card $width $direction $scale")
            }
        }
        assertEquals(emptyList(), split)
    }

    /** Large text had a third of a small phone's width and pushed the rest of Home off the screen. */
    @Test
    fun theInfinityCardLeavesRoomForTheRestOfHome() {
        val heights = mutableListOf<String>()
        val tooTall = mutableListOf<String>()
        for (width in listOf(320, 360, 411)) for (direction in LayoutDirection.entries) for (scale in listOf(1f, 1.3f, 1.8f, 2f)) {
            shellShots(width.dp, 891.dp) {
                render { PageFrame(scale, direction) { ShellHome(remember { FakeHome() }.slot) } }
                idle()
                val where = "$width $direction $scale"
                ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Play Infinity Mix"))
                idle()
                val card = ui.onAllNodes(hasText("Tune the mix", substring = true) and hasClickAction()).onFirst()
                card.performScrollTo()
                idle()
                shot("infinity-card-$width-$direction-$scale")
                val box = card.bounds()
                val button = ui.onNode(hasContentDescription("Play Infinity Mix")).bounds()
                heights += "$where: ${box.height.toInt()}"
                if (box.height > 300) tooTall += heights.last()
                assertTrue(button.width >= 48 && button.height >= 48, "$where: Play is $button")
                assertTrue(box.contains(button.center), "$where: Play is outside the card")
                assertTrue(if (direction == ltr) button.center.x > width / 2 else button.center.x < width / 2, "$where: Play is at $button")
                assertUsable("Home $where")
            }
        }
        println("INFINITY " + heights.joinToString("; "))
        assertEquals(emptyList(), tooTall)
    }

    private fun SemanticsNode.said() = (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")

    /** Every control in view has a name and, on a phone, 48 dp to touch. Material's sliders are 44 dp tall; only their names are checked. */
    private fun ShotScope.assertUsable(where: String) {
        val inView = ui.onAllNodes(hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes().filter {
            it.boundsInRoot.height >= it.size.height - 1 && it.boundsInRoot.width >= it.size.width - 1 && it.size.height > 0
        }
        assertTrue(inView.isNotEmpty(), "$where has no controls")
        val unnamed = inView.filter { it.said().isBlank() && SemanticsActions.SetText !in it.config }
        assertTrue(unnamed.isEmpty(), "$where: no name for the control at ${unnamed.map { it.boundsInRoot }}")
        val small = inView.filter { SemanticsActions.OnClick in it.config && SemanticsActions.SetText !in it.config }.filter { it.touchBoundsInRoot.width < 47.5f || it.touchBoundsInRoot.height < 47.5f }
        assertTrue(small.isEmpty(), "$where: too small to touch: ${small.map { "${it.said()} ${it.touchBoundsInRoot}" }}")
    }

    @Test
    fun settingsPagesReadAtTwiceTheSize() {
        for (direction in LayoutDirection.entries) {
            for (page in listOf(null, SettingsPageId.PLAYER_ARTWORK, SettingsPageId.PLAYER, SettingsPageId.ABOUT)) {
                shellShots(411.dp, 1600.dp) {
                    settings(2f, direction, page)
                    shot("large-text-settings-${page ?: "home"}-$direction")
                    when (page) {
                        null -> assertWhole("Settings")
                        SettingsPageId.PLAYER_ARTWORK -> assertWhole("Recommendations")
                        else -> Unit
                    }
                    // The dial's stops sit a shade smaller until chosen; they are measured on their own.
                    if (page != SettingsPageId.PLAYER_ARTWORK) assertUsable("Settings ${page ?: "home"}")
                    val back = ui.onAllNodes(hasContentDescription("Back")).onFirst().bounds()
                    assertTrue(if (direction == ltr) back.left < 100f else back.right > 311f, "Back is at $back")
                }
            }
        }
    }

    @Test
    fun paletteNamesStayWhole() = shellShots(411.dp, 1600.dp) {
        settings(2f, ltr, SettingsPageId.APPEARANCE)
        shot("large-text-settings-palettes")
        listOf("Catppuccin", "Tokyo Night", "Everforest").forEach { assertWhole(it) }
        assertUsable("Settings, Theme")
    }

    @Test
    fun theDialsTwoSharesStayApart() = shellShots(411.dp, 1700.dp) {
        settings(2f, ltr, SettingsPageId.PLAYER_ARTWORK)
        val familiar = ui.onAllNodes(hasText("favourites", substring = true) and hasText("Aim", substring = true), useUnmergedTree = true).onFirst().bounds()
        val new = ui.onAllNodes(hasText("% new", substring = true), useUnmergedTree = true).onFirst()
        assertTrue(new.bounds().left >= familiar.right + 8f || new.bounds().top >= familiar.bottom, "$familiar runs into ${new.bounds()}")
        assertEquals(1, new.layout().lineCount, "the share of new music is broken over two lines")
    }

    @Test
    fun aSettingsChoiceOpensWhereItIsPressed() {
        for (direction in LayoutDirection.entries) {
            shellShots(411.dp, 891.dp) {
                settings(2f, direction, SettingsPageId.PLAYER)
                val row = ui.onAllNodes(hasClickAction() and hasText("Audio quality")).onFirst()
                row.performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }
                idle()
                shot("large-text-settings-choice-$direction", ui.onAllNodes(isPopup()).onLast())
                // The test window is far wider than the phone page in it, so only the left edge can be checked here.
                val choice = ui.onAllNodes(hasText("Auto") and hasClickAction()).onLast().bounds()
                assertTrue(choice.left >= 0f && choice.width > 280f && 205f in choice.left - 8f..choice.right + 8f, "the choices are at $choice")
            }
        }
    }

    @Test
    fun thePhonePlayerKeepsEveryControlInReach() {
        for (direction in LayoutDirection.entries) for (kind in listOf("music", "infinity", "episode")) for ((w, h) in listOf(411 to 891, 411 to 740, 360 to 640, 800 to 360)) {
            shellShots(w.dp, h.dp) {
                player(kind, 2f, direction)
                shot("large-text-player-$kind-${w}x$h-$direction")
                val names = buildList {
                    addAll(listOf("Minimize player", "More options", "Shuffle", "Previous", if (kind == "infinity") "Pause" else "Play", "Next", "Repeat", "Connect to a device", "Queue"))
                    if (kind == "infinity") add("ALL NEW")
                    if (kind == "episode") addAll(listOf("Back 15 seconds", "Playback speed", "Forward 30 seconds", "Sleep timer"))
                }
                for (name in names) {
                    val node = control(name)
                    runCatching { node.performScrollTo() }
                    idle()
                    val shown = node.fetchSemanticsNode()
                    assertTrue(shown.size.height > 0 && shown.boundsInRoot.height >= shown.size.height * 0.95f, "$kind $w x $h: $name can't be brought into view, ${shown.boundsInRoot} of ${shown.size}")
                }
            }
        }
    }

    @Test
    fun theArtIsNeverSquashedByLargeText() = shellShots(411.dp, 700.dp) {
        player("infinity", 2f)
        text("TUNE THE MIX").assertIsDisplayed()
        shot("large-text-player-infinity-411x700")
        val art = control("Minimize player").bounds().bottom..text("Song 0").bounds().top
        // The layout's own rule: under 160 dp (and 16 above and below it) the page scrolls instead.
        assertTrue(art.endInclusive - art.start >= 192f, "${art.endInclusive - art.start} dp left for the art")
    }

    @Test
    fun playbackControlsStayLeftToRightWhileTheRestMirrors() {
        for (scale in listOf(1f, 2f)) {
            shellShots(411.dp, 891.dp) {
                player("episode", scale, rtl)
                shot("rtl-player-$scale")
                assertUsable("the player")
                val order = listOf("Shuffle", "Previous", "Play", "Next", "Repeat").map { control(it).bounds() }
                assertTrue(order.zipWithNext().all { (a, b) -> a.right <= b.left }, "the transport runs $order")
                assertTrue(control("Back 15 seconds").bounds().right <= control("Forward 30 seconds").bounds().left)
                assertTrue(text("0:00").bounds().right <= text("3:20").bounds().left)
                assertTrue(control("Minimize player").bounds().left > control("More options").bounds().right)
                assertTrue(control("Connect to a device").bounds().left > control("Queue").bounds().right)
            }
        }
    }

    @Test
    fun theSecondsStayInsideTheirSkipButton() = shellShots(411.dp, 891.dp) {
        player("episode", 2f)
        for (seconds in listOf("15", "30")) {
            val drawn = ui.onAllNodes(hasText(seconds), useUnmergedTree = true).onFirst().bounds()
            // The arrow around them is 30 dp across, about 18 inside.
            assertTrue(drawn.width <= 18f, "$seconds is ${drawn.width} wide in an 18 dp ring")
        }
    }

    @Test
    fun theMoreMenuScrollsToItsEnd() {
        for (scale in listOf(1f, 2f)) {
            shellShots(360.dp, 640.dp) {
                player("music", scale)
                click("More options")
                shot("large-text-more-$scale")
                val last = control("Never play Artist 0")
                runCatching { last.performScrollTo() }
                idle()
                shot("large-text-more-end-$scale")
                val row = last.fetchSemanticsNode()
                assertTrue(row.size.height >= 48 && row.boundsInRoot.height >= row.size.height && row.boundsInRoot.bottom <= 640f, "the last row shows ${row.boundsInRoot} of ${row.size}")
                assertWhole("Don't learn from this song")
            }
        }
    }

    private fun ShotScope.click(name: String) = onUi { control(name).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!() }

    @Test
    fun lyricsQueueAndSheetsAreUsable() {
        for (direction in LayoutDirection.entries) for (surface in listOf("Lyrics", "Queue", "More options", "Connect to a device")) {
            shellShots(411.dp, 891.dp) {
                player("music", 2f, direction)
                click(surface)
                shot("large-text-player-${surface.substringBefore(' ')}-$direction")
                assertUsable(surface)
            }
        }
    }

    @Test
    fun theTvPlayerKeepsEveryControlInReach() {
        for (direction in LayoutDirection.entries) for (kind in listOf("music", "infinity", "episode")) {
            shellShots(960.dp, 540.dp) {
                player(kind, 2f, direction, tv = true)
                shot("large-text-tv-player-$kind-$direction")
                val names = listOf(if (kind == "infinity") "Pause" else "Play", "Previous", "Next", "Shuffle", "Repeat", "Queue") +
                    if (kind == "episode") listOf("Back 15 seconds", "Playback speed", "Forward 30 seconds", "Sleep timer") else emptyList()
                for (name in names) {
                    onUi { control(name).fetchSemanticsNode().config[SemanticsActions.RequestFocus].action!!() }
                    val node = control(name).fetchSemanticsNode()
                    assertTrue(node.config[SemanticsProperties.Focused], "$name does not take focus")
                    assertTrue(node.size.height >= 32 && node.boundsInRoot.height >= node.size.height - 1, "$kind: $name shows ${node.boundsInRoot} of ${node.size}")
                }
                shot("large-text-tv-player-$kind-$direction-end")
            }
        }
    }

    private fun ShotScope.focused(): Rect? = ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    @Test
    fun theRemoteGoesBetweenTheRailAndThePageBothWays() {
        for (scale in listOf(1f, 2f)) for (direction in LayoutDirection.entries) {
            val pages = listOf<Pair<String, @Composable () -> Unit>>(
                "home" to { ShellHome(remember { FakeHome() }.slot) }, "album" to { ShellAlbumPage(remember { fakeAlbumSlot() }) },
                "artist" to { ShellArtistPage(remember { fakeArtistSlot() }) }, "settings" to { SharedSettingsScreen(SharedSettingsHost(SettingsPlatform.ANDROID, onClose = {})) },
            )
            for ((name, page) in pages) shellShots(960.dp, 540.dp) {
                val where = "$name $direction"
                lateinit var focus: FocusManager
                render {
                    CompositionLocalProvider(LocalIsTv provides true) {
                        PageFrame(scale, direction) {
                            focus = LocalFocusManager.current
                            TvFrame(page)
                        }
                    }
                }
                idle()
                // The rail is on the left, or on the right when the layout is mirrored.
                val toPage = if (direction == ltr) FocusDirection.Right else FocusDirection.Left
                val toRail = if (direction == ltr) FocusDirection.Left else FocusDirection.Right
                fun onRail() = focused()?.let { if (direction == ltr) it.right <= 112f else it.left >= 848f } ?: error("$where: nothing has focus")
                onUi { ShellTv.rail.requestFocus() }
                shot("tv-rail-$name-$direction-$scale")
                assertTrue(onRail(), "$where: the rail did not take focus")
                onUi { focus.moveFocus(toRail) }
                assertTrue(onRail(), "$where: focus left past the rail")
                onUi { focus.moveFocus(toPage) }
                shot("tv-page-$name-$direction-$scale")
                assertTrue(!onRail(), "$where: the remote can't get into the page")
                onUi { focus.moveFocus(FocusDirection.Down) }
                assertTrue(!onRail(), "$where: Down left the page for the rail")
                repeat(6) { if (!onRail()) onUi { focus.moveFocus(toRail) } }
                assertTrue(onRail(), "$where: the remote can't get back to the rail")
            }
        }
    }

    @Test
    fun theArrowKeysCrossFromTheRailTowardsThePage() {
        for (direction in LayoutDirection.entries) shellShots(960.dp, 540.dp) {
            render { CompositionLocalProvider(LocalIsTv provides true) { PageFrame(1f, direction) { TvFrame { ShellAlbumPage(remember { fakeAlbumSlot() }) } } } }
            idle()
            onUi { ShellTv.rail.requestFocus() }
            val rail = focused()
            fun press(key: Key) {
                ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).onFirst().performKeyInput { pressKey(key) }
                idle()
            }
            press(if (direction == ltr) Key.DirectionLeft else Key.DirectionRight)
            assertEquals(rail, focused(), "$direction: the arrow away from the page moved focus")
            press(if (direction == ltr) Key.DirectionRight else Key.DirectionLeft)
            assertEquals(control("Play").bounds(), focused(), "$direction: the arrow towards the page did not reach it")
        }
    }

    @Test
    fun pageTitlesKeepTheirWordsWhole() {
        val pages = listOf<Triple<String, String, @Composable () -> Unit>>(
            Triple("artist", "Kammerorchester", { ShellArtistPage(fakeArtistSlot("Kammerorchester")) }),
            Triple("album", "Donaudampfschifffahrt Suite", { ShellAlbumPage(fakeAlbumSlot(title = "Donaudampfschifffahrt Suite")) }),
            Triple("explore", "Wander off.", { ShellTheme { ShellExplorePage(remember { FakeHome() }.slot, remember { ExploreEntry(RouteAnchor<Any>(0, listOf(0))) }) } }),
            Triple("podcast", "Long Conversations", { ShellPodcastPage(fakePodcastSlot()) }),
        )
        for ((name, title, page) in pages) shellShots(411.dp, 891.dp) {
            render { PageFrame(2f, ltr) { page() } }
            shot("large-text-title-$name")
            assertWhole(title)
        }
    }

    /** Moving by headings finds the title itself, with the words in it, at every text size. */
    @Test
    fun pageTitlesStayHeadings() {
        for (scale in listOf(1f, 2f)) shellShots(411.dp, 891.dp) {
            render { PageFrame(scale, ltr) { ShellTheme { ShellExplorePage(remember { FakeHome() }.slot, remember { ExploreEntry(RouteAnchor<Any>(0, listOf(0))) }) } } }
            text("Wander off.").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        }
    }

    /** At the normal text size a title is the plain text it always was, whatever its words. */
    @Test
    fun titlesAreLeftAloneAtTheNormalSize() = shellShots(200.dp, 200.dp) {
        val style = TextStyle(fontSize = 40.sp, lineHeight = 44.sp)
        render { FittedText("Schwarzwaldorchester", style, Color.White) }
        assertEquals(40.sp, text("Schwarzwaldorchester").layout().layoutInput.style.fontSize)
    }

    @Test
    fun theRailsLabelsStayWhole() = shellShots(960.dp, 540.dp) {
        render { CompositionLocalProvider(LocalIsTv provides true) { PageFrame(2f, ltr) { TvFrame { SharedSettingsScreen(SharedSettingsHost(SettingsPlatform.ANDROID, onClose = {})) } } } }
        shot("large-text-tv-rail")
        listOf("Home", "Search", "Library", "Explore", "Settings").forEach { assertWhole(it) }
    }

    @Test
    fun settingsBesideThePageNamesItsPagesWhole() = shellShots(960.dp, 540.dp) {
        render { CompositionLocalProvider(LocalIsTv provides true) { PageFrame(2f, ltr) { TvFrame { SharedSettingsScreen(SharedSettingsHost(SettingsPlatform.ANDROID, onClose = {})) } } } }
        listOf("Theme", "Recommendations", "Playback & audio", "Content & language").forEach { assertWhole(it) }
    }

    @Test
    fun episodeRowsSayEverythingAtTwiceTheSize() = withEpisodeDatabase {
        for (direction in LayoutDirection.entries) shellShots(411.dp, 1300.dp) {
            render { PageFrame(2f, direction) { ShellPodcastPage(fakePodcastSlot(fakeEpisodes())) } }
            shot("large-text-episodes-$direction")
            assertUsable("a podcast")
            assertWhole("12 Dec 2026 · 1 h 12 min")
            assertWhole("5 Dec 2026 · 42 min")
            val cover = control("Half heard").bounds()
            val more = ui.onAllNodes(hasContentDescription("More")).onLast().bounds()
            assertTrue(if (direction == ltr) more.center.x > cover.center.x else more.center.x < cover.center.x, "More is at $more")
            ui.onAllNodes(hasScrollToIndexAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 900f) }
            shot("large-text-episodes-$direction-end")
            assertWhole("21 Nov 2026 · 15 min")
        }
    }

    @Test
    fun episodeCardsAreUsable() {
        for (direction in LayoutDirection.entries) shellShots(411.dp, 500.dp) {
            val home = FakeHome()
            render {
                PageFrame(2f, direction) {
                    ShellTheme {
                        Column {
                            episodeSongs().forEach {
                                EpisodeCard(it, episodeSongs(), home.slot, false, Modifier)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
            shot("large-text-episode-cards-$direction")
            assertUsable("the episode cards")
            assertWhole("52 min left")
        }
    }
}
