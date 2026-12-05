package app.turtleplayer.ui.screens

import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The phone player's "Playing from" opens the playlist, album or mix the queue came from, and only
 * while the song playing is one of its songs and the name shown is that source's.
 */
class PlayingFromLinkTest {
    private fun song(id: String) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    private fun playing(current: SongItem, queue: List<SongItem>) =
        PlaybackUiState(currentSong = current, queue = queue, currentQueueIndex = queue.indexOf(current))

    @Test
    fun aMarkedAlbumLinksWhileOneOfItsSongsPlays() {
        val songs = listOf(song("a0"), song("a1"))
        val other = song("x")
        val album = QueueSource.Album("album1", "Blue")
        ShellQueue.markSource("album1", songs, album)
        assertEquals(album, ShellQueue.activeLink(playing(songs[1], songs + other)))
        // Autoplay moved on past the album: the link goes.
        assertNull(ShellQueue.activeLink(playing(other, songs + other)))
    }

    @Test
    fun startingAQueueClearsTheLinkUntilItIsMarkedAgain() {
        val songs = listOf(song("m0"), song("m1"))
        val controller = FakePlaybackController(emptyList())
        ShellQueue.markSource("pl", songs, QueueSource.Playlist(PlaylistItem(id = "pl", title = "Mine", thumbnail = null)))
        // Smart Shuffle starts its queue, then marks it (as the mix card and page do).
        ShellQueue.play(controller, songs, "Green", sourceId = "album2")
        assertNull(ShellQueue.activeLink(controller.state.value))
        val album = QueueSource.Album("album2", "Green")
        ShellQueue.markSource("album2", songs, album)
        assertEquals(album, ShellQueue.activeLink(controller.state.value))
    }

    @Test
    fun theLinkIsOfferedOnlyWhenTheNameShownIsItsOwn() {
        val playlist = QueueSource.Playlist(PlaylistItem(id = "pl", title = "Road Trip", thumbnail = null))
        assertEquals(playlist, ShellQueue.playingFromLink(queueTitle = null, anchorTitle = null, link = playlist))
        assertEquals(playlist, ShellQueue.playingFromLink(queueTitle = "road trip", anchorTitle = null, link = playlist))
        assertEquals(playlist, ShellQueue.playingFromLink(queueTitle = "Road Trip", anchorTitle = "Road Trip", link = playlist))
        // A Shell queue under another name (the Infinity Mix) is playing.
        assertNull(ShellQueue.playingFromLink(queueTitle = null, anchorTitle = "Infinity Mix", link = playlist))
        // Upstream names a different queue (a radio started elsewhere).
        assertNull(ShellQueue.playingFromLink(queueTitle = "Song radio", anchorTitle = null, link = playlist))
        assertNull(ShellQueue.playingFromLink(queueTitle = "Road Trip", anchorTitle = null, link = null))
    }
}
