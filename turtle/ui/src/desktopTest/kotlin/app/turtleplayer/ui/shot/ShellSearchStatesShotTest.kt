@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellSearchLocal
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SearchSuggestions
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.viewmodels.SearchViewModel.SearchUiState
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What Search says when there is nothing to show, and what it leaves alone when results land: an
 * exact artist leads the text suggestions, a row under a finger or the keyboard stays the same row,
 * and offline, no answer, no match and filtered out each say so.
 */
class ShellSearchStatesShotTest {
    @BeforeTest
    fun reset() {
        resetShellState()
        ShellSearchLocal.search = { _, _, _ -> null }
    }

    @AfterTest
    fun cleanUp() = resetShellState()

    private fun song(id: String, title: String, artist: String = "Miles Davis") =
        SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 180)

    private val miles = ArtistItem(id = "UCmiles", title = "Miles Davis", thumbnail = null)
    private val mine = song("mine", "My Miles Song")
    private val myPage = SearchSummaryPage(listOf(SearchSummary("", listOf(mine), isTopResult = true)))
    private val online =
        SearchSummaryPage(listOf(SearchSummary("", listOf(miles), isTopResult = true), SearchSummary("Songs", listOf(song("so", "So What")))))

    private fun submitted(page: SearchSummaryPage? = null, searching: Boolean = false, failed: Boolean = false) =
        SearchUiState(
            query = "miles davis",
            isQuerySubmitted = true,
            hasSearched = true,
            isSearching = searching,
            unfilteredSearchSummary = page,
            searchSummary = page,
            searchFailed = failed,
        )

    private fun typing(query: String, vararg queries: String, items: List<ArtistItem> = emptyList()) =
        SearchUiState(query = query, searchSuggestions = if (queries.isEmpty()) null else SearchSuggestions(queries.toList(), items))

    private fun connection(on: Boolean) = PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "", connected = on))

    private fun states(initial: SearchUiState, block: ShotScope.(FakeSearch) -> Unit) = shellShots(1400.dp, 1100.dp) {
        val search = FakeSearch(initial)
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }
        idle()
        block(search)
    }

    private fun SemanticsNodeInteraction.top() = fetchSemanticsNode().boundsInRoot.top

    private fun ShotScope.waitFor(text: String) =
        ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun anArtistTypedInFullLeadsTheTextSuggestions() =
        states(typing("Miles  davis", "miles davis", "miles davis kind of blue", "miles davis so what", items = listOf(ArtistItem("UCx", "Miles Davis Quintet", null), miles))) {
            val artist = ui.onNode(hasText("Miles Davis") and hasText("Artist"))
            artist.assertIsDisplayed()
            assertTrue(artist.top() < text("miles davis kind of blue").top(), "the exact artist sits under the text suggestions")
            assertTrue(text("miles davis kind of blue").top() < ui.onNode(hasText("Miles Davis Quintet") and hasText("Artist")).top(), "a partial match was promoted too")
            assertTrue(shot("search-exact-artist").distinctColors() > 50, "a real render, not a blank frame")
        }

    @Test
    fun libraryRowsThatLandLateAreNotHiddenAboveTheList() {
        ShellSearchLocal.search = { q, _, _ -> if (q == "miles") myPage else null }
        states(typing("mile", "miles davis", "miles ahead")) { search ->
            text("miles ahead").assertIsDisplayed()
            onUi { search.state = search.state.copy(query = "miles") }
            waitFor("My Miles Song")
            text("From your library").assertIsDisplayed()
        }
    }

    @Test
    fun suggestionsLandingLeaveAFocusedRowWhereItIs() =
        states(typing("miles", "miles davis", "miles ahead")) { search ->
            val row = text("miles ahead")
            row.requestFocus()
            idle()
            val before = row.top()
            onUi { search.state = typing("miles", "miles away", "miles davis", "miles smiles", "miles ahead", items = listOf(ArtistItem("UCm", "Miles", null))) }
            row.assertIsFocused()
            assertEquals(before, row.top(), "the focused suggestion moved when new ones landed")
            // The next letter takes the new ones.
            onUi { search.state = search.state.copy(query = "mile") }
            text("miles smiles").assertIsDisplayed()
        }

    @Test
    fun suggestionsForAnotherQueryAreDropped() =
        states(typing("miles", "miles davis", "miles ahead")) { search ->
            // Upstream keeps the old suggestions until new ones land, and for good when that request fails.
            onUi { search.state = search.state.copy(query = "blur") }
            ui.onAllNodes(hasText("miles", substring = true)).assertCountEquals(0)
        }

    @Test
    fun aPressedLocalResultIsStillTheOneThatPlaysWhenYouTubeAnswers() {
        ShellSearchLocal.search = { _, _, _ -> myPage }
        states(submitted(searching = true)) { search ->
            waitFor("My Miles Song")
            val window = ui.onNode(androidx.compose.ui.test.hasTestTag(WINDOW_TAG))
            val at = ui.onNode(hasText("My Miles Song", substring = true)).fetchSemanticsNode().boundsInRoot.center
            // The clock is stepped by hand, or waiting for idle would turn the press into a long one.
            ui.mainClock.autoAdvance = false
            window.performMouseInput { moveTo(Offset(at.x, at.y)); press() }
            advance(48)
            ui.runOnUiThread { search.state = submitted(online) }
            advance(96)
            window.performMouseInput { release() }
            advance(48)
            assertEquals(listOf("mine"), search.clicked.map { it.id }, "the press opened what landed under it")
            // Let go of, the page is YouTube's once the mouse and the focus leave the row.
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun aFocusedLocalResultStaysPutAndYouTubeGoesBelow() {
        ShellSearchLocal.search = { _, _, _ -> myPage }
        states(submitted(searching = true)) { search ->
            waitFor("My Miles Song")
            val row = ui.onNode(hasText("My Miles Song", substring = true))
            row.requestFocus()
            idle()
            val before = row.top()
            onUi { search.state = submitted(online) }
            row.assertIsFocused()
            assertEquals(before, row.top(), "the focused result moved when YouTube answered")
            text("So What", substring = true).assertIsDisplayed()
            ui.onNode(hasText("Miles Davis") and hasText("Artist")).assertIsDisplayed()
        }
    }

    @Test
    fun aNewFilterNeverShowsTheOldFiltersRows() {
        val songs = SearchResultPage(listOf(song("so", "So What")))
        val filtered = submitted(online).copy(selectedFilter = SearchFilter.SONG, filteredResults = songs, unfilteredResults = songs)
        states(filtered) { search ->
            text("So What", substring = true).assertIsDisplayed()
            // Upstream switches the filter first and keeps the old rows until the answer lands.
            onUi { search.state = filtered.copy(selectedFilter = SearchFilter.ALBUM, isSearching = true) }
            ui.onAllNodes(hasText("So What", substring = true)).assertCountEquals(0)
            label("Searching").assertIsDisplayed()
            val albums = SearchResultPage(listOf(AlbumItem(id = "al", title = "Kind of Blue", thumbnail = null, artists = emptyList(), year = null)))
            onUi { search.state = search.state.copy(isSearching = false, filteredResults = albums, unfilteredResults = albums) }
            text("Kind of Blue", substring = true).assertIsDisplayed()
            // The same filter asked again keeps its rows while it refreshes.
            onUi { search.state = search.state.copy(isSearching = true) }
            text("Kind of Blue", substring = true).assertIsDisplayed()
        }
    }

    @Test
    fun offlineWithNothingSavedSaysSoAndRetriesTheSameQuery() {
        connection(false)
        states(submitted(searching = true)) { search ->
            onUi { search.state = submitted(SearchSummaryPage(emptyList())) }
            waitFor("You’re offline")
            ui.onAllNodes(hasText("No results", substring = true)).assertCountEquals(0)
            clickText("Try again")
            assertEquals(listOf("miles davis"), search.searched.toList())
        }
    }

    @Test
    fun backOnlineAfterAnOfflineSearchDoesNotClaimNoResults() {
        connection(false)
        states(submitted(searching = true)) { search ->
            onUi { search.state = submitted(SearchSummaryPage(emptyList())) }
            waitFor("Try again")
            onUi { connection(true) }
            waitFor("You were offline for this search")
            ui.onAllNodes(hasText("No results", substring = true)).assertCountEquals(0)
            clickText("Try again")
            assertEquals(listOf("miles davis"), search.searched.toList())
            // Asked for real this time, and there is nothing.
            onUi { search.state = submitted(searching = true) }
            onUi { search.state = submitted(SearchSummaryPage(emptyList())) }
            waitFor("No results for “miles davis”")
        }
    }

    @Test
    fun aFailedSearchOverSavedSongsStillOffersRetry() {
        ShellSearchLocal.search = { _, _, _ -> myPage }
        states(submitted(SearchSummaryPage(emptyList(), onlineSearchFailed = true), failed = true)) { search ->
            waitFor("My Miles Song")
            text("From your library").assertIsDisplayed()
            text("YouTube Music didn’t answer", substring = true).assertIsDisplayed()
            clickText("Try again")
            assertEquals(listOf("miles davis"), search.searched.toList())
        }
    }

    @Test
    fun aFilterWithNoMatchOffersEverythingElse() {
        val none = SearchResultPage(emptyList())
        states(submitted(online).copy(selectedFilter = SearchFilter.ALBUM, filteredResults = none, unfilteredResults = none)) { search ->
            clickText("Show all results")
            assertEquals(listOf<SearchFilter?>(null), search.filters.toList())
        }
    }

    @Test
    fun resultsTheListenerHidIsNotNoMatch() {
        val all = SearchResultPage(listOf(song("so", "So What")))
        states(submitted(online).copy(selectedFilter = SearchFilter.SONG, filteredResults = SearchResultPage(emptyList()), unfilteredResults = all)) {
            text("hidden by your settings", substring = true).assertIsDisplayed()
            ui.onAllNodes(hasText("No results", substring = true)).assertCountEquals(0)
        }
    }

    @Test
    fun aSlowSearchEndsInSomethingToDo() =
        states(submitted(searching = true)) { search ->
            ui.onAllNodes(hasText("Try again")).assertCountEquals(0)
            advance(10_000)
            idle()
            text("This is taking a while", substring = true).assertIsDisplayed()
            clickText("Try again")
            assertEquals(listOf("miles davis"), search.searched.toList())
        }
}
