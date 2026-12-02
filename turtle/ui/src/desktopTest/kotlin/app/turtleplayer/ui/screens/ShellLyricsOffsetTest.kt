package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

/**
 * The global lyrics offset from Settings reaches Shell's lyrics (ShellLyricsFor, which phone and
 * desktop both use), on top of the song's own offset, the way upstream's lyrics apply it.
 */
class ShellLyricsOffsetTest {
    private var previous: Settings? = null

    @BeforeTest
    fun setUp() {
        // In memory, so the test never reads or writes the machine's own preferences.
        previous = Settings.sharedOverrideForTest()
        Settings.replaceSharedForTest(Settings(MapSettings()))
    }

    @AfterTest
    fun tearDown() {
        Settings.replaceSharedForTest(previous)
    }

    private val song = SongItem(id = "s", title = "Song s", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist s")), album = null, duration = 180)

    /** Line n starts at n * 4 s; playback sits at 1.5 s. */
    private fun services(songOffsetMs: Int) =
        ShellPlayerServices(
            lyrics = { List(6) { LyricsEntry(time = it * 4_000L, text = "Line $it") } },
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

    @Test
    fun theGlobalOffsetShiftsTapToSeekWhileShowing() {
        val seeks = mutableListOf<Long>()
        shellShots(600.dp, 1200.dp) {
            render {
                ShellTheme {
                    ShellLyricsFor(song, services(songOffsetMs = 0), LivePosition(1_500L), onSeek = { seeks += it }, Modifier.fillMaxSize(), compact = true)
                }
            }
            clickText("Line 3")
            assertEquals(12_000L, seeks.last())

            // Positive offsets run the lyrics ahead, so a line's audio starts that much earlier.
            onUi { Settings.shared.globalLyricsOffsetMs = 1_000 }
            clickText("Line 3")
            assertEquals(11_000L, seeks.last())
        }
    }

    @Test
    fun theGlobalAndSongOffsetsAdd() {
        Settings.shared.globalLyricsOffsetMs = 1_000
        val seeks = mutableListOf<Long>()
        shellShots(600.dp, 1200.dp) {
            render {
                ShellTheme {
                    ShellLyricsFor(song, services(songOffsetMs = 500), LivePosition(1_500L), onSeek = { seeks += it }, Modifier.fillMaxSize(), compact = true)
                }
            }
            clickText("Line 3")
            assertEquals(10_500L, seeks.last())
        }
    }
}
