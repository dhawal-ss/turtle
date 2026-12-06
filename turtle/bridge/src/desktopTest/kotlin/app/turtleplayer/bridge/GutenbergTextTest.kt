package app.turtleplayer.bridge

import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GutenbergTextTest {
    private val realHttp = GutenbergText.http

    @AfterTest
    fun tearDown() {
        GutenbergText.http = realHttp
    }

    private fun entry(id: Int, title: String, author: String) =
        """<entry><updated>2026-12-05T00:13:54Z</updated><id>https://www.gutenberg.org/ebooks/$id.opds</id><title>$title</title><content type="text">$author</content><link type="image/png" href="data:image/png;base64,AAAA"/></entry>"""

    private fun feed(vararg entries: String) =
        """<?xml version="1.0" encoding="utf-8"?><feed><id>http://www.gutenberg.org/ebooks/search.opds/?query=x</id><title>Books: x</title>${entries.joinToString("")}</feed>"""

    private val file =
        "\uFEFFThe Project Gutenberg eBook of Emma\r\n\r\nTitle: Emma\r\n\r\nAuthor: Jane Austen\r\n\r\nLanguage: English\r\n\r\n" +
            "*** START OF THE PROJECT GUTENBERG EBOOK EMMA ***\r\n\r\n\r\nEMMA\r\n\r\nBy Jane Austen\r\n\r\n" +
            "[Illustration:\r\n\r\n      A plate\r\n      of the house]\r\n\r\nCONTENTS\r\n\r\nCHAPTER I\r\nCHAPTER II\r\n\r\n\r\nCHAPTER I\r\n\r\n" +
            "Emma Woodhouse, handsome, clever, and rich, with a comfortable home\r\nand happy disposition, seemed to unite some of the best blessings of\r\nexistence.\r\n\r\n" +
            "She was the _youngest_ of the two daughters.\r\n\r\n      *       *       *\r\n\r\nCHAPTER II\r\n\r\nMr. Weston was a native of Highbury.\r\n\r\n" +
            "*** END OF THE PROJECT GUTENBERG EBOOK EMMA ***\r\n\r\nUpdated editions will replace the previous one.\r\n"

    @Test
    fun theBooksTitleIsReadOutOfAnUploads() {
        fun title(upload: String) = GutenbergText.titleWords(upload).joinToString(" ")
        assertEquals("pride and prejudice", title("Pride & Prejudice by Jane Austen - Full AudioBook 🎧📖 | Greatest🌟AudioBooks"))
        assertEquals("a study in scarlet", title("A Study in Scarlet [Full Audiobook] by Sir Arthur Conan Doyle"))
        assertEquals("the great gatsby", title("THE GREAT GATSBY - F. Scott Fitzgerald [FULL AUDIOBOOK] CREATORS MIND"))
        assertEquals("the adventures of sherlock holmes", title("The Adventures of Sherlock Holmes by Arthur Conan Doyle - Full Audiobook"))
        assertEquals("dracula", title("📚 Dracula (abridged) 📖 Full Audiobook 🗣️ Read by Christopher Lee ✍️ Written by Bram Stoker"))
        assertEquals("les miserables", title("Full Audio Book | Les Misérables by Victor Hugo"))
        assertEquals("", title("FULL AUDIOBOOK"))
    }

    @Test
    fun onlyTheSameTitleIsACandidateAndTheNamedAuthorComesFirst() {
        val entries = GutenbergText.entries(
            feed(
                entry(31100, "The Complete Project Gutenberg Works of Jane Austen", "Jane Austen"),
                entry(99, "Pride and Prejudice", "Somebody Else"),
                entry(1342, "Pride and Prejudice", "Jane Austen"),
                entry(37431, "Pride and Prejudice, a play founded on Jane Austen&#x27;s novel", "Mrs. Steele MacKaye"),
                entry(84, "Frankenstein; Or, The Modern Prometheus", "Mary Wollstonecraft Shelley"),
            ),
        )
        assertEquals(listOf(31100, 99, 1342, 37431, 84), entries.map { it.id })
        assertEquals("Pride and Prejudice, a play founded on Jane Austen's novel", entries[3].title)

        val upload = GutenbergText.words("Pride & Prejudice by Jane Austen - Full AudioBook").toSet()
        val found = GutenbergText.candidates(entries, GutenbergText.titleWords("Pride & Prejudice by Jane Austen - Full AudioBook"), upload)
        assertEquals(listOf(1342, 99), found.map { it.entry.id }, "the collected works and the play are other books")
        assertEquals(listOf(true, false), found.map { it.namesAuthor })

        val monster = GutenbergText.candidates(entries, GutenbergText.titleWords("Frankenstein [Full Audiobook]"), setOf("frankenstein"))
        assertEquals(listOf(84), monster.map { it.entry.id }, "a subtitle after the semicolon is not part of the name")
        assertTrue(GutenbergText.candidates(entries, listOf("the"), upload).isEmpty())
    }

    @Test
    fun theTextIsTheBooksParagraphsWithoutTheNotices() {
        assertEquals("english", GutenbergText.language(file))
        val passages = GutenbergText.passages(file)
        assertEquals(
            listOf(
                "EMMA",
                "By Jane Austen",
                "CONTENTS",
                "CHAPTER I CHAPTER II",
                "CHAPTER I",
                "Emma Woodhouse, handsome, clever, and rich, with a comfortable home and happy disposition, seemed to unite some of the best blessings of existence.",
                "She was the youngest of the two daughters.",
                "CHAPTER II",
                "Mr. Weston was a native of Highbury.",
            ),
            passages,
        )
        assertEquals(listOf("only", "text"), GutenbergText.passages("only\n\ntext"), "an old file without the markers is read whole")
        assertEquals(
            listOf("Chapter I.", "It is a truth."),
            GutenbergText.passages("[Illustration: PRIDE AND PREJUDICE\n\n\n\nChapter I.]\n\nIt is a truth.\n\n[Illustration: A plate]"),
            "a heading drawn into a plate is kept",
        )
    }

    @Test
    fun aLongParagraphIsCutAtSentenceEnds() {
        val sentence = "Mr. Darcy walked on with Mrs. Hurst and said nothing at all to anybody for a quarter of an hour together."
        val pieces = GutenbergText.pieces(List(9) { sentence }.joinToString(" "))
        assertTrue(pieces.size >= 3)
        assertTrue(pieces.all { it.length <= 560 && it.startsWith("Mr. Darcy") && it.endsWith("together.") }, "never cut after \"Mr.\": $pieces")
        assertEquals(listOf("Short one."), GutenbergText.pieces("Short one."))
        val endless = List(120) { "word" }.joinToString(" ")
        assertTrue(GutenbergText.pieces(endless).all { it.length <= 340 }, "text with no sentence end is cut at a space")
    }

    @Test
    fun theStoryStartsAtItsFirstChapterNotAtTheContents() {
        val pages = listOf("EMMA", "CONTENTS", "Chapter I", "Chapter II", "PREFACE", "A word before.", "CHAPTER I.", "It begins.") + List(40) { "More of it, part $it." }
        assertEquals("CHAPTER I.", GutenbergText.story(pages).first())
        assertEquals(42, GutenbergText.story(pages).size)
        val plain = List(20) { "No chapters here, part $it." }
        assertEquals(plain, GutenbergText.story(plain))
    }

    @Test
    fun aBookWithoutCaptionsShowsItsTextOnlyWhenTheUploadNamesTheAuthor() = runBlocking<Unit> {
        val asked = mutableListOf<String>()
        GutenbergText.http = { url, _ ->
            asked += url
            GutenbergText.Answer.Body(if ("search.opds" in url) feed(entry(158, "Emma", "Jane Austen")) else file)
        }
        val named = GutenbergText.reading("Emma by Jane Austen | Full Audiobook", "Some Channel", emptyList(), "en")
        val text = assertIs<GutenbergText.Found.Text>(named).text
        assertTrue(text.fromBook)
        assertTrue(!text.follows, "with no captions there is nothing to time the text by")
        assertEquals("EMMA", text.lines.first().text)
        assertEquals(listOf("https://www.gutenberg.org/ebooks/search.opds/?query=emma", "https://www.gutenberg.org/cache/epub/158/pg158.txt"), asked)

        asked.clear()
        assertEquals(GutenbergText.Found.None, GutenbergText.reading("Emma - Full Audiobook", "Some Channel", emptyList(), "en"), "a title alone could be another Emma")
        assertEquals(1, asked.size, "and nothing is downloaded for it")
        assertEquals(GutenbergText.Found.None, GutenbergText.reading("Emma by Jane Austen", null, emptyList(), "fr"), "an English text is not a French reading's")

        GutenbergText.http = { _, _ -> GutenbergText.Answer.Failed }
        assertEquals(GutenbergText.Found.Unreachable, GutenbergText.reading("Emma by Jane Austen", null, emptyList(), "en"))
        assertEquals(GutenbergText.Found.None, GutenbergText.reading("Full Audiobook", null, emptyList(), "en"), "no title, no search")
    }

    @Test
    fun withCaptionsTheTextMustBeTheReading() = runBlocking<Unit> {
        val story = List(40) { "Passage $it tells of the ${listOf("river", "garden", "captain", "winter", "lantern")[it % 5]} number $it and what came of it afterwards in the year ${1800 + it * 3}." }
        val text = "Language: English\n\n*** START OF THE PROJECT GUTENBERG EBOOK TALES ***\n\n" + story.joinToString("\n\n") + "\n\n*** END OF THE PROJECT GUTENBERG EBOOK TALES ***\n"
        GutenbergText.http = { url, _ -> GutenbergText.Answer.Body(if ("search.opds" in url) feed(entry(7, "Tales", "A. Writer")) else text) }
        val words = story.joinToString(" ").lowercase().replace(Regex("[^a-z0-9 ]"), "").split(' ')
        val cues = words.chunked(8).mapIndexed { index, chunk -> TurtleTranscript.Cue(index * 3_000L, index * 3_000L + 3_000L, chunk.joinToString(" ")) }

        val found = assertIs<GutenbergText.Found.Text>(GutenbergText.reading("Tales [Full Audiobook]", null, cues, "en")).text
        assertTrue(found.fromBook && found.follows)
        assertEquals(story, found.lines.map { it.text })
        assertTrue(found.lines[20].startMs > 0)

        val other = List(60) { TurtleTranscript.Cue(it * 3_000L, it * 3_000L + 3_000L, "something else entirely is being said here number $it") }
        assertEquals(GutenbergText.Found.None, GutenbergText.reading("Tales [Full Audiobook]", null, other, "en"), "captions that are not this text keep their own words")
    }

    @Test
    fun aBookWithNoTextFileIsNoTextNotAnOutage() = runBlocking<Unit> {
        // The catalogue lists the book, but its plain-text file is not there (404): nothing to read,
        // which Read along shows as "No text for this one", not as a load to try again.
        GutenbergText.http = { url, _ -> if ("search.opds" in url) GutenbergText.Answer.Body(feed(entry(9001, "Ivanhoe", "Walter Scott"))) else GutenbergText.Answer.Missing }
        assertEquals(GutenbergText.Found.None, GutenbergText.reading("Ivanhoe by Walter Scott", null, emptyList(), "en"))

        // The same book when the file does not arrive is an outage.
        GutenbergText.http = { url, _ -> if ("search.opds" in url) GutenbergText.Answer.Body(feed(entry(9002, "Rob Roy", "Walter Scott"))) else GutenbergText.Answer.Failed }
        assertEquals(GutenbergText.Found.Unreachable, GutenbergText.reading("Rob Roy by Walter Scott", null, emptyList(), "en"))
    }
}
