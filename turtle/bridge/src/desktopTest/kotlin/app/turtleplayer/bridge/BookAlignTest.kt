package app.turtleplayer.bridge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookAlignTest {
    private val vocabulary = (
        "river mountain window garden letter morning evening carriage captain doctor silver shadow winter summer " +
            "harbour village candle kitchen journey promise stranger whisper thunder meadow lantern bridge orchard " +
            "feather marble copper velvet autumn harvest cottage steeple anchor compass saddle ribbon pocket mirror " +
            "ladder basket chimney parlour curtain cellar garret blanket kettle pillow button thimble needle spindle " +
            "walked looked turned waited answered whispered remembered carried opened closed followed gathered " +
            "wandered listened promised gathered counted painted mended borrowed"
        ).split(' ')

    /** Passages of thirty words with their own punctuation, the same every run. */
    private fun book(passages: Int, seed: Long = 7L): List<String> {
        var state = seed
        fun next(): Int {
            state = state * 6364136223846793005L + 1442695040888963407L
            return ((state ushr 33) % vocabulary.size).toInt()
        }
        return (0 until passages).map { index ->
            val words = (0 until 30).map { vocabulary[next()] }
            "“${words.take(12).joinToString(" ").replaceFirstChar(Char::uppercase)},” said the captain; ${words.drop(12).joinToString(" ")}. End of ${index + 1}."
        }
    }

    private fun spoken(text: String): List<String> =
        text.lowercase().replace(Regex("[^a-z0-9' ]"), " ").split(' ').filter { it.isNotBlank() }

    /** Automatic captions of [read]: lower case, no punctuation, every ninth word misheard, seven words to a two-second cue. */
    private fun captions(read: List<String>, startMs: Long = 30_000L, intro: String = "this is a recording made for everybody to enjoy freely"): Pair<List<TurtleTranscript.Cue>, Map<String, Long>> {
        val words = ArrayList<String>()
        val firstWord = HashMap<String, Int>()
        read.forEach { passage ->
            firstWord[passage] = words.size
            words += spoken(passage)
        }
        val heard = words.mapIndexed { index, word -> if (index % 9 == 8) "um" else word }
        val cues = ArrayList<TurtleTranscript.Cue>()
        cues += TurtleTranscript.Cue(0L, 4_000L, intro)
        heard.chunked(7).forEachIndexed { index, chunk ->
            val start = startMs + index * 2_000L
            // Automatic cues run on over the next one.
            cues += TurtleTranscript.Cue(start, start + 4_000L, chunk.joinToString(" "))
        }
        val times = firstWord.mapValues { (_, at) -> startMs + (at / 7) * 2_000L + (at % 7) * 2_000L / 7 }
        return cues to times
    }

    @Test
    fun theBooksPassagesTakeTheCaptionsTiming() {
        val story = book(80)
        val pages = listOf("THE CAPTAIN'S WINTER", "Contents: one, two, three, four, five, six, seven, eight, nine, ten, eleven, twelve and thirteen besides.") + story +
            listOf("Transcriber's note: spelling and hyphenation were left as they were printed in the first edition of this work.")
        val (cues, times) = captions(story)

        val lines = assertNotNull(BookAlign.align(pages, cues))
        assertEquals(story, lines.map { it.text }, "the read passages, in order, with the book's own punctuation; unread pages left out")
        lines.forEach { line ->
            val off = line.startMs - times.getValue(line.text)
            assertTrue(off in -2_100L..2_100L, "\"${line.text.take(30)}\" is $off ms from where it is read")
        }
        assertTrue(lines.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
    }

    @Test
    fun anotherTextIsNotThisReading() {
        val (cues, _) = captions(book(80))
        assertNull(BookAlign.align(book(80, seed = 99L), cues), "a different book shares no runs of words in order")
        assertNull(BookAlign.align(listOf("Too short."), cues))
        assertNull(BookAlign.align(book(80), emptyList()))
    }

    @Test
    fun whatAnAbridgedReadingSkipsIsLeftOut() {
        val story = book(90)
        val read = story.take(30) + story.drop(50)
        val (cues, times) = captions(read)

        val lines = assertNotNull(BookAlign.align(story, cues))
        assertEquals(read, lines.map { it.text })
        val resumed = lines.first { it.text == story[50] }
        assertTrue(resumed.startMs - times.getValue(story[50]) in -2_100L..2_100L, "the text picks up where the reading does")
    }

    @Test
    fun oneChapterOfABookFindsItsPlaceInTheWholeText() {
        val story = book(120)
        val chapter = story.subList(60, 75)
        val (cues, _) = captions(chapter, startMs = 5_000L)

        val lines = assertNotNull(BookAlign.align(story, cues))
        assertEquals(chapter.toList(), lines.map { it.text })
    }
}
