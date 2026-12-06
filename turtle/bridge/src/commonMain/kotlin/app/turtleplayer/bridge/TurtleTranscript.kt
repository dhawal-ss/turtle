package app.turtleplayer.bridge

import com.metrolist.shared.api.lyrics.YouTubeLyricsApi
import com.metrolist.shared.state.GlobalYouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koin.mp.KoinPlatform

/** One passage of a read-along: what is said from [startMs] on. */
class TranscriptLine(val startMs: Long, val text: String)

/**
 * What Read along shows for a recording. [fromBook] is the book's own text from Project Gutenberg
 * instead of the upload's captions; [follows] is false when that text has no timing, because the
 * upload has no captions to take it from.
 */
class ReadAlongText(val lines: List<TranscriptLine>, val fromBook: Boolean, val follows: Boolean)

/**
 * A video's captions as text to read along with, for audiobooks and podcasts.
 *
 * Upstream's lyrics sources read captions too, but for songs: they ask for the word-timed format
 * and stop at 5,000 caption events and 4 MiB, so a ten-hour reading comes back empty. This asks for
 * the compact format (start, length, text), which keeps a book of about 35 hours under the same
 * download cap, and joins the short caption fragments into passages.
 */
object TurtleTranscript {
    internal var api: () -> YouTubeLyricsApi? = { KoinPlatform.getKoinOrNull()?.getOrNull<YouTubeLyricsApi>() }
    internal var language: () -> String = { GlobalYouTube.innerTube.locale.hl }

    internal var bookText: suspend (title: String, artist: String?, cues: List<Cue>, language: String) -> GutenbergText.Found = GutenbergText::reading

    /**
     * Where caption files are parsed and joined into passages. A long reading's file is up to 4 MiB,
     * tens of thousands of cues, and Shell asks from a composition's effect on the UI thread.
     */
    internal var parsing: CoroutineDispatcher = Dispatchers.Default

    private const val KEPT = 3
    private val lock = Mutex()
    private val kept = LinkedHashMap<String, ReadAlongText>()

    /** The passages of [videoId]'s captions: empty when the upload has none, null when they could not be fetched. */
    suspend fun lines(videoId: String): List<TranscriptLine>? = readAlong(videoId, "", null, book = false)?.lines

    /**
     * The text to read along with [videoId], null when it could not be fetched. A [book] reads
     * from its own text on Project Gutenberg when that text is this reading ([GutenbergText]), set
     * to the captions' timing; everything else, and a book with no such text, reads its captions.
     * No lines means there is nothing to read: no captions and no text.
     */
    suspend fun readAlong(videoId: String, title: String, artist: String?, book: Boolean): ReadAlongText? {
        val key = if (book) "book:$videoId" else videoId
        lock.withLock { kept[key] }?.let { return it }
        val found = fetch(videoId, title, artist, book) ?: return null
        lock.withLock {
            kept.remove(key)
            kept[key] = found
            while (kept.size > KEPT) kept.remove(kept.keys.first())
        }
        return found
    }

    private suspend fun fetch(videoId: String, title: String, artist: String?, book: Boolean): ReadAlongText? {
        val cues = captions(videoId) ?: return null
        if (book) {
            when (val found = bookText(title, artist, cues, language())) {
                is GutenbergText.Found.Text -> return found.text
                // Without captions the book's text was the only thing to show, so not reaching it is a failure to say.
                GutenbergText.Found.Unreachable -> if (cues.isEmpty()) return null
                GutenbergText.Found.None -> Unit
            }
        }
        return ReadAlongText(withContext(parsing) { passages(cues) }, fromBook = false, follows = true)
    }

    /** The caption cues of [videoId]: empty when the upload has none, null when they could not be fetched. */
    private suspend fun captions(videoId: String): List<Cue>? =
        try {
            val api = api() ?: return null
            val tracks = captionTracks(api.player(videoId))
            val url = pick(tracks, language())?.let(::compactUrl)
            // A listed track that comes back with no cues was not delivered, which is a failure, not "no captions".
            if (url == null) emptyList() else api.getText(url).let { xml -> withContext(parsing) { cues(xml) } }.ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    internal class Track(val url: String, val language: String, val auto: Boolean)

    internal class Cue(val startMs: Long, val endMs: Long, val text: String)

    internal fun captionTracks(player: JsonObject): List<Track> {
        val list = ((player["captions"] as? JsonObject)?.get("playerCaptionsTracklistRenderer") as? JsonObject)?.get("captionTracks") as? JsonArray
        return list.orEmpty().mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            val url = track.string("baseUrl") ?: return@mapNotNull null
            val auto = track.string("kind").equals("asr", ignoreCase = true) || track.string("vssId").orEmpty().startsWith("a.", ignoreCase = true)
            Track(url, track.string("languageCode").orEmpty(), auto)
        }
    }

    /**
     * The track to read: the words as spoken. The automatic track is in the language of the audio,
     * so a hand-made track in that language is best, then the automatic one; a translation only
     * when there is nothing else, the listener's own language first.
     */
    internal fun pick(tracks: List<Track>, preferred: String): Track? {
        fun base(code: String) = code.substringBefore('-').lowercase()
        val auto = tracks.firstOrNull { it.auto }
        val made = tracks.filter { !it.auto }
        return (auto?.let { spoken -> made.firstOrNull { base(it.language) == base(spoken.language) } })
            ?: auto
            ?: made.firstOrNull { base(it.language) == base(preferred) }
            ?: made.firstOrNull()
    }

    /** The caption URL asking for the compact format, whatever format it named before. */
    internal fun compactUrl(track: Track): String =
        if (FORMAT.containsMatchIn(track.url)) track.url.replace(FORMAT, "$1fmt=srv1") else "${track.url}&fmt=srv1"

    private val FORMAT = Regex("""([?&])fmt=[^&]*""")

    // srv1: <text start="1.23" dur="4.5">…</text>, in seconds. srv3, should YouTube answer with it: <p t="1230" d="4500">…</p>, in ms.
    private val SECONDS_CUE = Regex("""<text\b([^>]*)>(.*?)</text>""", RegexOption.DOT_MATCHES_ALL)
    private val MILLIS_CUE = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("""<[^>]+>""")
    private val SPACES = Regex("""\s+""")
    private val ENTITY = Regex("""&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,6});""")
    private val SOUND_ONLY = Regex("""^[\[(][^\])]*[\])]$""")

    // Compiled once: a long reading has tens of thousands of cues, two attributes each.
    private val ATTRIBUTES = listOf("start", "dur", "t", "d").associateWith { Regex("""\b$it="([0-9.]+)"""") }

    private fun attribute(attributes: String, name: String): Double? =
        ATTRIBUTES.getValue(name).find(attributes)?.groupValues?.get(1)?.toDoubleOrNull()

    /** The cues of a caption file, in order; sound notes such as "[Music]" are dropped. */
    internal fun cues(xml: String): List<Cue> {
        val seconds = SECONDS_CUE.findAll(xml).mapNotNull { m ->
            val start = attribute(m.groupValues[1], "start") ?: return@mapNotNull null
            val length = attribute(m.groupValues[1], "dur") ?: 0.0
            cue((start * 1000).toLong(), ((start + length) * 1000).toLong(), m.groupValues[2])
        }.toList()
        if (seconds.isNotEmpty()) return seconds
        return MILLIS_CUE.findAll(xml).mapNotNull { m ->
            val start = attribute(m.groupValues[1], "t") ?: return@mapNotNull null
            val length = attribute(m.groupValues[1], "d") ?: 0.0
            cue(start.toLong(), (start + length).toLong(), m.groupValues[2])
        }.toList()
    }

    private fun cue(startMs: Long, endMs: Long, raw: String): Cue? {
        // The text is escaped for XML and, in srv1, once more for HTML.
        val text = SPACES.replace(decode(decode(TAG.replace(raw, " "))), " ").trim()
        return if (text.isEmpty() || SOUND_ONLY.matches(text)) null else Cue(startMs, endMs, text)
    }

    internal fun decode(text: String): String =
        if ('&' !in text) text else ENTITY.replace(text) { m ->
            val name = m.groupValues[1]
            when {
                name.startsWith("#x") -> name.drop(2).toIntOrNull(16)?.let(::codePoint)
                name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePoint)
                else -> NAMED[name]
            } ?: m.value
        }

    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    private fun codePoint(code: Int): String? =
        when {
            code in 0x20..0xD7FF || code in 0xE000..0xFFFF -> code.toChar().toString()
            code in 0x10000..0x10FFFF -> charArrayOf((0xD800 + ((code - 0x10000) shr 10)).toChar(), (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()).concatToString()
            code == 0x0A || code == 0x09 -> " "
            else -> null
        }

    private const val SENTENCE_LENGTH = 90
    private const val LONGEST = 260
    private const val PAUSE_MS = 1_800L
    private val SENTENCE_END = Regex("""[.!?…]["'”’)\]]*$""")

    /**
     * Caption cues are a few words each. A passage runs to the end of a sentence once it is a
     * line or two long, breaks at a pause or a change of speaker (">>"), and never grows past a
     * short paragraph, so captions without punctuation still read in pieces.
     */
    internal fun passages(cues: List<Cue>): List<TranscriptLine> {
        val lines = ArrayList<TranscriptLine>()
        val text = StringBuilder()
        var startMs = 0L
        var endMs = 0L

        fun close() {
            if (text.isNotEmpty()) lines += TranscriptLine(startMs, text.toString())
            text.clear()
        }
        for (cue in cues) {
            if (text.isNotEmpty() && (cue.startMs - endMs > PAUSE_MS || cue.text.startsWith(">>") || text.length + cue.text.length > LONGEST)) close()
            if (text.isEmpty()) startMs = cue.startMs else text.append(' ')
            text.append(cue.text)
            endMs = maxOf(cue.endMs, cue.startMs)
            if (text.length >= SENTENCE_LENGTH && SENTENCE_END.containsMatchIn(text)) close()
        }
        close()
        return lines
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
