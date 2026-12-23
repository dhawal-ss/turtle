@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.SongCache
import app.turtleplayer.bridge.TurtleSearch
import app.turtleplayer.bridge.toTrackMeta
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.LocalSource
import app.turtleplayer.ui.screens.ShellDesktopPlayerBar
import app.turtleplayer.ui.screens.ShellNavigation
import app.turtleplayer.ui.screens.ShellSearch
import app.turtleplayer.ui.screens.ShellSearchLocal
import app.turtleplayer.ui.theme.ShellThemes
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.turtle.NavigationSlot
import com.metrolist.shared.turtle.SearchSlot
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.viewmodels.SearchViewModel.SearchUiState
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Regression case D (owner's Windows walkthrough, roadmap row 3): "lofi loft", where YouTube's top
 * item is the playlist Lofi Loft and a same-name artist exists. Shell's real ShellSearch is drawn as
 * the Search page of the real ShellDesktopLayout, fed through upstream's own SearchSlot with fake
 * search state (no network, no view model). The unfiltered page is the bridge's real re-ranking
 * (TurtleSearch.rerank, HOOKS.md #20) of YouTube's page, as the app shows it.
 *
 * The local stage ("From your library") is fed through ShellSearchLocal with the bridge's real local
 * search over a fake library (the app reaches it through TurtleBridge.searchLocal and the runtime).
 * See [localFirstBeforeTheNetwork].
 */
class ShellSearchShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    private fun song(id: String, title: String, artist: String) =
        SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 180)

    private val lofiLoft = PlaylistItem(id = "VLlofiloft", title = "Lofi Loft", thumbnail = null, author = "Lofi Records")
    private val sameNameArtist = ArtistItem(id = "UClofiloft", title = "Lofi Loft", thumbnail = null)

    /** YouTube's page for "lofi loft": the playlist on top, songs, the same-name artist, community playlists. */
    private val youTubePage =
        SearchSummaryPage(
            listOf(
                SearchSummary("", listOf(lofiLoft), isTopResult = true),
                SearchSummary("Songs", listOf(song("lf1", "Lofi Loft Sessions", "Chill Beats"), song("lf2", "Rainy Loft", "Lofi Loft"))),
                SearchSummary("Artists", listOf(sameNameArtist)),
                SearchSummary("Community playlists", listOf(PlaylistItem(id = "VLvibes", title = "Lofi Loft vibes", thumbnail = null, author = "Someone"))),
            ),
        )

    /** YouTube's answer for the Playlists chip (FEATURED_PLAYLIST), in YouTube's order. */
    private val playlistsFilter =
        SearchResultPage(
            listOf(
                lofiLoft,
                PlaylistItem(id = "VLradio", title = "Lofi Loft Radio", thumbnail = null, author = "YouTube Music"),
                PlaylistItem(id = "VLstudy", title = "Study in the Loft", thumbnail = null, author = "Lofi Girl"),
            ),
        )

    /** What the app shows for the unfiltered search: YouTube's page after our engine re-ranked it. */
    private fun rerankedPage(): SearchSummaryPage =
        runBlocking { TurtleSearch(LocalLibrary(), InMemoryPlayEventStore(), SongCache()).rerank("lofi loft", youTubePage) } ?: youTubePage

    private fun submitted(page: SearchSummaryPage?, searching: Boolean = false) =
        SearchUiState(
            query = "lofi loft",
            isQuerySubmitted = true,
            hasSearched = !searching,
            isSearching = searching,
            unfilteredSearchSummary = page,
            searchSummary = page,
        )

    @Test
    fun lofiLoftShowsThePlaylistAsTopResultAndTheArtistUnderArtists() = shellShots(1400.dp, 1500.dp) {
        val search = FakeSearch(submitted(rerankedPage()))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        text("Top result").assertIsDisplayed()
        val top = ui.onNode(hasText("Lofi Loft") and hasText("Playlist · Lofi Records"))
        top.assertIsDisplayed()
        val artistsTitle = ui.onNode(hasText("Artists") and !hasRole(Role.Tab))
        artistsTitle.assertIsDisplayed()
        val artistCard = ui.onNode(hasText("Lofi Loft") and hasText("Artist"))
        artistCard.assertIsDisplayed()

        val topBox = top.bounds()
        assertTrue(topBox.top < artistsTitle.bounds().top, "the top result sits above the Artists section")
        assertTrue(artistsTitle.bounds().top < artistCard.bounds().top, "the same-name artist is listed under Artists")
        // Only one Lofi Loft playlist card and one artist card: the artist did not take the top slot.
        ui.onAllNodes(hasText("Lofi Loft") and hasText("Artist")).assertCountEquals(1)

        val shot = shot("search-lofi-loft")
        assertTrue(shot.distinctColors() > 50, "a real render, not a blank frame")

        // The top card opens the playlist, not the artist.
        click(top)
        assertEquals(listOf<YTItem>(lofiLoft), search.clicked.toList())
    }

    @Test
    fun playlistsFilterListsThePlaylistFirst() = shellShots(1400.dp, 1500.dp) {
        val search = FakeSearch(submitted(rerankedPage()), filtered = mapOf(SearchFilter.FEATURED_PLAYLIST to playlistsFilter))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        // The search filter chip, not Your Library's Playlists chip in the sidebar.
        val chip = ui.onNode(hasText("Playlists") and hasRole(Role.Tab) and hasAnySibling(hasText("Top") and hasRole(Role.Tab)))
        chip.assertIsNotSelected()
        click(chip)
        assertEquals(SearchFilter.FEATURED_PLAYLIST, search.state.selectedFilter)
        chip.assertIsSelected()
        ui.onNode(hasText("Top") and hasRole(Role.Tab)).assertIsNotSelected()

        // Filtered rows replace the summary: no top result card, no "From your library" note.
        ui.onAllNodes(hasText("Top result")).assertCountEquals(0)
        ui.onAllNodes(hasText("From your library")).assertCountEquals(0)

        val first = ui.onNode(hasText("Lofi Loft") and hasText("Playlist · Lofi Records"))
        val second = ui.onNode(hasText("Lofi Loft Radio"))
        val third = ui.onNode(hasText("Study in the Loft"))
        first.assertIsDisplayed()
        assertTrue(first.bounds().top < second.bounds().top, "Lofi Loft is the first playlist row")
        assertTrue(second.bounds().top < third.bounds().top, "YouTube's order is kept below it")
        // The same-name artist is not a playlist, so it is not in this list at all.
        ui.onAllNodes(hasText("Lofi Loft") and hasText("Artist")).assertCountEquals(0)

        val shot = shot("search-playlists-filter")
        assertTrue(shot.distinctColors() > 50, "a real render, not a blank frame")

        click(first)
        assertEquals(listOf<YTItem>(lofiLoft), search.clicked.toList())
    }

    /**
     * Desktop's mouse menus (ux-shell-03): a right-click on the top result, a song row or a card opens
     * upstream's item menu (onItemLongClick) and plays nothing; a left click still plays and opens no
     * menu. A song row's "⋯" More opens the same menu.
     */
    @Test
    fun rightClickAndMoreOpenTheItemMenu() = shellShots(1400.dp, 1500.dp) {
        val search = FakeSearch(submitted(rerankedPage()))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        fun secondaryClick(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
            node.performMouseInput { rightClick(center) }
            idle()
        }

        val top = ui.onNode(hasText("Lofi Loft") and hasText("Playlist · Lofi Records"))
        secondaryClick(top)
        assertEquals(listOf<YTItem>(lofiLoft), search.menus.toList(), "right-click on the top result opens its menu")
        assertTrue(search.clicked.isEmpty(), "right-click on the top result opened it: ${search.clicked}")

        val row = text("Rainy Loft")
        secondaryClick(row)
        assertEquals("lf2", search.menus.last().id, "right-click on a song row opens that song's menu")
        assertTrue(search.clicked.isEmpty(), "right-click on a song row played it: ${search.clicked}")

        val artistCard = ui.onNode(hasText("Lofi Loft") and hasText("Artist"))
        secondaryClick(artistCard)
        assertEquals<YTItem>(sameNameArtist, search.menus.last(), "right-click on a card opens its menu")
        assertTrue(search.clicked.isEmpty(), "right-click on a card opened it: ${search.clicked}")

        // A left click still plays and opens no menu.
        val menusBefore = search.menus.size
        click(row)
        assertEquals(listOf("lf2"), search.clicked.map { it.id })
        assertEquals(menusBefore, search.menus.size, "a left click opened the menu")

        // Hovering the row shows its More; clicking it opens that row's menu, not the song.
        row.performMouseInput { moveTo(center) }
        idle()
        val more = label("More options for Rainy Loft")
        more.assertIsDisplayed()
        click(more)
        assertEquals(menusBefore + 1, search.menus.size)
        assertEquals("lf2", search.menus.last().id)
        assertEquals(1, search.clicked.size, "More played the song")
        // The top result has its own More, named after it.
        label("More options for Lofi Loft").assertIsDisplayed()
    }

    /**
     * Before YouTube answers: the query is submitted and nothing online has landed. The local stage
     * fills the page with the listener's own songs under "From your library": here the bridge's real
     * TurtleSearch.local over a one-song library, fed through ShellSearchLocal (in the app it reaches the
     * same engine through TurtleBridge.searchLocal and the runtime). When YouTube's page lands it
     * replaces the local one and the note goes.
     */
    @Test
    fun localFirstBeforeTheNetwork() = shellShots(1400.dp, 900.dp) {
        val mine = song("lib-lofi", "Lofi Loft Sessions", "Chill Beats")
        val engine = runBlocking {
            val library = LocalLibrary()
            library.upsert(mine.toTrackMeta(), setOf(LocalSource.LIBRARY))
            TurtleSearch(library, InMemoryPlayEventStore(), SongCache().apply { replaceLibrary(listOf(mine)) })
        }
        assertNotNull(runBlocking { engine.local("lofi loft") }, "the bridge's local stage finds the library song")
        val asked = mutableListOf<String>()
        ShellSearchLocal.search = { q, _, _ -> asked += q; engine.local(q) }

        val search = FakeSearch(submitted(page = null, searching = true))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        // The engine may hop threads, which waitForIdle does not track.
        ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("From your library")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("lofi loft"), asked, "Search did not ask the local stage for the submitted query")
        text("From your library").assertIsDisplayed()
        ui.onNode(hasText("Lofi Loft Sessions", substring = true)).assertIsDisplayed()
        // Local results stand in for the skeleton while YouTube is still searching.
        ui.onAllNodes(hasContentDescription("Searching")).assertCountEquals(0)
        val shot = shot("search-local-first")
        assertTrue(shot.distinctColors() > 50, "a real render, not a blank frame")
        assertNull(search.state.searchSummary)

        // YouTube answers: its (re-ranked) page replaces the local one and the note goes.
        onUi { search.state = submitted(rerankedPage()) }
        ui.onAllNodes(hasText("From your library")).assertCountEquals(0)
        text("Top result").assertIsDisplayed()
        ui.onNode(hasText("Lofi Loft") and hasText("Playlist · Lofi Records")).assertIsDisplayed()
    }

    /**
     * While typing, before Enter: the listener's own songs and matching recent searches show for the
     * prefix, with no network suggestions at all (offline, or YouTube not answering yet).
     */
    @Test
    fun typingShowsLibraryAndHistoryMatches() = shellShots(1400.dp, 900.dp) {
        val mine = song("lib-lofi", "Lofi Loft Sessions", "Chill Beats")
        val engine = runBlocking {
            val library = LocalLibrary()
            library.upsert(mine.toTrackMeta(), setOf(LocalSource.LIBRARY))
            TurtleSearch(library, InMemoryPlayEventStore(), SongCache().apply { replaceLibrary(listOf(mine)) })
        }
        val typing = mutableListOf<Boolean>()
        ShellSearchLocal.search = { q, _, t -> typing += t; engine.local(q) }

        val search = FakeSearch(SearchUiState(query = "lofi", isQuerySubmitted = false, searchHistory = listOf("lofi loft", "rock classics")))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        // The engine may hop threads, which waitForIdle does not track.
        ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("From your library")).fetchSemanticsNodes().isNotEmpty() }
        text("From your library").assertIsDisplayed()
        ui.onNode(hasText("Lofi Loft Sessions", substring = true)).assertIsDisplayed()
        // A recent search that starts with what is typed; one that does not stays out.
        ui.onNode(hasText("lofi loft")).assertIsDisplayed()
        ui.onAllNodes(hasText("rock classics")).assertCountEquals(0)
        // Typing may reuse the bridge's recent offline read; only a submitted search must read afresh.
        assertTrue(typing.isNotEmpty() && typing.all { it }, "typing searches were not marked as typing: $typing")
        val shot = shot("search-typing-local")
        assertTrue(shot.distinctColors() > 50, "a real render, not a blank frame")
    }

    /** The bridge's real local stage over a library of [songs]. */
    private fun libraryEngine(vararg songs: SongItem): TurtleSearch =
        runBlocking {
            val library = LocalLibrary()
            songs.forEach { library.upsert(it.toTrackMeta(), setOf(LocalSource.LIBRARY)) }
            TurtleSearch(library, InMemoryPlayEventStore(), SongCache().apply { replaceLibrary(songs.toList()) })
        }

    private fun goOffline() = PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "", connected = false))

    /**
     * Searched offline: upstream's page is a SQL match of the library, already limited to what plays
     * offline. Our ranked songs replace its songs; its playlists stay below them.
     */
    @Test
    fun offlinePageKeepsUpstreamCardsBelowLocalSongs() = shellShots(1400.dp, 1100.dp) {
        val mine = song("lib-lofi", "Lofi Loft Sessions", "Chill Beats")
        val engine = libraryEngine(mine)
        ShellSearchLocal.search = { q, _, _ -> engine.local(q) }
        goOffline()
        val saved = PlaylistItem(id = "VLsaved", title = "Saved Lofi Loft", thumbnail = null, author = "Me")
        val offlinePage = SearchSummaryPage(listOf(SearchSummary("Songs", listOf(mine)), SearchSummary("Playlists", listOf(saved))))

        val search = FakeSearch(submitted(page = null, searching = true))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }
        // The page lands while Search is open and offline, as in the app.
        onUi { search.state = submitted(offlinePage) }

        fun assertMerged() {
            // The engine may hop threads, which waitForIdle does not track.
            ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("From your library")).fetchSemanticsNodes().isNotEmpty() }
            val row = ui.onAllNodes(hasText("Lofi Loft Sessions", substring = true)).onFirst()
            row.assertIsDisplayed()
            val card = ui.onNode(hasText("Saved Lofi Loft", substring = true))
            card.assertIsDisplayed()
            assertTrue(row.bounds().top < card.bounds().top, "upstream's offline playlist sits below our songs")
        }
        assertMerged()

        // Away and back, still offline: the rebuilt screen still knows the page was searched offline.
        onUi { frame.shell.navigator.navigate(Screen.Home) }
        ui.onAllNodes(hasText("Saved Lofi Loft", substring = true)).assertCountEquals(0)
        onUi { frame.shell.navigator.navigate(Screen.Search) }
        assertMerged()
    }

    /**
     * Searched online, then the connection dropped: the page still holds YouTube's artists and
     * playlists, which may not open offline, so only the listener's own songs show, under the note.
     */
    @Test
    fun onlinePageThenOfflineShowsOnlyLocalSongs() = shellShots(1400.dp, 1100.dp) {
        val mine = song("lib-nights", "Lofi Loft Nights", "Chill Beats")
        val engine = libraryEngine(mine)
        ShellSearchLocal.search = { q, _, _ -> engine.local(q) }

        val search = FakeSearch(submitted(rerankedPage()))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }
        text("Top result").assertIsDisplayed()
        ui.onAllNodes(hasText("From your library")).assertCountEquals(0)

        onUi { goOffline() }
        ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("From your library")).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(hasText("Lofi Loft Nights", substring = true)).onFirst().assertIsDisplayed()
        // None of YouTube's page: no same-name artist, no community playlist, no online song.
        ui.onAllNodes(hasText("Lofi Loft") and hasText("Artist")).assertCountEquals(0)
        ui.onAllNodes(hasText("Lofi Loft vibes", substring = true)).assertCountEquals(0)
        ui.onAllNodes(hasText("Rainy Loft", substring = true)).assertCountEquals(0)
    }

    /**
     * Searched online, left Search (an album, another tab), and the connection dropped meanwhile. The
     * view model still holds YouTube's page, so the rebuilt screen must not take it for an offline page.
     */
    @Test
    fun onlinePageRebuiltOfflineShowsOnlyLocalSongs() = shellShots(1400.dp, 1100.dp) {
        val mine = song("lib-nights", "Lofi Loft Nights", "Chill Beats")
        val engine = libraryEngine(mine)
        ShellSearchLocal.search = { q, _, _ -> engine.local(q) }

        val search = FakeSearch(submitted(page = null, searching = true))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }
        // YouTube's page lands while Search is open and online.
        onUi { search.state = submitted(rerankedPage()) }
        text("Top result").assertIsDisplayed()

        onUi { frame.shell.navigator.navigate(Screen.Home) }
        ui.onAllNodes(hasText("Top result")).assertCountEquals(0)
        onUi { goOffline() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("From your library")).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(hasText("Lofi Loft Nights", substring = true)).onFirst().assertIsDisplayed()
        // None of YouTube's page: no same-name artist, no community playlist, no online song.
        ui.onAllNodes(hasText("Lofi Loft") and hasText("Artist")).assertCountEquals(0)
        ui.onAllNodes(hasText("Lofi Loft vibes", substring = true)).assertCountEquals(0)
        ui.onAllNodes(hasText("Rainy Loft", substring = true)).assertCountEquals(0)
    }

    /**
     * Connected, but YouTube could not be reached: upstream fell back to its offline page (empty here).
     * The local stage is asked for offline-playable songs only; with none, the failure and Retry show
     * instead of songs that would not play.
     */
    @Test
    fun unreachableYouTubeKeepsOnlyOfflineSongsAndShowsTheFailure() = shellShots(1400.dp, 900.dp) {
        val mine = song("lib-lofi", "Lofi Loft Sessions", "Chill Beats")
        val engine = libraryEngine(mine)
        val asked = mutableListOf<Boolean>()
        // Nothing in the library plays offline, so the offline-only stage finds nothing.
        ShellSearchLocal.search = { q, unreachable, _ -> asked += unreachable; if (unreachable) null else engine.local(q) }

        val failed = SearchSummaryPage(emptyList(), onlineSearchFailed = true)
        val search = FakeSearch(submitted(failed).copy(searchFailed = true))
        val frame = SearchFrame(search)
        render { frame.Content() }
        onUi { frame.shell.navigator.navigate(Screen.Search) }

        ui.waitUntil(timeoutMillis = 5_000) { asked.isNotEmpty() && ui.onAllNodes(hasText("Try again")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(asked.all { it }, "the local stage was not told YouTube could not be reached: $asked")
        text("YouTube Music didn’t answer").assertIsDisplayed()
        ui.onAllNodes(hasText("From your library")).assertCountEquals(0)
        ui.onAllNodes(hasText("Lofi Loft Sessions", substring = true)).assertCountEquals(0)
    }

    /**
     * A phone's Search tab opens on Browse all with the keyboard down. Upstream's SearchScreen asks
     * its focus requester for focus when the screen opens and when it comes back from results; on a
     * phone that request must not reach the field, which takes focus from a tap.
     */
    @Test
    fun phoneSearchFieldTakesFocusFromATapNotFromUpstream() = shellShots(400.dp, 800.dp) {
        val shell = ShellDesktopFixture()
        val search = FakeSearch(SearchUiState())
        render {
            CompositionLocalProvider(LocalPlaybackController provides shell.controller, LocalNavigator provides shell.navigator) {
                ShellSearch(search.slot(showSearchBar = true))
            }
        }
        val hint = "What do you want to listen to?"
        label(hint).assertIsDisplayed()

        var taken = true
        onUi { taken = search.focus.requestFocus() }
        assertFalse(taken, "upstream's focus request reached the field")
        label(hint).assertIsNotFocused()

        clickLabel(hint)
        label(hint).assertIsFocused()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

/**
 * Upstream's search state and callbacks as SearchScreen hands them to Shell (HOOKS.md #23), without
 * the view model: [state] is what the page shows, the Playlists chip and friends swap in [filtered].
 */
class FakeSearch(initial: SearchUiState, private val filtered: Map<SearchFilter, SearchResultPage> = emptyMap()) {
    var state by mutableStateOf(initial)
    val clicked = mutableListOf<YTItem>()

    /** Items whose menu was asked for (long press, right-click or More): upstream's onItemLongClick. */
    val menus = mutableListOf<YTItem>()

    /** Every submitted search and picked filter, in order: what a Retry asked for. */
    val searched = mutableListOf<String>()
    val filters = mutableListOf<SearchFilter?>()
    val focus = FocusRequester()

    /** Desktop's slot: the title bar owns the field, so no search bar on the page. A phone's has one. */
    fun slot(showSearchBar: Boolean = false): SearchSlot =
        SearchSlot(
            uiState = state,
            onQueryChange = { state = state.copy(query = it) },
            onSearch = { searched += it; state = state.copy(query = it, isQuerySubmitted = true) },
            onBack = {},
            onItemClick = { clicked += it },
            onItemLongClick = { menus += it },
            onHistoryItemClick = {},
            onRemoveHistoryItem = {},
            onFilterSelected = { f -> filters += f; state = state.copy(selectedFilter = f, filteredResults = f?.let { filtered[it] }) },
            onLoadMore = {},
            onArtistClick = null,
            onAlbumClick = null,
            currentSongId = null,
            isPlaying = false,
            showSearchBar = showSearchBar,
            focusRequester = focus,
            modifier = Modifier,
            contentPadding = PaddingValues(),
        )
}

/** [ShellDesktopFixture]'s frame, with Shell's real Search as the page while the route is Search. */
class SearchFrame(val search: FakeSearch, val shell: ShellDesktopFixture = ShellDesktopFixture()) {
    @Composable
    fun Content() {
        remember {
            TurtleUiSlots.desktopLibrary = shell.library.slot
            TurtleUiSlots.desktopExtras = shell.extras?.extras
        }
        CompositionLocalProvider(LocalPlaybackController provides shell.controller, LocalNavigator provides shell.navigator) {
            Column(Modifier.fillMaxSize().background(ShellThemes.active.frame)) {
                val base = fakeNavigationSlot(shell.navigator)
                val slot = NavigationSlot(
                    items = base.items,
                    selectedIndex = base.selectedIndex,
                    onSelect = base.onSelect,
                    navigationVisible = base.navigationVisible,
                    bottomBar = base.bottomBar,
                    floating = base.floating,
                    onOccupiedHeightChanged = base.onOccupiedHeightChanged,
                    header = base.header,
                    footer = base.footer,
                    modifier = base.modifier,
                    content = {
                        if (shell.navigator.state.currentRoute == Screen.Search) UpstreamPageSurface { ShellSearch(search.slot()) } else FakePage(shell.navigator)
                    },
                )
                Box(Modifier.weight(1f)) { ShellNavigation(slot) }
                ShellDesktopPlayerBar(fakePlayerBarSlot())
            }
        }
    }
}
