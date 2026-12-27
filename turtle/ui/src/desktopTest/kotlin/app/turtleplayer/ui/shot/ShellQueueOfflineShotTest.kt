@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellOfflineSource
import app.turtleplayer.ui.screens.ShellPlayerServices
import app.turtleplayer.ui.screens.ShellQueueList
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.cast.CastConnectionStatus
import com.metrolist.shared.cast.CastDevice
import com.metrolist.shared.cast.CastState
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import com.russhwolf.settings.MapSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the queue says about playing on without a connection: only what the stored files can answer for. */
class ShellQueueOfflineShotTest {
    private var previous: Settings? = null
    private val asked = mutableListOf<List<String>>()

    @BeforeTest
    fun reset() {
        resetShellState()
        FakePlayerPlatform.reset()
        previous = Settings.sharedOverrideForTest()
        Settings.replaceSharedForTest(Settings(MapSettings()))
    }

    @AfterTest
    fun cleanUp() {
        Settings.replaceSharedForTest(previous)
        FakePlayerPlatform.reset()
        resetShellState()
    }

    private fun connection(on: Boolean) = PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "", connected = on))

    /** The files answer that songs [stored] (by number) are on the device. */
    private fun stored(vararg stored: Int) {
        val ids = stored.mapTo(HashSet()) { "song-$it" }
        ShellOfflineSource.read = { songs ->
            asked += songs.map(SongItem::id)
            songs.map { it.id }.filterTo(HashSet()) { it in ids }
        }
    }

    private val services = ShellPlayerServices(
        lyrics = { emptyList() }, lyricsLoading = { false }, lyricsOffsetMs = { 0 }, ensureLyrics = {}, removeQueueIndex = null, addToPlaylist = {},
        share = null, download = null, isDownloaded = { false }, openArtist = {}, openAlbum = null, startSleepTimer = { _, _ -> }, cancelSleepTimer = {},
        sleepTimerActive = { false },
    )

    private fun ShotScope.queue(controller: FakePlaybackController, fontScale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr, tv: Boolean = false) {
        render {
            CompositionLocalProvider(LocalIsTv provides tv) {
                PageFrame(fontScale, direction, controller) {
                    ShellTheme { ShellQueueList(controller.state.value, controller, services, Modifier.fillMaxSize().padding(horizontal = 20.dp)) }
                }
            }
        }
        idle()
    }

    private fun ShotScope.count(words: String) = ui.onAllNodes(hasText(words), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ShotScope.pressable(label: String) = ui.onAllNodes(hasContentDescription(label) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()

    /** Six songs, the first playing: five are next. */
    private fun six(index: Int = 0) = FakePlaybackController(fakeQueue(6), index = index, playing = true)

    @Test
    fun aMixedQueueCountsWhatIsStoredAndShowsTheRestWhenAsked() = shellShots(411.dp, 891.dp) {
        stored(0, 1, 3)
        queue(six())
        // The playing song is not counted: five are next, and two of them are here.
        assertEquals(1, count("2 of 5 ready offline"))
        assertEquals(0, count("Needs a connection"), "the rows are marked before anyone asked")
        shot("queue-offline-mixed")
        click(ui.onAllNodes(hasContentDescription("2 of 5 ready offline") and hasClickAction()).onFirst())
        idle()
        assertEquals(3, count("Needs a connection"))
        shot("queue-offline-mixed-open")
        click(ui.onAllNodes(hasContentDescription("2 of 5 ready offline") and hasClickAction()).onFirst())
        idle()
        assertEquals(0, count("Needs a connection"))
    }

    @Test
    fun withNoConnectionTheRowsAreMarkedAtOnce() = shellShots(411.dp, 891.dp) {
        stored(1, 3)
        connection(false)
        queue(six())
        assertEquals(1, count("2 of 5 ready offline"))
        assertEquals(3, count("Needs a connection"))
        // Nothing can be downloaded now, so nothing offers to.
        assertEquals(0, ui.onAllNodes(hasText("Download the other", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        shot("queue-offline-disconnected")
        connection(true)
        idle()
        assertEquals(0, count("Needs a connection"), "still marked after the connection came back")
    }

    @Test
    fun aWholeQueueIsReadyAndAnEmptyAnswerIsSaidOnlyOffline() {
        shellShots(411.dp, 891.dp) {
            stored(1, 2, 3, 4, 5)
            queue(six())
            assertEquals(1, count("All 5 songs ready offline"))
            assertTrue(!pressable("All 5 songs ready offline"), "there is nothing to review")
            shot("queue-offline-all")
        }
        shellShots(411.dp, 891.dp) {
            stored()
            queue(six())
            assertEquals(0, ui.onAllNodes(hasText("ready offline", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
            connection(false)
            idle()
            assertEquals(1, count("You’re offline and nothing up next is on this device"))
            shot("queue-offline-none")
        }
        connection(true)
        shellShots(411.dp, 891.dp) {
            stored(5)
            queue(six(index = 4))
            assertEquals(1, count("Next song ready offline"))
        }
    }

    /** Files that can't be checked, or a queue that plays on another device, are nothing to make a promise about. */
    @Test
    fun nothingIsClaimedWithoutAnAnswer() {
        connection(false)
        shellShots(411.dp, 891.dp) {
            ShellOfflineSource.read = { null }
            queue(six())
            assertEquals(0, ui.onAllNodes(hasText("offline", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, count("Needs a connection"))
        }
        connection(true)
        asked.clear()
        shellShots(411.dp, 891.dp) {
            stored(1)
            val casting = six().apply { update { it.copy(castState = CastState(CastConnectionStatus.CONNECTED, CastDevice("tv", "TV", com.metrolist.shared.cast.CastProtocol.entries.first(), "", 0))) } }
            queue(casting)
            assertEquals(0, ui.onAllNodes(hasText("ready offline", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertTrue(asked.isEmpty(), "read the files for a queue that plays elsewhere")
        }
    }

    private val prepare = hasContentDescription("Get the queue ready for offline") and hasClickAction()

    private fun ShotScope.preparable() = ui.onAllNodes(prepare).fetchSemanticsNodes().isNotEmpty()

    /** Before the first download there is one small button, and the words only come with a press on it. */
    @Test
    fun aQueueWithNothingStoredCanBePrepared() = shellShots(411.dp, 891.dp) {
        stored()
        queue(six())
        assertEquals(0, ui.onAllNodes(hasText("offline", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        val button = ui.onAllNodes(prepare).onFirst()
        val bounds = button.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= 48f && bounds.height >= 48f, "$bounds")
        shot("queue-offline-zero")
        click(button)
        idle()
        assertEquals(1, count("Nothing ready offline yet"))
        assertEquals(0, count("Needs a connection"), "every row repeats what the line says")
        assertTrue(!preparable(), "the button stays next to what it opened")
        shot("queue-offline-zero-open")
        val all = ui.onAllNodes(hasText("Download all\u00a05") and hasClickAction()).onFirst()
        assertTrue(all.fetchSemanticsNode().boundsInRoot.height >= 48f, "too small to press: ${all.fetchSemanticsNode().boundsInRoot}")
        click(all)
        idle()
        assertEquals(listOf(List(5) { "song-${it + 1}" }), FakePlayerPlatform.handedOver.map { songs -> (songs as List<*>).map { (it as SongItem).id } })
        // The first one lands: from here on the line speaks for itself.
        stored(1)
        advance(61_000)
        idle()
        assertEquals(1, count("1 of 5 ready offline"))
        assertEquals(1, count("Download the other\u00a04"))
    }

    /** Unknown is not zero, and neither is a queue nothing can be downloaded for, a TV, or another device's. */
    @Test
    fun nothingOffersToPrepareWhatItCannot() {
        shellShots(411.dp, 891.dp) {
            ShellOfflineSource.read = { null }
            queue(six())
            assertTrue(!preparable(), "offered without knowing what is stored")
        }
        shellShots(411.dp, 891.dp) {
            stored()
            queue(FakePlaybackController(fakeQueue(6).map { it.copy(isLocal = true) }, index = 0, playing = true))
            assertTrue(!preparable(), "offered to download local files")
        }
        shellShots(960.dp, 540.dp) {
            stored()
            queue(six(), tv = true)
            assertTrue(!preparable(), "a TV offers downloads")
        }
        FakePlayerPlatform.deviceConnectActive = true
        asked.clear()
        shellShots(411.dp, 891.dp) {
            stored(1, 2)
            queue(six())
            assertTrue(!preparable())
            assertEquals(0, ui.onAllNodes(hasText("offline", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertTrue(asked.isEmpty(), "read this device's files for a queue another one plays")
            connection(false)
            idle()
            assertEquals(0, count("Needs a connection"))
        }
    }

    /** What is stored is checked when a song up next is asked for or done, not at every step of a long download. */
    @Test
    fun aLongDownloadDoesNotKeepReadingTheFiles() = shellShots(411.dp, 891.dp) {
        stored(1)
        queue(six())
        fun downloads(vararg states: Pair<String, String>) {
            onUi { Settings.shared.downloadQueueJson = states.joinToString(",", "[", "]") { (id, state) -> """{"song":{"id":"$id"},"state":"$state"}""" } }
            advance(200)
            idle()
        }
        val before = asked.size
        for (n in 1..20) downloads("other-$n" to "RUNNING", "other-${n + 1}" to "QUEUED")
        assertEquals(before, asked.size, "read the files for songs that aren't up next")
        downloads("song-2" to "QUEUED", "song-3" to "QUEUED")
        val queued = asked.size
        downloads("song-2" to "RUNNING", "song-3" to "QUEUED")
        downloads("song-2" to "RUNNING", "song-3" to "RUNNING")
        assertEquals(queued, asked.size, "read the files although nothing was finished")
        stored(1, 2)
        downloads("song-3" to "RUNNING")
        assertEquals(1, count("2 of 5 ready offline"), "a finished song isn't counted")
    }

    /** Files change behind the queue's back: an open queue looks again by itself. */
    @Test
    fun aFileThatGoesIsNoticed() = shellShots(411.dp, 891.dp) {
        stored(1, 2, 3, 4, 5)
        queue(six())
        assertEquals(1, count("All 5 songs ready offline"))
        stored(1, 2)
        advance(61_000)
        idle()
        assertEquals(1, count("2 of 5 ready offline"))
    }

    /** A TV only reads the line, and only once it matters. */
    @Test
    fun aTvSaysItOnlyWithoutAConnection() = shellShots(960.dp, 540.dp) {
        stored(1, 2)
        queue(six(), tv = true)
        assertEquals(0, count("2 of 5 ready offline"))
        connection(false)
        idle()
        assertEquals(1, count("2 of 5 ready offline"))
        assertTrue(!pressable("2 of 5 ready offline"), "a TV's line takes the remote's focus")
        shot("queue-offline-tv")
    }

    /** Before the first download and with the review open, on the narrowest phone and with twice the text size. */
    @Test
    fun preparingFitsLargeTextAndMirroredLayouts() {
        for (direction in LayoutDirection.entries) shellShots(320.dp, 891.dp) {
            stored()
            queue(six(), fontScale = 2f, direction = direction)
            shot("queue-offline-zero-large-$direction")
            val button = ui.onAllNodes(prepare).onFirst()
            val bounds = button.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= 20f && bounds.right <= 300f && bounds.height >= 48f, "$direction: $bounds")
            click(button)
            idle()
            shot("queue-offline-zero-large-open-$direction")
            val pill = ui.onAllNodes(hasText("Download all\u00a05"), useUnmergedTree = true).onFirst()
            val layouts = mutableListOf<TextLayoutResult>()
            pill.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val layout = layouts.single()
            for (line in 0 until layout.lineCount) {
                val words = layout.layoutInput.text.substring(layout.getLineStart(line), layout.getLineEnd(line, visibleEnd = true))
                assertTrue(words.any { it.isLetter() }, "$direction: the count stands alone in '$words'")
            }
        }
    }

    @Test
    fun itFitsLargeTextAndMirroredLayouts() {
        for (direction in LayoutDirection.entries) shellShots(320.dp, 891.dp) {
            stored(1, 3)
            queue(six(), fontScale = 2f, direction = direction)
            val line = ui.onAllNodes(hasContentDescription("2 of 5 ready offline") and hasClickAction()).onFirst()
            val bounds = line.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= 20f && bounds.right <= 300f && bounds.height >= 48f, "$direction: $bounds")
            click(line)
            idle()
            shot("queue-offline-large-$direction")
            assertEquals(1, count("2 of 5 ready offline"))
            assertTrue(count("Needs a connection") > 0)
            // English reads left to right in a mirrored layout too ("2 of 5", not "of 5 ... 2"), and sits on its right.
            for (words in listOf("2 of 5 ready offline", "Song 1", "5 SONGS · 15 MIN")) {
                val found = ui.onAllNodes(SemanticsMatcher("reads '$words'") { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace('\u00a0', ' ') == words } }, useUnmergedTree = true)
                val layouts = mutableListOf<TextLayoutResult>()
                found.onFirst().fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
                val layout = layouts.single()
                assertTrue(layout.getBoundingBox(0).left < layout.getBoundingBox(words.lastIndex).left, "$direction: \"$words\" is out of order")
                if (direction == LayoutDirection.Rtl) assertTrue(layout.getLineRight(0) >= layout.size.width - 1.5f, "\"$words\" left the right edge: ${layout.getLineRight(0)} of ${layout.size.width}")
            }
        }
    }
}
