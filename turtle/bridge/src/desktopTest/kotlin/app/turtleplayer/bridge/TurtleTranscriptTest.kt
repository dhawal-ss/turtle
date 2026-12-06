package app.turtleplayer.bridge

import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.shared.api.lyrics.YouTubeLyricsApi
import com.metrolist.shared.api.lyrics.YouTubeTranscriptCue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurtleTranscriptTest {
    private val realApi = TurtleTranscript.api
    private val realLanguage = TurtleTranscript.language
    private val realBookText = TurtleTranscript.bookText
    private val realParsing = TurtleTranscript.parsing

    @AfterTest
    fun tearDown() {
        TurtleTranscript.api = realApi
        TurtleTranscript.language = realLanguage
        TurtleTranscript.bookText = realBookText
        TurtleTranscript.parsing = realParsing
    }

    @Test
    fun aBookReadsItsOwnTextAndFallsBackToItsCaptions() = runBlocking<Unit> {
        TurtleTranscript.language = { "en" }
        val captioned = FakeApi(player("""{"baseUrl":"https://x/tt?v=b","languageCode":"en","kind":"asr"}""")) {
            """<transcript><text start="0" dur="2">chapter one</text><text start="2" dur="2">it begins</text></transcript>"""
        }
        val bare = FakeApi(player()) { error("nothing to fetch") }
        val own = ReadAlongText(listOf(TranscriptLine(0L, "Chapter One."), TranscriptLine(2_000L, "It begins.")), fromBook = true, follows = true)
        val asked = mutableListOf<String>()

        TurtleTranscript.api = { captioned }
        TurtleTranscript.bookText = { title, _, cues, _ -> asked += "$title:${cues.size}"; GutenbergText.Found.Text(own) }
        assertEquals(own, TurtleTranscript.readAlong("own1", "Emma", "Jane Austen", book = true))
        assertEquals(listOf("Emma:2"), asked, "the captions go along, to time the text by")
        assertEquals(false, TurtleTranscript.readAlong("own1", "Emma", null, book = false)?.fromBook, "a podcast or lecture is never looked up as a book")
        assertEquals(1, asked.size)

        TurtleTranscript.bookText = { _, _, _, _ -> GutenbergText.Found.None }
        val captions = assertNotNull(TurtleTranscript.readAlong("own2", "Emma", null, book = true))
        assertEquals(listOf("chapter one it begins"), captions.lines.map { it.text })
        assertTrue(!captions.fromBook && captions.follows)

        TurtleTranscript.bookText = { _, _, _, _ -> GutenbergText.Found.Unreachable }
        assertEquals(false, TurtleTranscript.readAlong("own3", "Emma", null, book = true)?.fromBook, "the library being down still leaves the captions")
        TurtleTranscript.api = { bare }
        assertNull(TurtleTranscript.readAlong("own4", "Emma", null, book = true), "with no captions either, that is a failed load to retry")
        TurtleTranscript.bookText = { _, _, _, _ -> GutenbergText.Found.None }
        assertEquals(emptyList(), TurtleTranscript.readAlong("own5", "Emma", null, book = true)?.lines, "no captions and no text: nothing to read")
    }

    private fun track(url: String, language: String, auto: Boolean) = TurtleTranscript.Track(url, language, auto)

    private fun player(vararg tracks: String) =
        Json.parseToJsonElement("""{"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[${tracks.joinToString(",")}]}}}""").jsonObject

    private class FakeApi(val player: JsonObject, val text: (String) -> String) : YouTubeLyricsApi {
        val asked = mutableListOf<String>()

        override suspend fun watchNext(videoId: String): JsonObject = error("not used")

        override suspend fun browse(browseId: String): JsonObject = error("not used")

        override suspend fun browse(client: YouTubeClient, browseId: String): JsonObject = error("not used")

        override suspend fun player(videoId: String): JsonObject = player

        override suspend fun transcript(videoId: String): List<YouTubeTranscriptCue> = error("not used")

        override suspend fun getText(url: String): String {
            asked += url
            return text(url)
        }
    }

    @Test
    fun theSpokenLanguageIsReadBeforeATranslation() {
        val english = track("u/en-auto", "en", auto = true)
        val made = track("u/en-made", "en-GB", auto = false)
        val spanish = track("u/es", "es", auto = false)
        assertEquals("u/en-made", TurtleTranscript.pick(listOf(spanish, english, made), "es")?.url, "hand-made captions in the spoken language come first")
        assertEquals("u/en-auto", TurtleTranscript.pick(listOf(spanish, english), "es")?.url, "the automatic track is the words as spoken")
        assertEquals("u/es", TurtleTranscript.pick(listOf(track("u/fr", "fr", false), spanish), "es")?.url, "with no automatic track, the listener's language")
        assertEquals("u/fr", TurtleTranscript.pick(listOf(track("u/fr", "fr", false)), "es")?.url)
        assertNull(TurtleTranscript.pick(emptyList(), "en"))
    }

    @Test
    fun theCompactFormatIsAskedForWhateverTheUrlNamed() {
        assertEquals("https://x/api/timedtext?v=1&lang=en&fmt=srv1", TurtleTranscript.compactUrl(track("https://x/api/timedtext?v=1&lang=en", "en", true)))
        assertEquals("https://x/api/timedtext?v=1&fmt=srv1&lang=en", TurtleTranscript.compactUrl(track("https://x/api/timedtext?v=1&fmt=json3&lang=en", "en", true)))
    }

    @Test
    fun cuesAreReadFromBothCaptionFormatsWithTheirTextDecoded() {
        val srv1 = """<?xml version="1.0" encoding="utf-8" ?><transcript>
            <text start="0.5" dur="2.5">It is a truth
universally acknowledged,</text>
            <text start="3" dur="1.2">[Music]</text>
            <text start="4.25" dur="3">that a single man &amp;#39;in possession&amp;#39; of a good fortune &amp;amp; more</text>
            </transcript>"""
        val cues = TurtleTranscript.cues(srv1)
        assertEquals(listOf(500L, 4_250L), cues.map { it.startMs })
        assertEquals(3_000L, cues[0].endMs)
        assertEquals("It is a truth universally acknowledged,", cues[0].text)
        assertEquals("that a single man 'in possession' of a good fortune & more", cues[1].text)

        val srv3 = """<timedtext format="3"><body><p t="160" d="4240"><s>must</s><s t="320"> be in want</s></p><p t="4400" d="900">of a wife.</p></body></timedtext>"""
        val later = TurtleTranscript.cues(srv3)
        assertEquals(listOf(160L, 4_400L), later.map { it.startMs })
        assertEquals("must be in want", later[0].text)
        assertEquals(5_300L, later[1].endMs)
    }

    @Test
    fun fragmentsJoinIntoPassagesThatEndWithASentence() {
        fun cue(start: Long, text: String) = TurtleTranscript.Cue(start, start + 2_000, text)
        val cues = listOf(
            cue(0, "It is a truth universally acknowledged, that a single man in possession"),
            cue(2_000, "of a good fortune, must be in want of a wife."),
            cue(4_000, "However little known the feelings or views of such a man may be"),
            cue(6_000, "on his first entering a neighbourhood."),
            // A long pause starts a new passage even mid-sentence.
            cue(12_000, "Short one"),
            cue(14_000, ">> A new speaker starts their own."),
        )
        val lines = TurtleTranscript.passages(cues)
        assertEquals(listOf(0L, 4_000L, 12_000L, 14_000L), lines.map { it.startMs })
        assertTrue(lines[0].text.endsWith("in want of a wife."))
        assertEquals("Short one", lines[2].text)

        // Captions with no punctuation still break, at a short paragraph's length.
        val flat = (0 until 40).map { cue(it * 2_000L, "words without any punctuation at all") }
        val pieces = TurtleTranscript.passages(flat)
        assertTrue(pieces.size > 4, "unpunctuated captions should still be split")
        assertTrue(pieces.all { it.text.length <= 260 })
    }

    @Test
    fun aBookWithCaptionsIsFetchedOnceAndOneWithoutIsEmpty() = runBlocking<Unit> {
        TurtleTranscript.language = { "en" }
        val api = FakeApi(player("""{"baseUrl":"https://x/tt?v=book1&fmt=json3","languageCode":"en","kind":"asr"}""")) {
            """<transcript><text start="0" dur="2">Chapter one.</text><text start="2" dur="2">It begins.</text></transcript>"""
        }
        TurtleTranscript.api = { api }
        val lines = assertNotNull(TurtleTranscript.lines("book1"))
        assertEquals("Chapter one. It begins.", lines.joinToString(" ") { it.text })
        assertEquals(listOf("https://x/tt?v=book1&fmt=srv1"), api.asked)
        TurtleTranscript.lines("book1")
        assertEquals(1, api.asked.size, "a transcript already read is kept")

        TurtleTranscript.api = { FakeApi(player()) { error("nothing to fetch") } }
        assertEquals(emptyList(), TurtleTranscript.lines("book2")?.map { it.text })

        // A failed download is not an answer: null, so the pane can offer to try again.
        TurtleTranscript.api = { FakeApi(player("""{"baseUrl":"https://x/tt?v=book3","languageCode":"en","kind":"asr"}""")) { error("too large") } }
        assertNull(TurtleTranscript.lines("book3"))

        // Nor is a listed track that arrives empty: the captions exist and were not delivered.
        TurtleTranscript.api = { FakeApi(player("""{"baseUrl":"https://x/tt?v=book4","languageCode":"en","kind":"asr"}""")) { "" } }
        assertNull(TurtleTranscript.lines("book4"))
    }

    @Test
    fun captionsAreParsedOffTheCallersThread() = runBlocking<Unit> {
        // Shell asks from the UI thread: the caption file and its passages are worked through on [TurtleTranscript.parsing].
        val handed = java.util.concurrent.atomic.AtomicInteger()
        TurtleTranscript.parsing =
            object : kotlinx.coroutines.CoroutineDispatcher() {
                override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                    handed.incrementAndGet()
                    kotlinx.coroutines.Dispatchers.Default.dispatch(context, block)
                }
            }
        TurtleTranscript.language = { "en" }
        TurtleTranscript.api = {
            FakeApi(player("""{"baseUrl":"https://x/tt?v=off1","languageCode":"en","kind":"asr"}""")) {
                """<transcript><text start="0" dur="2">Chapter one.</text><text start="2" dur="2">It begins.</text></transcript>"""
            }
        }
        val lines = assertNotNull(TurtleTranscript.lines("off1"))
        assertEquals("Chapter one. It begins.", lines.joinToString(" ") { it.text })
        assertTrue(handed.get() >= 2, "both the cues and the passages are handed to the parsing dispatcher (${handed.get()})")
    }
}
