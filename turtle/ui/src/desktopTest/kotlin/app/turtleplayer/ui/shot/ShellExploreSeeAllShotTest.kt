@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellBrowse
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.ui.navigation.Navigator
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.viewmodels.HomeViewModel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Explore's See all pages and Charts entry (audit search-explore-15), on the real desktop layout at
 * 1400x900: every pick and card from the lists Explore already holds, no rank numbers, Back to where
 * Explore was, and YouTube Music's chart page as a real route.
 */
class ShellExploreSeeAllShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    @Test
    fun popularPicksSeeAllListsEveryPickUnranked() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        val home = FakeHome(state = seeAllState(), open = { shell.navigator.open(it) })
        onUi { ShellBrowse.home = home.slot }
        render { shell.Content() }
        clickTab("Explore")
        text(EXPLORE_TITLE).assertIsDisplayed()
        val entry = assertNotNull(ShellBrowse.nav.entry)
        val list = exploreList()

        // The main page lists ten picks; the other four wait on See all.
        wheelTo(list, hasText("Trending 9"))
        for (n in 10..13) ui.onAllNodes(hasText("Trending $n")).assertCountEquals(0)

        // A pick plays within the whole trending list, not only the ten shown.
        wheelTo(list, hasText("Trending 2"), forward = false)
        clickText("Trending 2")
        assertEquals(14, shell.controller.mutable.value.queue.size, "a pick did not queue every trending song")

        // A short row (four top albums) offers no See all.
        wheelTo(list, hasText(TOP_ALBUMS))
        ui.onAllNodes(hasContentDescription("See all: $TOP_ALBUMS")).assertCountEquals(0)

        // Popular picks' See all: a 48 dp button that names its section.
        wheelTo(list, hasContentDescription(SEE_ALL_POPULAR), forward = false)
        val seeAll = label(SEE_ALL_POPULAR)
        seeAll.assert(hasRole(Role.Button))
        val height = seeAll.fetchSemanticsNode().boundsInRoot.height
        assertTrue(height >= 48f, "See all is $height dp tall")
        val index = entry.list.firstVisibleItemIndex
        val offset = entry.list.firstVisibleItemScrollOffset
        click(seeAll)

        // Every pick, with the source line and no position numbers.
        ui.onNode(hasText(POPULAR_HEADER) and isHeading()).assertIsDisplayed()
        text("14 songs").assertIsDisplayed()
        text(POPULAR_SOURCE).assertIsDisplayed()
        ui.onAllNodes(hasText(EXPLORE_TITLE)).assertCountEquals(0)
        val gridId = ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("14 songs"))).fetchSemanticsNode().id
        val gridMatcher = SemanticsMatcher("See all grid") { it.id == gridId }
        val grid = ui.onNode(gridMatcher)
        for (n in 1..14) ui.onAllNodes(hasText(n.toString()) and hasAnyAncestor(gridMatcher)).assertCountEquals(0)
        assertTrue(shot("explore-see-all-popular").distinctColors() > 20, "explore-see-all-popular looks blank")
        wheelTo(grid, hasText("Trending 13"))
        text("Trending 13").assertIsDisplayed()
        for (n in 1..14) ui.onAllNodes(hasText(n.toString()) and hasAnyAncestor(gridMatcher)).assertCountEquals(0)

        // The back arrow returns to Explore where it was scrolled.
        wheelTo(grid, hasContentDescription(BACK), forward = false)
        clickLabel(BACK)
        ui.onAllNodes(hasText("14 songs")).assertCountEquals(0)
        assertNull(entry.seeAll)
        label(SEE_ALL_POPULAR).assertIsDisplayed()
        assertEquals(index to offset, entry.list.firstVisibleItemIndex to entry.list.firstVisibleItemScrollOffset, "Back from See all lost Explore's scroll")
    }

    @Test
    fun newReleasesSeeAllWrapsAndComesBackFromAnAlbum() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        val home = FakeHome(state = seeAllState(), open = { shell.navigator.open(it) })
        onUi { ShellBrowse.home = home.slot }
        render { shell.Content() }
        clickTab("Explore")
        val list = exploreList()
        wheelTo(list, hasContentDescription(SEE_ALL_NEW))
        clickLabel(SEE_ALL_NEW)

        // Every release on one page, wrapped to the width: no sideways scrolling to reach the last.
        text("8 albums").assertIsDisplayed()
        text("New Release 0").assertIsDisplayed()
        text("New Release 7").assertIsDisplayed()
        shot("explore-see-all-new")

        // An album opened here is a real route; Back shows See all again.
        clickText("New Release 3")
        val opened = assertIs<AlbumItem>(home.opened.last())
        assertEquals("new-3", opened.id)
        assertEquals(Screen.Album("new-3"), shell.navigator.state.currentRoute)
        text("Album new-3").assertIsDisplayed()
        ui.onAllNodes(hasText("8 albums")).assertCountEquals(0)
        onUi { check(shell.navigator.goBack()) }
        idle()
        text("8 albums").assertIsDisplayed()
        tab("Explore").assertIsSelected()

        // The sidebar's Explore row lands on Explore's main page.
        clickTab("Explore")
        text(EXPLORE_TITLE).assertIsDisplayed()
        ui.onAllNodes(hasText("8 albums")).assertCountEquals(0)

        // Escape (desktop Back) leaves See all first, then closes Explore.
        wheelTo(exploreList(), hasContentDescription(SEE_ALL_NEW))
        clickLabel(SEE_ALL_NEW)
        text("8 albums").assertIsDisplayed()
        escape()
        ui.onAllNodes(hasText("8 albums")).assertCountEquals(0)
        text(EXPLORE_TITLE).assertIsDisplayed()
        assertNotNull(ShellBrowse.nav.entry, "the first Back closed Explore instead of See all")
        escape()
        assertNull(ShellBrowse.nav.entry, "the second Back did not close Explore")
        ui.onAllNodes(hasText(EXPLORE_TITLE)).assertCountEquals(0)
    }

    @Test
    fun chartsOpensYouTubeMusicsChartPage() = shellShots(1400.dp, 900.dp) {
        val shell = ShellDesktopFixture()
        val home = FakeHome(state = seeAllState(), open = { shell.navigator.open(it) })
        onUi { ShellBrowse.home = home.slot }
        render { shell.Content() }
        clickTab("Explore")
        val charts = label(CHARTS_LABEL)
        charts.assertIsDisplayed()
        charts.assert(hasRole(Role.Button))
        val height = charts.fetchSemanticsNode().boundsInRoot.height
        assertTrue(height >= 48f, "the Charts entry is $height dp tall")
        click(charts)
        assertEquals(listOf<YTItem>(BrowseItem(id = "FEmusic_charts", title = "Charts", thumbnail = null, params = null)), home.opened)
        assertEquals(Screen.Browse("FEmusic_charts", null, "Charts"), shell.navigator.state.currentRoute)
        text("Category Charts").assertIsDisplayed()
        onUi { check(shell.navigator.goBack()) }
        idle()
        text(EXPLORE_TITLE).assertIsDisplayed()
    }

    /**
     * Wheels [list] until a placed node matching [target] sits inside it. Toward the end while the
     * target is not composed, unless [forward] is false (it was scrolled past).
     */
    private fun ShotScope.wheelTo(list: SemanticsNodeInteraction, target: SemanticsMatcher, forward: Boolean = true) {
        var wheel = 0
        while (true) {
            val view = list.fetchSemanticsNode().boundsInRoot
            // A prefetched (composed, not yet placed) item reports empty bounds.
            val at = ui.onAllNodes(target).fetchSemanticsNodes().map { it.boundsInRoot }.firstOrNull { it.height > 0f }
            val delta = when {
                at == null -> if (forward) 1f else -1f
                at.top < view.top -> -1f
                at.bottom > view.bottom -> 1f
                else -> return
            }
            check(wheel++ < 240) { "never scrolled ${target.description} into view" }
            list.performMouseInput { moveTo(center); scroll(delta) }
            idle()
        }
    }

    /** Explore's scrolling list: the lazy list holding Explore's title. */
    private fun ShotScope.exploreList(): SemanticsNodeInteraction {
        val id = ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText(EXPLORE_TITLE))).fetchSemanticsNode().id
        return ui.onNode(SemanticsMatcher("Explore list") { it.id == id })
    }

    /** The desktop app's opener: a category pushes Screen.Browse, an album Screen.Album. */
    private fun Navigator.open(item: YTItem) = when (item) {
        is BrowseItem -> navigate(Screen.Browse(item.id, item.params, item.title))
        is AlbumItem -> navigate(Screen.Album(item.id))
        else -> error("unexpected item $item")
    }

    /** Two genres (a short page), eight new releases, fourteen trending songs and four top albums. */
    private fun seeAllState() = HomeViewModel.HomeUiState(
        moodsAndGenres = List(2) { HomeViewModel.Genre(name = "Genre $it", id = "genre-$it", params = "p$it") },
        newReleases = List(8) { AlbumItem(id = "new-$it", title = "New Release $it", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $it"))) },
        trending = List(14) { fakeSong(100 + it, title = "Trending $it") },
        albumCharts = List(4) { AlbumItem(id = "chart-$it", title = "Chart Album $it", thumbnail = null, artists = listOf(ArtistTiny(null, "Charting $it"))) },
    )

    private companion object {
        const val EXPLORE_TITLE = "Wander off."
        const val POPULAR_HEADER = "Popular picks"
        const val POPULAR_SOURCE = "Trending songs from YouTube Music, in no ranked order."
        const val TOP_ALBUMS = "Top albums"
        const val SEE_ALL_POPULAR = "See all: Popular picks"
        const val SEE_ALL_NEW = "See all: New releases"
        const val BACK = "Back to Explore"
        const val CHARTS_LABEL = "Charts. YouTube Music's own chart page"
    }
}
