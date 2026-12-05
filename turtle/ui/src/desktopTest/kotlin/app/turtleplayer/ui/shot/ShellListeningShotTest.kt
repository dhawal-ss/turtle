@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.turtleplayer.bridge.FindSong
import app.turtleplayer.bridge.ListeningFinds
import app.turtleplayer.bridge.ListeningCalendarState
import app.turtleplayer.bridge.ListeningPageLink
import app.turtleplayer.bridge.ListeningSong
import app.turtleplayer.bridge.ListeningSummary
import app.turtleplayer.bridge.MonthTotal
import app.turtleplayer.bridge.OnThisDayYear
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.EventSource
import app.turtleplayer.events.ListeningCalendar
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningStats
import app.turtleplayer.events.ListeningStatsBuilder
import app.turtleplayer.events.ListeningTrack
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalDay
import app.turtleplayer.events.LocalTimeResolver
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.taste.Find
import app.turtleplayer.taste.FindSource
import app.turtleplayer.taste.FindTally
import app.turtleplayer.taste.FindsReport
import app.turtleplayer.ui.screens.ShellFindsSaver
import app.turtleplayer.ui.screens.ShellListeningPage
import app.turtleplayer.ui.screens.ShellListeningSource
import app.turtleplayer.ui.screens.ShellQueue
import app.turtleplayer.ui.screens.rememberMixSaver

import app.turtleplayer.ui.screens.ShellTasteSource
import app.turtleplayer.bridge.TasteClusterUi
import app.turtleplayer.bridge.TasteClustersState
import app.turtleplayer.bridge.TasteClustersStatus
import app.turtleplayer.bridge.TasteSample
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.events.range
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.turtle.StatisticsPageSlot
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Navigator
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DAY = ListeningWindow.DAY_MS

/** 14 November 2023, 22:13 UTC. */
private const val NOW = 1_700_000_000_000L
private val FOUR_WEEKS = ListeningPeriod.Rolling(ListeningWindow.FOUR_WEEKS)

/**
 * The listening page drawn headless, as the statistics route draws it. The figures come from the real
 * aggregator over made-up plays; only the source, playback and navigation are fakes.
 */
class ShellListeningShotTest {
    // Headless tests have no player platform, so Save as playlist gets a stand-in or none.
    @BeforeTest
    fun reset() {
        resetShellState()
        ShellFindsSaver.saver = { null }
    }

    @AfterTest
    fun cleanUp() {
        resetShellState()
        ShellFindsSaver.saver = { rememberMixSaver() }
    }

    /** [count] kept finds (the first three from Infinity and saved, then one from Weekly discovery, played again) of 12 tried. */
    private fun finds(count: Int): ListeningFinds {
        val sources = listOf(FindSource.INFINITY, FindSource.INFINITY, FindSource.INFINITY, FindSource.WEEKLY_DISCOVERY).take(count)
        val kept =
            sources.mapIndexed { i, source ->
                Find(
                    identity = TrackKey.fromMeta("Finder $i", "Find $i"),
                    track = TrackMeta(TrackKey.youtube("find$i"), "Find $i", listOf("Finder $i"), durationMs = 200_000, youtubeId = "find$i"),
                    source = source,
                    firstHeardAtMs = NOW - (i + 1) * DAY,
                    saved = source == FindSource.INFINITY,
                    replayed = source != FindSource.INFINITY,
                    heardPlays = 2,
                )
            }
        val bySource =
            kept.groupBy { it.source }.mapValues { (source, f) -> FindTally(tried = if (source == FindSource.INFINITY) 8 else 4, kept = f.size) }
        val report = FindsReport(NOW - 28 * DAY, kept, tried = 12, bySource = bySource)
        val songs =
            kept.map {
                FindSong(
                    it,
                    SongItem(
                        id = it.track.youtubeId!!,
                        title = it.track.title,
                        thumbnail = null,
                        artists = listOf(ArtistTiny(null, it.track.primaryArtist)),
                        album = null,
                        duration = 200,
                    ),
                )
            }
        return ListeningFinds(report, songs)
    }

    @Test
    fun yourFindsShowsTheCountTheSourcesAndWhyEachSongCounts() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it).copy(finds = finds(4)) })
            page(source)

            // Right under the listening time, with the honest denominator.
            ui.onNode(hasText("Your finds") and isHeading()).assertExists()
            ui.onNode(hasText("4") and hasText("songs Turtle found that you kept") and hasText("out of 12 new songs Turtle played you")).assertExists()
            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasText("Infinity Mix 3"))
            ui.onNodeWithText("Infinity Mix 3").assertIsDisplayed()
            ui.onNodeWithText("Weekly discovery 1").assertExists()
            page.performScrollToNode(hasText("Find 0"))
            ui.onNode(hasText("Find 0") and hasText("Finder 0") and hasText("Infinity Mix · Saved")).assertIsDisplayed()

            // A source chip filters the list to that source's finds.
            page.performScrollToNode(hasText("Weekly discovery 1"))
            ui.onNodeWithText("Weekly discovery 1").performClick()
            ui.waitForIdle()
            page.performScrollToNode(hasText("Find 3"))
            ui.onNode(hasText("Find 3") and hasText("Weekly discovery · Played again")).assertIsDisplayed()
            assertEquals(0, ui.onAllNodes(hasText("Infinity Mix · Saved")).fetchSemanticsNodes().size)
        }

    @Test
    fun playStartsTheFindsAsTheirOwnQueueAndSaveSavesThemAsOne() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it).copy(finds = finds(4)) })
            val controller = FakePlaybackController(queue = emptyList())
            val navigator = fakeNavigator()
            val saved = mutableListOf<List<String>>()
            onUi {
                ShellListeningSource.source = source
                ShellFindsSaver.saver = { { songs -> saved += songs.map { it.id } } }
            }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller, LocalNavigator provides navigator) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }
            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasText("Save as playlist"))
            ui.onNodeWithText("Save as playlist").performClick()
            ui.waitForIdle()
            assertEquals(listOf(listOf("find0", "find1", "find2", "find3")), saved)

            // The section comes before Top songs, so its Play is the first.
            ui.onAllNodes(hasText("Play") and hasRole(Role.Button))[0].performClick()
            ui.waitForIdle()
            val state = controller.state.value
            assertEquals(listOf("find0", "find1", "find2", "find3"), state.queue.map { it.id })
            assertEquals("Your finds", ShellQueue.activeTitle(state))
        }

    @Test
    fun twoFindsAreTooFewToShow() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it).copy(finds = finds(2)) })
            page(source)
            ui.onNodeWithText("Listening time").assertIsDisplayed()
            // Where the section would sit, right under the listening time, there is none.
            assertEquals(0, ui.onAllNodes(hasText("Your finds")).fetchSemanticsNodes().size)
            assertEquals(0, ui.onAllNodes(hasText("songs Turtle found that you kept")).fetchSemanticsNodes().size)
        }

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

    /** The summary of [period] in UTC; [imported] adds that many Spotify plays, which carry no end reason. */
    private fun summary(
        period: ListeningPeriod,
        imported: Int = 0,
    ): ListeningSummary {
        val range = period.range(ListeningCalendar.fixedOffset(), NOW)
        val builder = ListeningStatsBuilder(period, range.fromMs, range.untilMs, NOW, { it.floorDiv(DAY) }, LocalTimeResolver.fixedOffset())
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
        builder.add(
            (1..imported).map {
                play("imp", "Imported Extra", "Fourth Artist", NOW - 2 * DAY)
                    .copy(source = EventSource.SPOTIFY_IMPORT, labelVersion = null, endReason = EndReason.UNKNOWN)
            },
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
        // As the bridge pairs them: a page where the app knows one, none where it does not.
        val artists =
            stats.topArtists.map {
                ListeningPageLink(it.name, it.listens, if (it.name == "First Artist") "UCfirst" else null, null)
            }
        val albums = listOf(ListeningPageLink("Record", 15, "MPrecord", null), ListeningPageLink("Loose Album", 2, null, null))
        return ListeningSummary(stats, songs, artists, albums)
    }

    private fun ShotScope.page(
        source: FakeListeningSource,
        controller: FakePlaybackController = FakePlaybackController(queue = emptyList()),
        navigator: Navigator = fakeNavigator(),
        back: (() -> Unit)? = null,
    ) {
        onUi { ShellListeningSource.source = source }
        render {
            CompositionLocalProvider(LocalPlaybackController provides controller, LocalNavigator provides navigator) {
                ShellListeningPage(StatisticsPageSlot(onNavigateBack = back, modifier = Modifier, bottomContentPadding = 0.dp))
            }
        }
    }

    /** Today is NOW's date; months with listens back to 2021. */
    private fun calendar(onThisDay: List<OnThisDayYear> = emptyList()) =
        ListeningCalendarState(
            today = LocalDay(2023, 11, 14),
            months =
                listOf(
                    MonthTotal(2023, 11, 20, 45 * 60_000L),
                    MonthTotal(2023, 10, 8, 30 * 60_000L),
                    MonthTotal(2022, 6, 12, 50 * 60_000L),
                    MonthTotal(2021, 2, 3, 10 * 60_000L),
                ),
            onThisDay = onThisDay,
        )

    @Test
    fun drawsTheSummaryAndAsksForAnotherPeriodWhenOneIsChosen() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) })
            page(source, back = {})

            // The page opens on the four-week period and asks for exactly that one.
            assertEquals(listOf<Pair<ListeningPeriod, Boolean>>(FOUR_WEEKS to false), source.loads)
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
            assertEquals(ListeningPeriod.Rolling(ListeningWindow.ALL) to false, source.loads.last())
            ui.onNodeWithText("Your listening").assertIsDisplayed()

            // Further down: a figure upstream's page cannot show, then the top songs themselves.
            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasText("New artists"))
            ui.onNodeWithText("New artists").assertIsDisplayed()
            // Five of twenty labelled plays skipped. The percentage format reads as one sign, not two.
            ui.onNodeWithText("25%").assertIsDisplayed()
            ui.onNodeWithText("75%").assertIsDisplayed()
            // Every play here was recorded on this device, so there is nothing to explain.
            assertEquals(0, ui.onAllNodes(hasText("recorded on this device", substring = true)).fetchSemanticsNodes().size)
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

    private fun corner(
        key: String,
        artists: List<String>,
        steer: ClusterSteer,
    ) = TasteClusterUi(key, artists, 30, listOf(TasteSample("s-$key", "Sample $key", artists.first(), null)), steer)

    @Test
    fun yourTasteShowsTheCornersAndSteersOne() =
        shellShots(1100.dp, 900.dp) {
            val taste =
                FakeTasteSource(
                    TasteClustersState(
                        TasteClustersStatus.READY,
                        listOf(
                            corner("0:a", listOf("Radiohead", "Portishead"), ClusterSteer.NONE),
                            corner("1:b", listOf("Burial"), ClusterSteer.LESS),
                            corner("2:c", listOf("Bonobo"), ClusterSteer.MORE),
                        ),
                        finishedPlays = 300,
                        playsNeeded = 50,
                    ),
                )
            val controller = FakePlaybackController(queue = emptyList())
            val navigator = fakeNavigator()
            onUi {
                ShellListeningSource.source = FakeListeningSource({ summary(it) })
                ShellTasteSource.source = taste
            }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller, LocalNavigator provides navigator) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }

            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("More of Radiohead, Portishead"))
            ui.onNode(hasText("Your taste") and isHeading()).assertExists()
            ui.onNodeWithText("Radiohead, Portishead").assertExists()
            ui.onNodeWithText("Sample 0:a").assertExists()
            ui.onNodeWithText("From all your listening, not only this period.").assertExists()
            // Each steer says what it does.
            ui.onNodeWithText("Left out of Daily Mixes, radio and Infinity.").assertExists()
            ui.onNodeWithText("Picked more often, and its Daily Mix comes first.").assertExists()
            assertEquals(3, ui.onAllNodes(hasText("30% of your taste")).fetchSemanticsNodes().size)
            // The chips name their corner for screen readers, with a 48 dp target.
            val more = ui.onNode(hasContentDescription("More of Radiohead, Portishead"))
            assertTrue(more.getUnclippedBoundsInRoot().height >= 48.dp, "More of this is under 48 dp tall")
            ui.onNode(hasContentDescription("Less of Burial")).assertExists()

            more.performClick()
            ui.waitUntil(timeoutMillis = 5_000) { taste.steers.isNotEmpty() }
            assertEquals(listOf("0:a" to ClusterSteer.MORE), taste.steers)
        }

    @Test
    fun yourTasteSaysWhenThereIsNotEnoughListeningYet() =
        shellShots(1100.dp, 900.dp) {
            val controller = FakePlaybackController(queue = emptyList())
            val navigator = fakeNavigator()
            onUi {
                ShellListeningSource.source = FakeListeningSource({ summary(it) })
                ShellTasteSource.source = FakeTasteSource(TasteClustersState(TasteClustersStatus.FEW_PLAYS, finishedPlays = 12, playsNeeded = 50))
            }
            render {
                CompositionLocalProvider(LocalPlaybackController provides controller, LocalNavigator provides navigator) {
                    ShellListeningPage(StatisticsPageSlot(onNavigateBack = null, modifier = Modifier, bottomContentPadding = 0.dp))
                }
            }

            val note = "Not enough listening yet. Turtle has 12 of the 50 finished plays it needs to find your corners."
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(note))
            ui.onNodeWithText(note).assertIsDisplayed()
            assertEquals(0, ui.onAllNodes(hasText("More of this")).fetchSemanticsNodes().size)
        }

    @Test
    fun aTopSongPlaysTheWholeTopListFromThatSong() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) })
            val controller = FakePlaybackController(queue = emptyList())
            page(source, controller)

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
            val source = FakeListeningSource({ summary(it) })
            page(source)
            val identity =
                summary(FOUR_WEEKS)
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
            assertEquals(FOUR_WEEKS to true, source.loads.last())
        }

    @Test
    fun aRemovalThatFinishesAfterAnotherPeriodWasChosenReloadsThatPeriod() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) })
            val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
            source.forgetHold = hold
            page(source)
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

            assertEquals(ListeningPeriod.Rolling(ListeningWindow.ALL) to true, source.loads.last())
            ui.onNodeWithText("Your listening").assertIsDisplayed()
        }

    @Test
    fun calendarChipsLoadThatMonthOrYearUnderItsOwnHeading() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) }, calendarAnswer = calendar())
            page(source)
            assertEquals(1, source.calendarLoads)

            // This month, last month (it has listens), this year, each earlier year with listens, and the picker.
            for (label in listOf("This month", "Last month", "This year", "2022", "2021", "Pick a month")) {
                ui.onNode(hasText(label) and hasRole(Role.Tab)).assertExists()
            }
            // A rolling window has no heading of its own.
            assertEquals(0, ui.onAllNodes(hasText("November 2023") and isHeading()).fetchSemanticsNodes().size)

            ui.onNodeWithText("This month").performClick()
            ui.waitForIdle()
            assertEquals(ListeningPeriod.Month(2023, 11) to false, source.loads.last())
            ui.onNode(hasText("November 2023") and isHeading()).assertIsDisplayed()
            // The figures are that month's: the summary was built for it and is shown under it.
            ui.onNodeWithText("45 min").assertIsDisplayed()

            ui.onNode(hasText("2022") and hasRole(Role.Tab)).performClick()
            ui.waitForIdle()
            assertEquals(ListeningPeriod.Year(2022) to false, source.loads.last())
            ui.onNode(hasText("Your 2022") and isHeading()).assertIsDisplayed()
        }

    @Test
    fun pickAMonthListsMonthsByYearAndLoadsTheOneChosen() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) }, calendarAnswer = calendar())
            page(source)

            ui.onNodeWithText("Pick a month").performClick()
            ui.waitForIdle()
            ui.onNodeWithText("Your months").assertIsDisplayed()
            // Grouped under year headings, each month with its listening time.
            ui.onNode(hasText("2022") and isHeading()).assertExists()
            ui.onNode(hasText("2021") and isHeading()).assertExists()
            ui.onNode(hasContentDescription("June 2022") and hasText("June") and hasText("50 min")).assertExists()
            ui.onNode(hasContentDescription("February 2021") and hasText("10 min")).assertExists()

            ui.onNode(hasContentDescription("June 2022")).performClick()
            ui.waitForIdle()
            assertEquals(ListeningPeriod.Month(2022, 6) to false, source.loads.last())
            assertEquals(0, ui.onAllNodes(hasText("Your months")).fetchSemanticsNodes().size)
            // The picker's chip now names the month it shows, and so does the heading.
            ui.onNode(hasText("June 2022") and hasRole(Role.Tab)).assertExists()
            ui.onNode(hasText("June 2022") and isHeading()).assertExists()
        }

    @Test
    fun onThisDayShowsEarlierYearsAndPlaysTheSongTapped() =
        shellShots(1100.dp, 900.dp) {
            val old = TrackMeta(TrackKey.youtube("old"), "Old Favourite", listOf("Past Artist"), durationMs = 200_000, youtubeId = "old")
            val imported = TrackMeta(TrackKey.fromMeta("Past Artist", "Old Import"), "Old Import", listOf("Past Artist"))
            val oldItem = SongItem(id = "old", title = "Old Favourite", thumbnail = null, artists = listOf(ArtistTiny(null, "Past Artist")), album = null)
            val years =
                listOf(
                    OnThisDayYear(
                        date = LocalDay(2020, 11, 14),
                        yearsAgo = 3,
                        listens = 5,
                        msPlayed = 15 * 60_000L,
                        songs =
                            listOf(
                                ListeningSong(ListeningTrack(old, 3, 9 * 60_000L), oldItem),
                                ListeningSong(ListeningTrack(imported, 2, 6 * 60_000L), null),
                            ),
                    ),
                )
            val source = FakeListeningSource({ summary(it) }, calendarAnswer = calendar(years))
            val controller = FakePlaybackController(queue = emptyList())
            page(source, controller)

            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasText("2020 · 3 years ago"))
            ui.onNode(hasText("On this day") and isHeading()).assertExists()
            ui.onNodeWithText("2020 · 3 years ago").assertIsDisplayed()

            ui.onNodeWithText("Old Favourite").performClick()
            ui.waitForIdle()
            assertEquals(listOf("old"), controller.state.value.queue.map { it.id })
            assertEquals("old", controller.state.value.currentSong?.id)
            // Imported history alone knows this one: listed, with nothing to tap.
            assertTrue(ui.onAllNodes(hasText("Old Import")).fetchSemanticsNodes().isNotEmpty())
            ui.onAllNodes(hasText("Old Import") and hasClickAction()).assertCountEquals(0)
        }

    @Test
    fun topArtistsAndAlbumsOpenTheirPages() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it) })
            source.artistPages = mapOf("Other Artist" to "UCother")
            val navigator = fakeNavigator()
            page(source, navigator = navigator)
            val page = ui.onNode(hasScrollToIndexAction())

            page.performScrollToNode(hasContentDescription("First Artist"))
            ui.onNode(hasContentDescription("First Artist")).performClick()
            ui.waitForIdle()
            assertEquals(Screen.Artist("UCfirst"), navigator.state.currentRoute)

            // No page known: looked up by name when tapped, then opened.
            page.performScrollToNode(hasContentDescription("Other Artist"))
            ui.onNode(hasContentDescription("Other Artist")).performClick()
            ui.waitUntil(timeoutMillis = 5_000) { navigator.state.currentRoute == Screen.Artist("UCother") }
            assertEquals(listOf("Other Artist"), source.artistLookups)

            page.performScrollToNode(hasContentDescription("Record"))
            ui.onNode(hasContentDescription("Record")).performClick()
            ui.waitForIdle()
            assertEquals("MPrecord", (navigator.state.currentRoute as? Screen.Album)?.id)

            // An album nothing knows the page of stays a plain row.
            page.performScrollToNode(hasText("Loose Album"))
            ui.onAllNodes(hasText("Loose Album") and hasClickAction()).assertCountEquals(0)
        }

    @Test
    fun onDesktopATopArtistOpensInTheLibraryPanel() =
        shellShots(1100.dp, 900.dp) {
            val library = FakeLibrary()
            onUi { TurtleUiSlots.desktopLibrary = library.slot }
            val source = FakeListeningSource({ summary(it) })
            page(source)

            val page = ui.onNode(hasScrollToIndexAction())
            page.performScrollToNode(hasContentDescription("First Artist"))
            ui.onNode(hasContentDescription("First Artist")).performClick()
            ui.waitForIdle()
            assertEquals("UCfirst", (library.opened.single() as ArtistItem).id)
        }

    @Test
    fun theSkipNoteSaysHowManyPlaysTheRatesCover() =
        shellShots(1100.dp, 900.dp) {
            val source = FakeListeningSource({ summary(it, imported = 6) })
            page(source)

            val note = "Heard to the end and Skipped cover the 20 plays recorded on this device. Imported plays don't say."
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(note))
            ui.onNodeWithText(note).assertIsDisplayed()
        }
}
