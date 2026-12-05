package app.turtleplayer.ui.screens

import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Podcast episodes are asked for with their video; music never is. */
class ShellPodcastVideoTest {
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

    private fun item(id: String, type: String? = null) =
        SongItem(id = id, title = "Title $id", thumbnail = null, artists = listOf(ArtistTiny(null, "By $id")), album = null, duration = 3_600, musicVideoType = type)

    private val episode = item("ep", "MUSIC_VIDEO_TYPE_PODCAST_EPISODE")
    private val song = item("song", "MUSIC_VIDEO_TYPE_ATV")
    private val musicVideo = item("mv", "MUSIC_VIDEO_TYPE_OMV")

    @Test
    fun onlyAWantedEpisodeAsksForVideo() {
        assertTrue(ShellPodcastVideo.asksForVideo(isPodcast = true, wanted = true, videoEnabled = true))
        assertFalse(ShellPodcastVideo.asksForVideo(isPodcast = false, wanted = true, videoEnabled = true))
        assertFalse(ShellPodcastVideo.asksForVideo(isPodcast = true, wanted = false, videoEnabled = true))
        assertFalse(ShellPodcastVideo.asksForVideo(isPodcast = true, wanted = true, videoEnabled = false))
    }

    @Test
    fun startingAnEpisodeTurnsVideoOnAndStartingMusicTurnsItOff() {
        val controller = FakePlaybackController()
        ShellQueue.play(controller, listOf(episode), "A show")
        assertTrue(Settings.shared.videoViewerVisible, "an episode should be asked for with its video")

        ShellQueue.play(controller, listOf(song, episode), "A playlist")
        assertFalse(Settings.shared.videoViewerVisible, "a song must not be asked for with video")

        // A music video is still music: Turtle plays its audio.
        Settings.shared.videoViewerVisible = true
        ShellQueue.play(controller, listOf(musicVideo), "Videos")
        assertFalse(Settings.shared.videoViewerVisible)
    }

    @Test
    fun withMusicVideosTurnedOffInSettingsAnEpisodeStaysAudio() {
        Settings.shared.musicVideoPlaybackEnabled = false
        ShellQueue.play(FakePlaybackController(), listOf(episode), "A show")
        assertFalse(Settings.shared.videoViewerVisible)
    }

    @Test
    fun theVideoButtonIsForEpisodesOnly() {
        val controller = FakePlaybackController()
        assertTrue(ShellPodcastVideo.offers(controller, episode))
        assertFalse(ShellPodcastVideo.offers(controller, song))
        assertFalse(ShellPodcastVideo.offers(controller, musicVideo))
        assertFalse(ShellPodcastVideo.offers(controller, null))
        assertFalse(ShellPodcastVideo.shows(episode, controller.state.value), "the cover shows until the video is playing")
        assertTrue(ShellPodcastVideo.shows(episode, controller.state.value.copy(isVideoModeActive = true)))
        assertFalse(ShellPodcastVideo.shows(song, controller.state.value.copy(isVideoModeActive = true)), "music never shows video")
    }
}
