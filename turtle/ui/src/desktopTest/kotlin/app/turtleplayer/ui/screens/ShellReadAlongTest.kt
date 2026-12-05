package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.ReadAlongText
import app.turtleplayer.bridge.TranscriptLine
import app.turtleplayer.ui.shot.shellShots
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Read along: spoken word with no lyrics shows the upload's captions in the lyrics pane. */
class ShellReadAlongTest {
    private var previous: Settings? = null

    @BeforeTest
    fun setUp() {
        previous = Settings.sharedOverrideForTest()
        Settings.replaceSharedForTest(Settings(MapSettings()))
        ShellReadAlong.resetForTest()
    }

    @AfterTest
    fun tearDown() {
        ShellReadAlong.resetForTest()
        Settings.replaceSharedForTest(previous)
    }

    /** A two-hour upload: long enough that Shell treats it as spoken word. */
    private val reading = SongItem(
        id = "reading", title = "Emma by Jane Austen | Full Audiobook", thumbnail = null, artists = listOf(ArtistTiny(null, "A reader")), album = null,
        duration = 7_200, musicVideoType = "MUSIC_VIDEO_TYPE_UGC",
    )
    private val song = SongItem(id = "song", title = "A song", thumbnail = null, artists = listOf(ArtistTiny(null, "A band")), album = null, duration = 200)

    private fun services(lyrics: List<LyricsEntry> = emptyList(), songOffsetMs: Int = 0) =
        ShellPlayerServices(
            lyrics = { lyrics },
            lyricsLoading = { false },
            lyricsOffsetMs = { songOffsetMs },
            ensureLyrics = {},
            removeQueueIndex = null,
            addToPlaylist = {},
            share = null,
            download = null,
            isDownloaded = { false },
            openArtist = {},
            openAlbum = null,
            startSleepTimer = { _, _ -> },
            cancelSleepTimer = {},
            sleepTimerActive = { false },
        )

    private val passages = listOf(
        TranscriptLine(0L, "Emma Woodhouse, handsome, clever, and rich."),
        TranscriptLine(9_000L, "She was the youngest of the two daughters."),
        TranscriptLine(21_000L, "Sixteen years had Miss Taylor been in the family."),
    )

    private val captions = ReadAlongText(passages, fromBook = false, follows = true)

    @Test
    fun aBooksOwnTextSaysWhereItIsFromAndStillFollows() {
        ShellReadAlong.fetch = { _, _ -> ReadAlongText(passages, fromBook = true, follows = true) }
        val seeks = mutableListOf<Long>()
        shellShots(600.dp, 1200.dp) {
            render { ShellTheme { ShellLyricsFor(reading, services(), LivePosition(10_000L), onSeek = { seeks += it }, Modifier.fillMaxSize(), compact = true) } }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("Text from Project Gutenberg").assertIsDisplayed()
            clickText("Sixteen years had Miss Taylor been in the family.")
            assertEquals(21_000L, seeks.last())
        }
    }

    @Test
    fun textWithNoTimingOpensNearTheListenersPlace() {
        // A two-hour recording, an hour in: the text opens about half way, and says why it will not move.
        val pages = (1..200).map { TranscriptLine(0L, "Page $it of the book, which is a line of about this many words every time.") }
        ShellReadAlong.fetch = { _, _ -> ReadAlongText(pages, fromBook = true, follows = false) }
        shellShots(600.dp, 1200.dp) {
            render { ShellTheme { ShellLyricsFor(reading, services(), LivePosition(3_600_000L), onSeek = {}, Modifier.fillMaxSize(), compact = true) } }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("Text from Project Gutenberg. It opens near your place and doesn't follow the reading, because this upload has no captions.").assertIsDisplayed()
            text("Page 101 of the book, which is a line of about this many words every time.").assertIsDisplayed()
        }
        assertEquals(0, lineAt(listOf(10, 10, 10, 10), 0f))
        assertEquals(2, lineAt(listOf(10, 10, 10, 10), 0.5f))
        assertEquals(3, lineAt(listOf(10, 10, 10, 10), 1f))
        assertEquals(0, lineAt(emptyList(), 0.5f))
    }

    @Test
    fun aLongReadingIsSpokenWordAndASongIsNot() {
        assertTrue(ShellReadAlong.applies(reading))
        assertFalse(ShellReadAlong.applies(song))
        assertFalse(ShellReadAlong.applies(null))
    }

    @Test
    fun captionsShowAsPassagesAndATapJumpsToOne() {
        val ids = mutableListOf<String>()
        ShellReadAlong.fetch = { asked, _ -> ids += asked.id; captions }
        val seeks = mutableListOf<Long>()
        shellShots(600.dp, 1200.dp) {
            render {
                // The song's own lyric offset must not move captions: they carry the upload's timing.
                ShellTheme { ShellLyricsFor(reading, services(songOffsetMs = 3_000), LivePosition(10_000L), onSeek = { seeks += it }, Modifier.fillMaxSize(), compact = true) }
            }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("She was the youngest of the two daughters.").assertIsDisplayed()
            clickText("Sixteen years had Miss Taylor been in the family.")
            assertEquals(21_000L, seeks.last())
        }
        assertEquals(listOf("reading"), ids)
    }

    @Test
    fun aSongNeverAsksForCaptions() {
        val ids = mutableListOf<String>()
        ShellReadAlong.fetch = { asked, _ -> ids += asked.id; captions }
        shellShots(600.dp, 1200.dp) {
            render { ShellTheme { ShellLyricsFor(song, services(), LivePosition(0L), onSeek = {}, Modifier.fillMaxSize(), compact = true) } }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("No lyrics for this song").assertIsDisplayed()
        }
        assertTrue(ids.isEmpty())
    }

    @Test
    fun anUploadWithoutCaptionsSaysSoAndAFailedLoadCanBeRetried() {
        ShellReadAlong.fetch = { _, _ -> ReadAlongText(emptyList(), fromBook = false, follows = true) }
        shellShots(600.dp, 1200.dp) {
            render { ShellTheme { ShellLyricsFor(reading, services(), LivePosition(0L), onSeek = {}, Modifier.fillMaxSize(), compact = true) } }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("No text for this one").assertIsDisplayed()
        }

        ShellReadAlong.resetForTest()
        var calls = 0
        ShellReadAlong.fetch = { _, _ -> if (calls++ == 0) null else captions }
        shellShots(600.dp, 1200.dp) {
            render { ShellTheme { ShellLyricsFor(reading, services(), LivePosition(0L), onSeek = {}, Modifier.fillMaxSize(), compact = true) } }
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("The text didn't load").assertIsDisplayed()
            clickText("Try again")
            advance(ShellReadAlong.SETTLE_MS + 500)
            idle()
            text("Emma Woodhouse, handsome, clever, and rich.").assertIsDisplayed()
        }
        assertEquals(2, calls)
    }
}
