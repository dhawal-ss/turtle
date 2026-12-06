package app.turtleplayer.bridge

import com.metrolist.shared.network.bodyAsTextLimited
import com.metrolist.shared.network.createHttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A book's own text from Project Gutenberg, for reading along with a recording of it.
 *
 * Project Gutenberg is a free library of books out of copyright, open to everyone with no account
 * or key. Its catalogue search (the OPDS feed it publishes for reading apps) finds the book by the
 * title of the upload, and the plain-text edition is read once per book. What goes out is the
 * book's title, as a search; nothing about the listener.
 *
 * A match by title is only a candidate. With captions, [BookAlign] decides: the text is used when
 * the captions are a reading of it, and each passage takes the captions' timing. Without captions
 * nothing can be checked against the audio, so the text is shown only when the upload names the
 * book's title exactly and its author, and it does not follow the reading.
 */
internal object GutenbergText {
    class Entry(val id: Int, val title: String, val author: String)

    class Book(val id: Int, val language: String?, val passages: List<String>)

    class Candidate(val entry: Entry, val namesAuthor: Boolean)

    sealed interface Found {
        class Text(val text: ReadAlongText) : Found

        /** No edition of this book, or none that is this reading. */
        data object None : Found

        /** Project Gutenberg did not answer. */
        data object Unreachable : Found
    }

    private const val SEARCH = "https://www.gutenberg.org/ebooks/search.opds/?query="
    private const val AGENT = "Mozilla/5.0 (compatible; book reader)"
    private const val FEED_LIMIT = 1024 * 1024
    private const val TEXT_LIMIT = 6 * 1024 * 1024

    /** Editions tried against the captions: the most read first, then two more for another edition's wording. */
    private const val TRIED = 3
    private const val KEPT = 2

    /** What the library answered for one address. */
    sealed interface Answer {
        class Body(val text: String) : Answer

        /** It has no such file (404 or 410): an answer, not an outage. */
        data object Missing : Answer

        /** No usable answer: the connection failed, the file was too large, or another error. */
        data object Failed : Answer
    }

    internal var http: suspend (url: String, limit: Int) -> Answer = ::get

    private val client by lazy { createHttpClient() }
    private val lock = Mutex()
    private val kept = LinkedHashMap<Int, Book>()

    private suspend fun get(url: String, limit: Int): Answer {
        // A connection that drops is tried once more; an answer that is not the file is final.
        repeat(2) {
            try {
                return client.prepareGet(url) { header(HttpHeaders.UserAgent, AGENT) }.execute { response ->
                    when {
                        response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.Gone -> Answer.Missing
                        response.status.isSuccess() -> response.bodyAsTextLimited(limit)?.let(Answer::Body) ?: Answer.Failed
                        else -> Answer.Failed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Try again, then give up.
            }
        }
        return Answer.Failed
    }

    /**
     * The text for a reading uploaded as [title] by [artist], timed by [cues] when there are any.
     * [language] is the listener's content language ("en"), which a text shown without captions
     * to check it against must be in.
     */
    suspend fun reading(title: String, artist: String?, cues: List<TurtleTranscript.Cue>, language: String): Found {
        val wanted = titleWords(title)
        if (wanted.isEmpty()) return Found.None
        val feed = (http(SEARCH + wanted.joinToString("+"), FEED_LIMIT) as? Answer.Body)?.text ?: return Found.Unreachable
        val upload = (words(title) + words(artist.orEmpty())).toSet()
        var unreachable = false
        for (candidate in candidates(entries(feed), wanted, upload).take(TRIED)) {
            // Without captions the author's name is the only other evidence, so there is nothing to download for.
            if (cues.isEmpty() && !candidate.namesAuthor) continue
            val book =
                when (val loaded = book(candidate.entry.id)) {
                    is Loaded.Read -> loaded.book
                    // A catalogue entry with no plain text (an audio-only one, say) is no text, not an outage.
                    Loaded.Missing -> continue
                    Loaded.Failed -> {
                        unreachable = true
                        continue
                    }
                }
            if (cues.isNotEmpty()) {
                val lines = withContext(Dispatchers.Default) { BookAlign.align(book.passages, cues) }
                if (lines != null) return Found.Text(ReadAlongText(lines, fromBook = true, follows = true))
            } else if (inLanguage(book, language)) {
                return Found.Text(ReadAlongText(story(book.passages).map { TranscriptLine(0L, it) }, fromBook = true, follows = false))
            }
        }
        return if (unreachable) Found.Unreachable else Found.None
    }

    private sealed interface Loaded {
        class Read(val book: Book) : Loaded

        /** The library has no plain-text file for it, or one with no text in it. */
        data object Missing : Loaded

        data object Failed : Loaded
    }

    private suspend fun book(id: Int): Loaded {
        lock.withLock { kept[id] }?.let { return Loaded.Read(it) }
        // The file itself: the catalogue's own link (/ebooks/<id>.txt.utf-8) redirects to plain http, which is not followed.
        val raw =
            when (val answer = http("https://www.gutenberg.org/cache/epub/$id/pg$id.txt", TEXT_LIMIT)) {
                is Answer.Body -> answer.text
                Answer.Missing -> return Loaded.Missing
                Answer.Failed -> return Loaded.Failed
            }
        val book = withContext(Dispatchers.Default) { Book(id, language(raw), passages(raw)) }
        if (book.passages.isEmpty()) return Loaded.Missing
        lock.withLock {
            kept[id] = book
            while (kept.size > KEPT) kept.remove(kept.keys.first())
        }
        return Loaded.Read(book)
    }

    // ---- The catalogue ----

    private val ENTRY = Regex("""<entry>(.*?)</entry>""", RegexOption.DOT_MATCHES_ALL)
    private val ENTRY_ID = Regex("""<id>[^<]*/ebooks/(\d+)\.opds</id>""")
    private val ENTRY_TITLE = Regex("""<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
    private val ENTRY_AUTHOR = Regex("""<content type="text">(.*?)</content>""", RegexOption.DOT_MATCHES_ALL)

    /** The books of a catalogue search, in its order: the most downloaded first. */
    internal fun entries(feed: String): List<Entry> =
        ENTRY.findAll(feed).mapNotNull { m ->
            val id = ENTRY_ID.find(m.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val title = ENTRY_TITLE.find(m.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
            val author = ENTRY_AUTHOR.find(m.groupValues[1])?.groupValues?.get(1).orEmpty()
            Entry(id, TurtleTranscript.decode(title).trim(), TurtleTranscript.decode(author).trim())
        }.toList()

    private val ARTICLES = setOf("the", "a", "an")
    private val NOISE = setOf("full", "audiobook", "audiobooks", "audio", "unabridged", "complete", "free")
    private val BRACKETS = Regex("""\[[^\]]*\]|\([^)]*\)""")
    private val SEPARATORS = Regex("""\||:| - | – | — """)
    private val CREDITS = listOf(" read by ", " narrated by ", " written by ")
    private val FOLDED = mapOf(
        'à' to 'a', 'á' to 'a', 'â' to 'a', 'ä' to 'a', 'ã' to 'a', 'å' to 'a', 'ç' to 'c', 'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
        'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i', 'ñ' to 'n', 'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'ö' to 'o', 'õ' to 'o',
        'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u', 'ý' to 'y',
    )

    private fun fold(text: String): String =
        buildString(text.length) {
            for (c in text.lowercase()) append(if (c == '&') " and " else FOLDED[c] ?: c)
        }.replace("audio book", "audiobook")

    /** The words of [text], in lower case without accents; an apostrophe inside a word is dropped. */
    internal fun words(text: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        for (c in fold(text)) {
            if (c.isLetterOrDigit()) {
                word.append(c)
            } else if (word.isNotEmpty() && (c == '\'' || c == '’')) {
                continue
            } else if (word.isNotEmpty()) {
                out += word.toString()
                word.clear()
            }
        }
        if (word.isNotEmpty()) out += word.toString()
        return out
    }

    /**
     * The book's title out of an upload's: "Pride & Prejudice by Jane Austen - Full AudioBook |
     * Greatest AudioBooks" is "pride and prejudice". It is the first part of the title that still
     * says something once brackets, credits and "full audiobook" are gone, up to its "by".
     */
    internal fun titleWords(uploadTitle: String): List<String> {
        var text = " " + BRACKETS.replace(fold(uploadTitle), " | ") + " "
        for (credit in CREDITS) text = text.substringBefore(credit)
        for (part in SEPARATORS.split(text)) {
            val found = words(part.substringBefore(" by ")).filter { it !in NOISE }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    /**
     * The entries that are the wanted book: the same title, give or take an article and the
     * subtitle after a semicolon ("Frankenstein; Or, The Modern Prometheus"). The catalogue's
     * order is kept, with editions whose author the upload names first.
     */
    internal fun candidates(entries: List<Entry>, wanted: List<String>, upload: Set<String>): List<Candidate> {
        val want = wanted.filter { it !in ARTICLES }.toSet()
        if (want.isEmpty()) return emptyList()
        return entries
            .filter { entry ->
                val full = words(entry.title).filter { it !in ARTICLES }.toSet()
                val main = words(entry.title.split(';', ':').first()).filter { it !in ARTICLES }.toSet()
                want == main || want == full
            }
            .map { entry -> Candidate(entry, words(entry.author).any { it.length >= 4 && it in upload }) }
            .sortedByDescending { it.namesAuthor }
    }

    // ---- The text ----

    private val START = Regex("""\*\*\* ?START OF (?:THE|THIS) PROJECT GUTENBERG EBOOK[^*]*\*\*\*""", RegexOption.IGNORE_CASE)
    private val END = Regex("""\*\*\* ?END OF (?:THE|THIS) PROJECT GUTENBERG EBOOK""", RegexOption.IGNORE_CASE)
    private val LANGUAGE = Regex("""^Language:[ \t]*(.+?)[ \t]*$""", RegexOption.MULTILINE)
    private val ILLUSTRATION = Regex("""\[Illustration[^\]]*\]""", RegexOption.IGNORE_CASE)
    private val HEADING_IN_PLATE = Regex("""(?:chapter|book|part|volume|stave|letter)\s+[ivxlc\d]+\.?(?=\s*\]$)""", RegexOption.IGNORE_CASE)
    private val BLANK_LINE = Regex("""\n[ \t]*(?:\n[ \t]*)+""")
    private val SPACES = Regex("""\s+""")
    private val OPENING = Regex("""^(?:chapter|book|part|volume|stave|letter|canto|act)\s+(?:1|i|one|the first|first)\b[\s.:—-]*.{0,60}$""", RegexOption.IGNORE_CASE)
    private val LANGUAGES = mapOf(
        "en" to "english", "fr" to "french", "de" to "german", "es" to "spanish", "it" to "italian", "pt" to "portuguese",
        "nl" to "dutch", "sv" to "swedish", "fi" to "finnish", "da" to "danish", "pl" to "polish", "ru" to "russian",
    )

    private const val LONGEST = 340
    private const val SHORTEST = 120
    private const val HARD = 560
    private val TITLES = setOf("mr", "mrs", "ms", "dr", "st", "messrs", "col", "capt", "rev", "hon", "esq", "vol", "no", "jr", "sr", "prof", "gen", "lieut", "mme", "mlle")

    private fun unix(raw: String): String = raw.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')

    /** The language the file says it is in ("english"), from the lines above the text. */
    internal fun language(raw: String): String? {
        val text = unix(raw)
        val head = text.substring(0, START.find(text)?.range?.first ?: minOf(text.length, 4_000))
        return LANGUAGE.find(head)?.groupValues?.get(1)?.lowercase()
    }

    private fun inLanguage(book: Book, code: String): Boolean {
        val wanted = LANGUAGES[code.substringBefore('-').lowercase()] ?: return true
        return book.language == null || wanted in book.language
    }

    /**
     * The book as passages to read: its paragraphs, unwrapped, without Project Gutenberg's own
     * notice before and after the text. A long paragraph is cut at sentence ends, so a passage is
     * never more than a short screenful and a tap lands near what was tapped.
     */
    internal fun passages(raw: String): List<String> {
        val text = unix(raw)
        val from = START.find(text)?.range?.last?.plus(1) ?: 0
        val to = END.find(text, from)?.range?.first ?: text.length
        // An illustrated edition can draw a chapter's heading into its plate ("[Illustration: ... Chapter I.]"): the heading stays.
        val body = ILLUSTRATION.replace(text.substring(from, to)) { plate -> "\n\n" + HEADING_IN_PLATE.find(plate.value)?.value.orEmpty() + "\n\n" }
        return BLANK_LINE.split(body)
            .map { SPACES.replace(it.replace("_", ""), " ").trim() }
            .filter { block -> block.any { it.isLetterOrDigit() } }
            .flatMap(::pieces)
    }

    internal fun pieces(paragraph: String): List<String> {
        if (paragraph.length <= LONGEST) return listOf(paragraph)
        val out = ArrayList<String>()
        var start = 0
        while (paragraph.length - start > LONGEST) {
            var cut = -1
            // The last sentence end that keeps the piece within the length, then the first one after it.
            var at = start + LONGEST
            while (cut < 0 && at > start + SHORTEST) {
                if (endsSentence(paragraph, at)) cut = at
                at--
            }
            at = start + LONGEST + 1
            while (cut < 0 && at < minOf(paragraph.length, start + HARD)) {
                if (endsSentence(paragraph, at)) cut = at
                at++
            }
            if (cut < 0) cut = paragraph.lastIndexOf(' ', start + LONGEST)
            if (cut <= start) break
            out += paragraph.substring(start, cut).trim()
            start = cut + 1
        }
        paragraph.substring(start).trim().takeIf { it.isNotEmpty() }?.let { out += it }
        return out
    }

    /** True when the space at [space] follows the end of a sentence: not "Mr." or an initial, and a capital or a quote comes next. */
    private fun endsSentence(text: String, space: Int): Boolean {
        if (text[space] != ' ' || space + 1 >= text.length) return false
        val next = text[space + 1]
        if (next.isLetter() && !next.isUpperCase()) return false
        var at = space - 1
        while (at >= 0 && text[at] in "\"'”’)]") at--
        if (at < 0) return false
        if (text[at] in "!?…") return true
        if (text[at] != '.') return false
        var wordStart = at
        while (wordStart > 0 && text[wordStart - 1].isLetter()) wordStart--
        val word = text.substring(wordStart, at).lowercase()
        return word.length > 1 && word !in TITLES
    }

    /**
     * Where the story starts, for a text shown without captions to drop the unread pages by: the
     * last "Chapter I" (or "Book One", "Stave I") in the first quarter, which is the heading
     * itself and not its line in the contents.
     */
    internal fun story(passages: List<String>): List<String> {
        val first = passages.take(passages.size / 4).indexOfLast { it.length <= 90 && OPENING.matches(it) }
        return if (first > 0) passages.drop(first) else passages
    }
}
