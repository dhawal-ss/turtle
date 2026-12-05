package app.turtleplayer.ui.screens

import com.metrolist.shared.model.BrowseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A TV opens a category inside Explore: a stack of pages, each remembering what Back should land on. */
class ExploreCategoryTest {
    private fun genre(id: String) = BrowseItem(id = id, title = id)

    private fun entry() = ExploreNav().also { it.open("home", emptyList()) }.entry!!

    @Test
    fun aCategoryOpensOverExploreAndBackStepsOut() {
        val entry = entry()
        entry.openCategory(genre("chill"), from = "genre:chill:null")
        assertEquals("chill", entry.categories.single().item.id)
        assertEquals("genre:chill:null", entry.back.id)
        entry.closeCategory()
        assertTrue(entry.categories.isEmpty())
        // The tile's claim on focus stays until the tile takes it.
        assertEquals("genre:chill:null", entry.back.id)
    }

    @Test
    fun aCategoryInsideACategoryStacksAndRemembersItsCard() {
        val entry = entry()
        entry.openCategory(genre("charts"), from = "charts")
        entry.openCategory(genre("top-songs"), from = "top-songs")
        assertEquals(listOf("charts", "top-songs"), entry.categories.map { it.item.id })
        // The card that opened the inner page is the outer page's to come back to, not Explore's.
        assertEquals("top-songs", entry.categories.first().back.id)
        assertEquals("charts", entry.back.id)
        entry.closeCategory()
        assertEquals("charts", entry.categories.single().item.id)
    }

    @Test
    fun theRailsExploreEntryLeavesEveryCategoryAndItsClaim() {
        val entry = entry()
        entry.openCategory(genre("chill"), from = "genre:chill:null")
        entry.openCategory(genre("focus"))
        entry.closeCategories()
        assertTrue(entry.categories.isEmpty())
        assertNull(entry.back.id)
    }

    @Test
    fun openingExploreAgainStartsOnItsMainPage() {
        val nav = ExploreNav()
        nav.open("home", emptyList())
        nav.entry!!.openCategory(genre("chill"))
        nav.open("library", emptyList())
        assertTrue(nav.entry!!.categories.isEmpty())
    }
}
