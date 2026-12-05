package app.turtleplayer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import app.turtleplayer.bridge.ReadAlongText
import app.turtleplayer.bridge.TurtleTranscript
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isPodcast

/**
 * Read along: an audiobook's or podcast's words in the lyrics pane, following the narration. The
 * text is the upload's captions on YouTube ([TurtleTranscript]), joined into passages; tap one to
 * jump there. A book out of copyright reads from its own text on Project Gutenberg instead, set to
 * the captions' timing.
 *
 * A podcast episode first gets what the lyric sources find (upstream reads its captions word by
 * word); a book goes straight here, because those sources match songs by title and give up on a
 * recording that long.
 */
internal object ShellReadAlong {
    sealed interface State {
        data object Loading : State

        /** The upload has no captions. */
        data object None : State

        /** The captions did not arrive; worth another try. */
        data object Failed : State

        /**
         * [fromBook]: the book's own text, not the captions. [follows] is false for a book's text
         * with no captions to time it by: it is there to read, and does not move with the reading.
         */
        class Ready(val entries: List<LyricsEntry>, val fromBook: Boolean = false, val follows: Boolean = true) : State
    }

    /** How long a podcast's own lyric lookup may sit idle before the captions are fetched instead. */
    const val SETTLE_MS = 1_500L
    private const val KEPT = 3

    internal var fetch: suspend (SongItem, Boolean) -> ReadAlongText? = ::fromBridge
    private val states = mutableStateMapOf<String, State>()

    /** Counts retries, so the pane's loader runs again. */
    var attempt by mutableIntStateOf(0)
        private set

    /** True when the lyrics pane is a reader for [song]: podcasts, audiobooks and other long spoken uploads. */
    fun applies(song: SongItem?): Boolean = ShellSpoken.showsControls(song)

    /** True when [song] is a book: its text is its own or its captions, never a lyric source's. */
    fun isBook(song: SongItem): Boolean = ShellSpoken.isSpokenWord(song) && !song.isPodcast

    fun state(songId: String): State? = states[songId]

    private suspend fun fromBridge(song: SongItem, book: Boolean): ReadAlongText? =
        TurtleTranscript.readAlong(song.id, song.title, song.artists.firstOrNull()?.name, book)

    /** Fetches the text of [song] unless it is here or on its way. */
    suspend fun load(song: SongItem) {
        val songId = song.id
        when (states[songId]) {
            null, State.Failed -> Unit
            else -> return
        }
        states[songId] = State.Loading
        var settled = false
        try {
            val text = fetch(song, isBook(song))
            states[songId] = when {
                text == null -> State.Failed
                text.lines.isEmpty() -> State.None
                else -> State.Ready(text.lines.map { LyricsEntry(time = it.startMs, text = it.text) }, text.fromBook, text.follows)
            }
            settled = true
            states.keys.filter { it != songId }.dropLast(KEPT - 1).forEach(states::remove)
        } finally {
            // Left the pane mid-fetch: forget it, so the next visit starts again.
            if (!settled) states.remove(songId)
        }
    }

    fun retry(songId: String) {
        states.remove(songId)
        attempt++
    }

    internal fun resetForTest() {
        states.clear()
        fetch = ::fromBridge
    }
}
