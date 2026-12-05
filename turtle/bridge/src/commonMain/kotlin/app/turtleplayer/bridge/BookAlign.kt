package app.turtleplayer.bridge

/**
 * Sets a book's own text to the timing of a reading of it.
 *
 * A reading's captions on YouTube carry the timing, and automatic ones carry little else: no
 * punctuation, no paragraphs, misheard names. The book's text has all of that and no timing. The
 * two are the same words in the same order, so runs of four words that occur once in the book and
 * once in the captions pin one to the other, and each passage of the book starts when the captions
 * reach its first word.
 *
 * It also answers whether the text is this reading's at all: another book, another translation or
 * a retelling shares almost no such runs in order, and comes back null.
 */
internal object BookAlign {
    /** Words in a run. Four is long enough to occur once in a novel and short enough to survive a misheard word nearby. */
    private const val RUN = 4
    private const val POSITION_BITS = 24
    private const val POSITION_MASK = (1L shl POSITION_BITS) - 1
    private const val MOST_WORDS = 1 shl POSITION_BITS

    /** The share of the captions' runs that must be pinned to the book. A true reading pins about half; another text well under a hundredth. */
    internal const val LEAST_SHARE = 0.15
    internal const val LEAST_PINS = 12

    /** How much longer than the reading between two pins the book may be, before the passages between count as not read. */
    private const val STRETCH = 1.5
    private const val SLACK_WORDS = 12

    /**
     * [passages] with the time each is reached in [cues]; null when the captions are not a reading
     * of this text. Passages the reading skips (front matter, notes, cuts in an abridgement) are
     * left out.
     */
    fun align(passages: List<String>, cues: List<TurtleTranscript.Cue>): List<TranscriptLine>? {
        val book = Words()
        val starts = IntArray(passages.size + 1)
        passages.forEachIndexed { index, passage ->
            starts[index] = book.size
            book.read(passage)
        }
        starts[passages.size] = book.size

        val said = Words()
        val times = Longs()
        cues.forEachIndexed { index, cue ->
            val from = said.size
            said.read(cue.text)
            val count = said.size - from
            // Automatic cues overlap the next one; a word is said before the next cue starts.
            val next = cues.getOrNull(index + 1)?.startMs ?: Long.MAX_VALUE
            val end = if (next > cue.startMs) minOf(cue.endMs, next) else cue.endMs
            val length = (end - cue.startMs).coerceAtLeast(0)
            for (word in 0 until count) times.add(cue.startMs + length * word / count)
        }
        if (book.size < RUN || said.size < RUN || book.size >= MOST_WORDS || said.size >= MOST_WORDS) return null

        val pins = pins(book, said) ?: return null
        val lines = ArrayList<TranscriptLine>()
        var last = 0L
        for (index in passages.indices) {
            val from = starts[index]
            val to = starts[index + 1]
            if (to == from) continue
            val at = pins.place(from, to, said.size) ?: continue
            val time = maxOf(times[at.coerceIn(0, said.size - 1)], last)
            last = time
            lines += TranscriptLine(time, passages[index])
        }
        return lines.takeIf { it.size >= 2 }
    }

    /** Where words of the book are said: book word [book] is caption word [said], both rising. */
    internal class Pins(val book: IntArray, val said: IntArray) {
        val size get() = book.size

        /** The caption word at which the passage of book words [from] until [to] starts, or null when it is not read. */
        fun place(from: Int, to: Int, saidWords: Int): Int? {
            // The last pin at or before the passage's first word.
            var low = 0
            var high = size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (book[mid] <= from) low = mid + 1 else high = mid
            }
            val before = low - 1
            val after = low
            val pinned = (after < size && book[after] < to) || (before >= 0 && book[before] + RUN > from)
            return when {
                // Outside the pins only what touches them is kept: a heading read with the first passage, "The End" after the last.
                // The pages before and after (contents, notes) are as long as a spoken introduction, so length cannot tell them apart.
                before < 0 -> {
                    val wait = book[0] - from
                    if (!pinned && wait > SLACK_WORDS) null else (said[0] - wait).coerceAtLeast(0)
                }
                after >= size -> {
                    val run = to - book[before]
                    if (!pinned && run > SLACK_WORDS + RUN) null else (said[before] + (from - book[before])).coerceAtMost(saidWords - 1)
                }
                else -> {
                    val bookGap = book[after] - book[before]
                    val saidGap = said[after] - said[before]
                    if (!pinned && bookGap > saidGap * STRETCH + SLACK_WORDS) return null
                    // Counted from the nearer pin, so a heading goes with the text it is read with.
                    val forward = from - book[before]
                    val back = book[after] - from
                    val at = if (forward <= back) said[before] + forward else said[after] - back
                    at.coerceIn(said[before], said[after])
                }
            }
        }
    }

    /** The pins between [book] and [said], or null when too few of the captions' runs are found in the book. */
    internal fun pins(book: Words, said: Words): Pins? {
        val bookRuns = runs(book)
        val saidRuns = runs(said)
        // Runs that occur exactly once on each side, as (book position, caption position).
        val pairs = Longs()
        var i = 0
        var j = 0
        while (i < bookRuns.size && j < saidRuns.size) {
            val a = bookRuns[i] ushr POSITION_BITS
            val b = saidRuns[j] ushr POSITION_BITS
            var iEnd = i
            var jEnd = j
            if (a <= b) {
                iEnd = i + 1
                while (iEnd < bookRuns.size && bookRuns[iEnd] ushr POSITION_BITS == a) iEnd++
            }
            if (b <= a) {
                jEnd = j + 1
                while (jEnd < saidRuns.size && saidRuns[jEnd] ushr POSITION_BITS == b) jEnd++
            }
            if (a == b && iEnd - i == 1 && jEnd - j == 1) {
                pairs.add(((bookRuns[i] and POSITION_MASK) shl POSITION_BITS) or (saidRuns[j] and POSITION_MASK))
            }
            i = iEnd
            j = jEnd
        }
        if (pairs.size == 0) return null
        val byBook = pairs.toArray().also { it.sort() }

        // The longest run of pairs that also rises in the captions: a chance match is out of order.
        val count = byBook.size
        val ends = IntArray(count)
        val previous = IntArray(count)
        var length = 0
        for (x in 0 until count) {
            val at = byBook[x] and POSITION_MASK
            var low = 0
            var high = length
            while (low < high) {
                val mid = (low + high) ushr 1
                if (byBook[ends[mid]] and POSITION_MASK < at) low = mid + 1 else high = mid
            }
            previous[x] = if (low > 0) ends[low - 1] else -1
            ends[low] = x
            if (low == length) length++
        }
        if (length < LEAST_PINS || length < saidRuns.size * LEAST_SHARE) return null
        val bookAt = IntArray(length)
        val saidAt = IntArray(length)
        var x = ends[length - 1]
        for (k in length - 1 downTo 0) {
            bookAt[k] = (byBook[x] ushr POSITION_BITS).toInt()
            saidAt[k] = (byBook[x] and POSITION_MASK).toInt()
            x = previous[x]
        }
        return Pins(bookAt, saidAt)
    }

    /** Every run of [RUN] words as (39 bits of its hash, its position), sorted, so equal runs sit together. */
    private fun runs(words: Words): LongArray {
        val count = words.size - RUN + 1
        val out = LongArray(count)
        for (at in 0 until count) {
            var hash = 0L
            for (k in 0 until RUN) hash = (hash xor words[at + k]) * -0x61c8864680b583ebL
            hash = hash xor (hash ushr 29)
            out[at] = ((hash ushr 25) shl POSITION_BITS) or at.toLong()
        }
        out.sort()
        return out
    }

    /** A text as one hash per word: letters and digits in lower case, an apostrophe inside a word dropped ("don't" is "dont"). */
    internal class Words {
        private val hashes = Longs()
        val size get() = hashes.size

        operator fun get(index: Int): Long = hashes[index]

        fun read(text: CharSequence) {
            var hash = 0L
            var open = false
            for (c in text) {
                if (c.isLetterOrDigit()) {
                    hash = (hash xor c.lowercaseChar().code.toLong()) * 0x100000001b3L
                    open = true
                } else if (open && (c == '\'' || c == '’' || c == 'ʼ')) {
                    continue
                } else if (open) {
                    hashes.add(hash)
                    hash = 0L
                    open = false
                }
            }
            if (open) hashes.add(hash)
        }
    }

    /** A growing array of longs, without a boxed object per word. */
    internal class Longs {
        private var values = LongArray(1024)
        var size = 0
            private set

        operator fun get(index: Int): Long = values[index]

        fun add(value: Long) {
            if (size == values.size) values = values.copyOf(size * 2)
            values[size++] = value
        }

        fun toArray(): LongArray = values.copyOf(size)
    }
}
