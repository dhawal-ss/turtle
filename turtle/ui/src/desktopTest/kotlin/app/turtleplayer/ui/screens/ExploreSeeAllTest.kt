package app.turtleplayer.ui.screens

import app.turtleplayer.ui.shot.fakeSong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExploreSeeAllTest {
    private val search = "Search"
    private val album = "Album(new-3)"

    @Test
    fun popularPicksOfferSeeAllOnlyWhenSomeAreHeldBack() {
        assertFalse(seeAllOffered(ExploreShelf.POPULAR, 10))
        assertTrue(seeAllOffered(ExploreShelf.POPULAR, 11))
    }

    @Test
    fun cardRowsOfferSeeAllFromFiveCards() {
        for (shelf in listOf(ExploreShelf.NEW_RELEASES, ExploreShelf.TOP_ALBUMS, ExploreShelf.COMMUNITY)) {
            assertFalse(seeAllOffered(shelf, 4), "$shelf offers See all for 4 cards")
            assertTrue(seeAllOffered(shelf, 5), "$shelf does not offer See all for 5 cards")
        }
    }

    @Test
    fun thePreviewIsTheFirstTenInYouTubesOrder() {
        val fourteen = List(14) { fakeSong(it) }
        assertEquals(fourteen.take(10), popularPreview(fourteen))
        val six = List(6) { fakeSong(it) }
        assertEquals(six, popularPreview(six))
    }

    @Test
    fun seeAllSurvivesAPageOpenedFromItAndClosesOnBack() {
        val nav = ExploreNav()
        nav.open(search, listOf(search))
        val entry = assertNotNull(nav.entry)
        assertNull(entry.seeAll)
        entry.showAll(ExploreShelf.NEW_RELEASES)
        val grid = entry.seeAllGrid

        // An album opened from See all: Explore stays selected underneath, See all with it.
        nav.follow(search, listOf(search, album))
        assertSame(entry, nav.entry)
        assertFalse(nav.visible(search, listOf(search, album)))
        assertTrue(nav.selected(search, listOf(search, album)))
        assertEquals(ExploreShelf.NEW_RELEASES, entry.seeAll)

        // Back: See all shows again, where it was scrolled.
        nav.follow(search, listOf(search))
        assertTrue(nav.visible(search, listOf(search)))
        assertEquals(ExploreShelf.NEW_RELEASES, nav.entry?.seeAll)
        assertSame(grid, nav.entry?.seeAllGrid)

        entry.closeSeeAll()
        assertNull(entry.seeAll)
    }

    @Test
    fun anotherSeeAllStartsAtTheTop() {
        val nav = ExploreNav()
        nav.open(search, listOf(search))
        val entry = assertNotNull(nav.entry)
        entry.showAll(ExploreShelf.POPULAR)
        val first = entry.seeAllGrid
        entry.closeSeeAll()
        entry.showAll(ExploreShelf.TOP_ALBUMS)
        assertEquals(ExploreShelf.TOP_ALBUMS, entry.seeAll)
        assertNotSame(first, entry.seeAllGrid)
    }

    @Test
    fun reopeningExploreLandsOnItsMainPage() {
        val nav = ExploreNav()
        nav.open(search, listOf(search))
        val entry = assertNotNull(nav.entry)
        entry.showAll(ExploreShelf.COMMUNITY)
        nav.open(search, listOf(search))
        val reopened = assertNotNull(nav.entry)
        assertNull(reopened.seeAll)
        assertSame(entry.list, reopened.list)
    }
}
