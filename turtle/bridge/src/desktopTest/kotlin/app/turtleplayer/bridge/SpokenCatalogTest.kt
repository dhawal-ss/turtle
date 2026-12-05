package app.turtleplayer.bridge

import com.metrolist.shared.model.PodcastItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpokenCatalogTest {
    @Test
    fun aShowIsFoundUnderTheTitleYouTubeMusicGivesIt() {
        assertTrue(SpokenCatalog.sameShow("The Joe Rogan Experience", "The Joe Rogan Experience"))
        assertTrue(SpokenCatalog.sameShow("Armchair Expert", "Armchair Expert with Dax Shepard"))
        assertTrue(SpokenCatalog.sameShow("This Past Weekend", "This Past Weekend w/ Theo Von"))
        assertTrue(SpokenCatalog.sameShow("The Diary Of A CEO", "The Diary Of A CEO with Steven Bartlett"))
        assertTrue(SpokenCatalog.sameShow("Morbid", "Morbid: A True Crime Podcast"))
        assertTrue(SpokenCatalog.sameShow("Lex Fridman Podcast", "Lex Fridman"))
        assertTrue(SpokenCatalog.sameShow("Hardcore History", "Dan Carlin's Hardcore History"))
        assertTrue(SpokenCatalog.sameShow("All-In", "All-In with Chamath, Jason, Sacks & Friedberg"))
        assertTrue(SpokenCatalog.sameShow("Conan O'Brien Needs A Friend", "Conan O’Brien Needs a Friend"))
        assertTrue(SpokenCatalog.sameShow("Waveform: The MKBHD Podcast", "Waveform"))
        assertTrue(SpokenCatalog.sameShow("PBS NewsHour", "PBS NewsHour Full Episodes"))
        assertTrue(SpokenCatalog.sameShow("Casefile", "Casefile episodes"))
    }

    @Test
    fun aSimilarlyNamedShowIsNotMistakenForIt() {
        assertFalse(SpokenCatalog.sameShow("The Daily", "The Daily Show: Ears Edition"))
        assertFalse(SpokenCatalog.sameShow("Serial", "Serial Killers"))
        assertFalse(SpokenCatalog.sameShow("The Rest Is History", "The Rest Is Politics"))
        assertFalse(SpokenCatalog.sameShow("Crime Junkie", "Crime Junkie Fans Talk About Every Single True Crime Case"))
        assertFalse(SpokenCatalog.sameShow("Huberman Lab", ""))
    }

    @Test
    fun aReadingMustNameTheWholeTitle() {
        val seed = BookSeed("The Count of Monte Cristo", "Alexandre Dumas")
        assertTrue(SpokenCatalog.isReadingOf(seed, "THE COUNT OF MONTE CRISTO by Alexandre Dumas - FULL AudioBook (Part 1)"))
        assertFalse(SpokenCatalog.isReadingOf(seed, "The Three Musketeers by Alexandre Dumas | Full Audiobook"))
        assertTrue(SpokenCatalog.isReadingOf(BookSeed("Winnie-the-Pooh", "A. A. Milne"), "Winnie the Pooh (Unabridged) | A. A. Milne"))
    }

    @Test
    fun aChapterOrALaterPartIsNotTheBook() {
        val whole = SpokenCatalog.Extent.WHOLE
        val fragment = SpokenCatalog.Extent.FRAGMENT
        assertEquals(whole, SpokenCatalog.extent("Pride and Prejudice by Jane Austen | Full Audiobook"))
        assertEquals(whole, SpokenCatalog.extent("Audio Book 1984 (Unabridged)"))
        assertEquals(whole, SpokenCatalog.extent("Meditations – Marcus Aurelius | Full Audiobook"))
        assertEquals(SpokenCatalog.Extent.FIRST_PART, SpokenCatalog.extent("THE COUNT OF MONTE CRISTO - FULL AudioBook (Part 1)"))
        assertEquals(SpokenCatalog.Extent.FIRST_PART, SpokenCatalog.extent("War and Peace, Book One | Audiobook"))
        assertEquals(fragment, SpokenCatalog.extent("Pride and Prejudice – Volume 2 (Complete Audiobook) | Jane Austen"))
        assertEquals(fragment, SpokenCatalog.extent("AudioBook The Picture of Dorian Gray by Oscar Wilde Chapter 11"))
        assertEquals(fragment, SpokenCatalog.extent("Frankenstein Evolution: A True Story! #frankenstein #audiobook"))
        assertEquals(fragment, SpokenCatalog.extent("Dracula Audiobook Pt. III"))
        assertEquals(fragment, SpokenCatalog.extent("(4) Les Miserables By Victor Hugo. Audiobook, full length"))
        assertEquals(SpokenCatalog.Extent.FIRST_PART, SpokenCatalog.extent("(1) Don Quixote by Miguel de Cervantes. Full Length Audiobook."))
    }

    @Test
    fun aReadingThatNamesTheAuthorIsKnownByTheSurname() {
        val seed = BookSeed("Frankenstein", "Mary Shelley")
        assertTrue(SpokenCatalog.namesAuthor(seed, "Frankenstein by Mary Wollstonecraft Shelley (Full Audiobook)"))
        assertFalse(SpokenCatalog.namesAuthor(seed, "Frankenstein Evolution: A True Story!"))
    }

    @Test
    fun everyAudiobookCategoryLeadsWithKnownBooksAndNoListRepeatsAName() {
        AudiobookCategory.entries.forEach { category ->
            val seeds = assertNotNull(SpokenCatalog.books[category], "$category has no known books")
            assertTrue(seeds.size >= 6, "$category has only ${seeds.size} known books")
            assertEquals(seeds.size, seeds.map { it.title }.distinct().size, "$category repeats a book")
        }
        assertEquals(SpokenCatalog.popularShows.size, SpokenCatalog.popularShows.distinct().size)
        PodcastCategory.entries.forEach { category ->
            assertEquals(category.shows.size, category.shows.distinct().size, "$category repeats a show")
            assertTrue(category.shows.size >= 10, "$category has only ${category.shows.size} shows")
        }
        // Every popular show also sits in a category, so a category page never lacks the headline names.
        val categorized = PodcastCategory.entries.flatMap { it.shows }.toSet()
        assertEquals(emptyList(), SpokenCatalog.popularShows.filterNot { it in categorized })
    }

    @Test
    fun showLookupsSurviveARestartFoundOrNot() {
        val found = PodcastItem(id = "MPSPabc", title = "Huberman Lab", thumbnail = "https://img/h.jpg", author = "Scicomm Media", channelId = "UC1")
        val saved = TurtleSpoken.encodeLookups(
            mapOf("Huberman Lab" to TurtleSpoken.ShowLookup(found, 1_700_000_000_000L), "No Such Show" to TurtleSpoken.ShowLookup(null, 1_700_000_100_000L)),
        )

        val restored = TurtleSpoken.decodeLookups(saved)

        val show = assertNotNull(restored["Huberman Lab"]?.show)
        assertEquals(listOf("MPSPabc", "Huberman Lab", "https://img/h.jpg", "Scicomm Media", "UC1"), listOf(show.id, show.title, show.thumbnail, show.author, show.channelId))
        assertNull(assertNotNull(restored["No Such Show"]).show)
        assertEquals(1_700_000_100_000L, restored["No Such Show"]?.atMs)
        assertEquals(emptyMap(), TurtleSpoken.decodeLookups(null))
    }

    @Test
    fun aFoundShowIsKeptLongerThanAMissingOne() {
        val day = 24 * 60 * 60_000L
        val show = PodcastItem(id = "MPSPabc", title = "Huberman Lab", thumbnail = null)
        assertFalse(TurtleSpoken.ShowLookup(show, 0L).isStale(now = 10 * day))
        assertTrue(TurtleSpoken.ShowLookup(show, 0L).isStale(now = 15 * day))
        assertTrue(TurtleSpoken.ShowLookup(null, 0L).isStale(now = 2 * day))
    }
}
