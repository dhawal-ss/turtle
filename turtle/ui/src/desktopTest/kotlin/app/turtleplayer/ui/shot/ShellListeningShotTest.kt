@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.turtleplayer.bridge.ListeningSong
import app.turtleplayer.bridge.ListeningSummary
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.ListeningStats
import app.turtleplayer.events.ListeningStatsBuilder
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.ui.screens.ShellListeningPage
import app.turtleplayer.ui.screens.ShellListeningSource
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.turtle.StatisticsPageSlot
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DAY = ListeningWindow.DAY_MS
private const val NOW = 1_700_000_000_000L

/**
 * The listening page drawn headless, as the statistics route draws it. The figures come from the real
 * aggregator over made-up plays; only the source and playback are fakes.
 */
class ShellListeningShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    private fun play(
        id: String,
        title: String,
        artist: String,
        atMs: Long,
    ) = PlayEvent(
        track = TrackMeta(TrackKey.youtube(id), title, listOf(artist), album = "Record", durationMs = 200_000, youtubeId = id),
        // One play per session, so the longest session is one song and does not read the same as the total.
        sessionId = "s-$id-$atMs",
        position = 0,
        surface = Surface.SHELF,
        startReason = StartReason.TAPPED,
        endReason = EndReason.COMPLETED,
        startedAtMs = atMs,
        msPlayed = 180_000,
        durationMs = 200_000,
        source = EventSource.LOCAL,
        labelVersion = PlayEvent.LABEL_VERSION,
    )

    private fun summary(window: ListeningWindow): ListeningSummary {
        val builder = ListeningStatsBuilder(window, NOW, { it.floorDiv(DAY) }, LocalTimeResolver.fixedOffset())
        builder.add((1..12).map { play("top", "Top Song", "First Artist", NOW - (it % 7 + 1) * DAY) })
        builder.add((1..2).map { play("second", "Second Song", "Other Artist", NOW - it * DAY) })
        // Five quick skips, so the page has twenty labelled plays and a rate worth showing.
        builder.add(
            (1..5).map {
                play("skipped", "Skipped Over", "Pushed Artist", NOW - DAY).copy(msPlayed = 4_000, endReason = EndReason.SKIPPED)
            },
        )
        // One song that only imported history knows: no id, so the page cannot play it.
        builder.add(
            listOf(
                play("x", "Imported Song", "Third Artist", NOW - DAY)
                    .let { it.copy(track = it.track.copy(key = TrackKey.fromMeta("Third Artist", "Imported Song"), youtubeId = null)) },
            ),
        )
        val stats: ListeningStats = builder.build(newArtists = 2)
        val songs =
            stats.topTracks.map { top ->
                val id = top.track.youtubeId
                ListeningSong(
                    top,
                    id?.let {
                        SongItem(
                            id = it,
                            title = top.track.title,
                            thumbnail = null,
                            artists = listOf(ArtistTiny(null, top.track.primaryArtist)),
                            album = null,
                            duration = 200,
                        )
                    },
                )
            }
        return ListeningSummary(stats, songs)
    }

    @Test
    fun drawsTheSummaryAndAsksForAnotherPeriodWhenOneIsChosen() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource { summary(it) }
            val controller = FakePlaybackController(queue = emptyList())
            onUi { ShellListeningSource.source = source }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = {}, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }

            // The page opens on the four-week period and asks for exactly that one.
            assertEquals(listOf(ListeningWindow.FOUR_WEEKS to false), source.loads)
            ui.onNodeWithText("Your listening").assertIsDisplayed()
            ui.onNodeWithText("Listening time").assertIsDisplayed()
            // Fifteen whole songs of three minutes and five four-second skips: 45 minutes, under an
            // hour, so minutes alone.
            ui.onNodeWithText("45 min").assertIsDisplayed()
            // Screen readers can jump to the title, and the periods are tabs.
            ui.onNode(hasText("Your listening") and isHeading()).assertExists()
            ui.onNode(hasText("All time") and hasRole(Role.Tab)).assertExists()

            // Choosing another period asks for that one, while the chips are still in view.
            ui.onNodeWithText("All time").performClick()
            ui.waitForIdle()
            assertEquals(ListeningWindow.ALL to false, source.loads.last())
            ui.onNodeWithText("Your listening").assertIsDisplayed()

            // Further down: a figure upstream's page cannot show, then the top songs themselves.
            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasText("New artists"))
            ui.onNodeWithText("New artists").assertIsDisplayed()
            // Five of twenty labelled plays skipped. The percentage format reads as one sign, not two.
            ui.onNodeWithText("25%").assertIsDisplayed()
            ui.onNodeWithText("75%").assertIsDisplayed()
            // The section titles are headings; Play is an action, so a button with a 48 dp target (this
            // page draws in phone mode), not a tab.
            page.performScrollToNode(hasText("Top songs"))
            ui.onNode(hasText("Top songs") and isHeading()).assertExists()
            val play = ui.onNode(hasText("Play") and hasRole(Role.Button))
            play.assertExists()
            ui.onAllNodes(hasText("Play") and hasRole(Role.Tab)).assertCountEquals(0)
            assertTrue(play.getUnclippedBoundsInRoot().height >= 48.dp, "Play is under 48 dp tall")
            page.performScrollToNode(hasText("Top Song"))
            // The row carries its rank, its artist and how many plays it got.
            ui.onNode(hasText("Top Song").and(hasText("12 plays")).and(hasText("First Artist"))).assertIsDisplayed()
            // The song that was only ever skipped past is not one of the listener's top songs.
            assertEquals(0, ui.onAllNodes(hasText("Skipped Over")).fetchSemanticsNodes().size)
        }

    @Test
    fun aTopSongPlaysTheWholeTopListFromThatSong() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource { summary(it) }
            val controller = FakePlaybackController(queue = emptyList())
            onUi { ShellListeningSource.source = source }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }

            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Second Song"))
            ui.onNodeWithText("Second Song").performClick()
            ui.waitForIdle()

            val queue = controller.state.value.queue
            assertEquals(listOf("top", "second"), queue.map { it.id }, "only the songs something can play reach the queue")
            assertEquals(
                "second",
                controller.state.value.currentSong
                    ?.id,
            )
            // The song imported history alone knows is still listed, just not playable.
            assertTrue(ui.onAllNodes(hasText("Imported Song")).fetchSemanticsNodes().isNotEmpty())
        }

    @Test
    fun removingATopSongAsksFirstAndThenForgetsItByIdentity() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource { summary(it) }
            val controller = FakePlaybackController(queue = emptyList())
            onUi { ShellListeningSource.source = source }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }
            val identity =
                summary(ListeningWindow.FOUR_WEEKS)
                    .stats.topTracks
                    .first()
                    .identity
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Top Song"))
            // Rank 1 comes first: Top Song's own button.
            val removeTop = { ui.onAllNodes(hasContentDescription("Remove from your listening"))[0].performClick() }

            // Cancel deletes nothing.
            removeTop()
            ui.waitForIdle()
            ui.onNodeWithText("Remove from your listening?").assertIsDisplayed()
            ui.onNodeWithText("Cancel").performClick()
            ui.waitForIdle()
            assertTrue(source.forgets.isEmpty())
            assertEquals(0, ui.onAllNodes(hasText("Remove from your listening?")).fetchSemanticsNodes().size)

            // Remove forgets the song by the identity its plays are grouped under, then reloads the period.
            removeTop()
            ui.waitForIdle()
            ui.onNodeWithText("Remove").performClick()
            ui.waitForIdle()
            assertEquals(listOf(identity), source.forgets)
            assertEquals(listOf(setOf(TrackKey.youtube("top").value)), source.forgetKeys)
            assertEquals(ListeningWindow.FOUR_WEEKS to true, source.loads.last())
        }

    @Test
    fun aRemovalThatFinishesAfterAnotherPeriodWasChosenReloadsThatPeriod() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource { summary(it) }
            val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
            source.forgetHold = hold
            val controller = FakePlaybackController(queue = emptyList())
            onUi { ShellListeningSource.source = source }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Top Song"))
            ui.onAllNodes(hasContentDescription("Remove from your listening"))[0].performClick()
            ui.waitForIdle()
            ui.onNodeWithText("Remove").performClick()
            ui.waitForIdle()

            // The removal is still running when the listener picks another period.
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("All time"))
            ui.onNodeWithText("All time").performClick()
            ui.waitForIdle()
            hold.complete(Unit)
            ui.waitUntil(timeoutMillis = 5_000) { source.loads.last().second }

            assertEquals(ListeningWindow.ALL to true, source.loads.last())
            ui.onNodeWithText("Your listening").assertIsDisplayed()
        }
}
