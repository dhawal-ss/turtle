package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.screens.ShellNavigation
import app.turtleplayer.ui.screens.ShellQueue
import app.turtleplayer.ui.theme.ShellThemes
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.PodcastPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.turtle.AlbumPageSlot
import com.metrolist.shared.turtle.ArtistPageSlot
import com.metrolist.shared.turtle.NavigationSlot
import com.metrolist.shared.turtle.PlayerSlot
import com.metrolist.shared.turtle.PodcastPageSlot
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import com.metrolist.shared.ui.player.PlayerPlatform
import com.metrolist.shared.ui.screens.AlbumContentText
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import java.io.File
import java.lang.reflect.Proxy

/** What a test wants from the platform below, and what pages handed to it. */
object FakePlayerPlatform {
    var deviceConnectActive = false

    /** The lists of songs that went to the downloader or the playlist adder. */
    val handedOver = mutableListOf<Any?>()

    fun reset() {
        deviceConnectActive = false
        handedOver.clear()
    }
}

/** Answers no to everything (cast, video, Device Connect unless [FakePlayerPlatform] says so), so pages that ask can be drawn. */
private val NoPlayerPlatform =
    Proxy.newProxyInstance(PlayerPlatform::class.java.classLoader, arrayOf(PlayerPlatform::class.java)) { _, method, _ ->
        when (method.returnType) {
            Boolean::class.javaPrimitiveType -> method.name == "isDeviceConnectActive" && FakePlayerPlatform.deviceConnectActive
            Set::class.java -> emptySet<String>()
            // The playlist adder and the downloader: buttons that hand a list of songs over.
            Function1::class.java -> { songs: Any? -> FakePlayerPlatform.handedOver += songs }
            else -> null
        }
    } as PlayerPlatform

/** One page alone, as a phone shows it (no desktop library), at [fontScale] and in [direction]. */
@Composable
fun PageFrame(
    fontScale: Float = 1f,
    direction: LayoutDirection = LayoutDirection.Ltr,
    controller: FakePlaybackController = remember { FakePlaybackController() },
    content: @Composable () -> Unit,
) {
    val navigator = remember { fakeNavigator() }
    CompositionLocalProvider(
        LocalDensity provides Density(1f, fontScale),
        LocalLayoutDirection provides direction,
        LocalPlaybackController provides controller,
        LocalNavigator provides navigator,
        LocalPlayerPlatform provides NoPlayerPlatform,
    ) {
        Box(Modifier.fillMaxSize().background(ShellThemes.active.ground)) { content() }
    }
}

private val someone = listOf(ArtistTiny(null, "Gypsy Quartet"))

fun fakeAlbumSlot(title: String = "Late Night Playing", onBack: (() -> Unit)? = {}) = AlbumPageSlot(
    album = AlbumItem("album", title, null, someone, year = "2019"),
    songs = List(8) { fakeSong(it, title = "Gypsy Song $it") },
    text = AlbumContentText("Play", "Shuffle", "Songs", "Other versions", "Show more", "Show less"),
    paginationContent = null, onPlayAll = {}, onShuffle = {}, onMoreOptions = {}, isFavorite = false, onFavorite = {},
    onArtistClick = {}, onTrackClick = { _, _, _ -> }, onTrackMenuClick = {}, onBackClick = onBack, modifier = Modifier,
    listState = LazyListState(), contentPadding = PaddingValues(), selectionBottomPadding = 0.dp, currentSongId = "song1", isPlaying = true,
    downloadedSongIds = emptySet(), description = "Recorded in one night, played quietly.", otherVersions = emptyList(), onAlbumClick = {},
    onAlbumArtworkClick = null, header = null, trackContainer = { _, row -> row() }, searchQuery = "", onSearchQueryChange = {},
    searchAvailable = true, sortAvailable = true, onTrackLongClick = null, selectionActive = false, selectionControls = null,
    trackTrailingContent = null, isTrackSelected = { false },
)

fun fakeArtistSlot(name: String = "Gypsy Quartet") = ArtistPageSlot(
    artist = ArtistItem("artist", name, null, monthlyListeners = "1.2M monthly listeners"), artistId = "artist", initialArtistName = null,
    currentSongId = null, isPlaying = false, onItemsVisible = null,
    sections = mapOf(
        "Songs" to List(5) { fakeSong(it, title = "Gypsy Song $it") },
        "Albums" to List(6) { AlbumItem("a$it", "Playing Gently $it", null, someone, year = "20${10 + it}") },
    ),
    sectionBrowseIds = emptyMap(), loadableSections = emptySet(), sectionContinuation = null, isLoading = false, errorMessage = null, onRefresh = {},
    onItemClick = { _, _ -> }, onVideoItemClick = { _, _ -> }, onAlbumArtworkClick = null, onItemLongClick = {}, songContainer = { _, row -> row() },
    onSectionClick = null, onVideoSectionClick = null, onPlayItem = null, isSongLiked = null, onLikeSong = null, onBackClick = {}, onMenuClick = {},
    onPlayAllClick = {}, onShuffleClick = {}, onMixClick = {}, onRefreshClick = null, modifier = Modifier, listState = null,
    contentPadding = PaddingValues(), headerWindowInsets = WindowInsets(0), isSubscribed = false, subscribeSuccessCount = 0, showSubscribe = true,
    onSubscribeClick = {}, onUnblockClick = {}, description = "A quartet that plays quietly.", aboutImageUrl = null, onAboutClick = null,
    headerVideoLayer = null, onAppBarVisibleChange = {}, overlay = {},
)

fun fakePodcastSlot(episodes: List<EpisodeItem> = emptyList()) = PodcastPageSlot(
    page = PodcastPage(
        PodcastItem("show", "Long Conversations", null, author = "Gypsy Radio", episodeCount = "12 episodes"),
        // Episode rows read upstream's database for their progress: wrap the test in [withEpisodeDatabase].
        episodes,
        description = "Long talks.",
    ),
    isLoading = false, isSaving = false, error = null, onBackClick = {}, onRetry = {}, onPlay = {}, onToggleSaved = {}, onPodcastMenuClick = {},
    onEpisodeClick = {}, onToggleEpisodeSaved = {}, onPlayNext = {}, onAddToQueue = {}, onDownload = null, onShare = {}, modifier = Modifier,
    contentPadding = PaddingValues(), currentEpisodeId = episodes.firstOrNull()?.id, isPlaying = false, onChannelClick = null, detailsInDialog = false, onLoadMore = null,
)

/** Episodes with everything a row can show: playing, half heard, heard, saved. */
fun fakeEpisodes(): List<EpisodeItem> = listOf(
    EpisodeItem("ep0", "A long conversation about nothing in particular, part one", null, publishDateText = "12 Dec 2026", duration = 4_320, description = "Two people talk for a good while and never quite get to the point."),
    EpisodeItem("ep1", "Half heard", null, publishDateText = "5 Dec 2026", duration = 2_520, description = "Short notes.", playbackProgressPercent = 40),
    EpisodeItem("ep2", "Heard to the end", null, publishDateText = "28 Nov 2026", duration = 1_800, playbackProgressPercent = 100, saved = true),
    EpisodeItem("ep3", "Internationalization", null, publishDateText = "21 Nov 2026", duration = 900),
)

/** The same as cards on Home's Podcasts filter take them: songs, one of them part way through. */
fun episodeSongs(): List<SongItem> = listOf(
    fakeSong(0, "A long conversation about nothing in particular, part one", "Gypsy Radio").copy(album = null, duration = 4_320, playbackPositionMs = 1_200_000),
    fakeSong(1, "Short one", "Gypsy Radio").copy(album = null, duration = 900),
)

/** Runs [block] with upstream's own database, empty and in a scratch file, in Koin: episode rows ask it how far each one was heard. */
fun withEpisodeDatabase(block: () -> Unit) {
    startKoin { }.koin.declare(EpisodeDatabase, secondaryTypes = listOf(Class.forName("com.metrolist.shared.db.MusicDatabase").kotlin))
    try {
        block()
    } finally {
        stopKoin()
    }
}

/**
 * One for the whole run: upstream keeps the first database it was given (EpisodeListeningState). Built by
 * name, since Room is not on this module's compile classpath.
 */
private val EpisodeDatabase: Any by lazy {
    val file = File.createTempFile("turtle-episodes", ".db").apply { delete(); deleteOnExit() }
    val builder = Class.forName("com.metrolist.shared.db.MusicDatabase_desktopKt").getMethod("getDatabaseBuilder", Any::class.java).invoke(null, file)
    builder.javaClass.getMethod("build").invoke(builder)
}

/**
 * The phone's full-screen player over [FakePlaybackController]: "music", an Infinity Mix ("infinity") or a
 * podcast episode ("episode").
 */
class PhonePlayerFixture(kind: String = "music", lyrics: List<LyricsEntry> = emptyList()) {
    private val episode = SongItem(
        id = "episode", title = "A long conversation about nothing in particular", thumbnail = null, artists = listOf(ArtistTiny("radio", "Gypsy Radio")), album = null,
        duration = 4_320, musicVideoType = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE",
    )
    val controller = FakePlaybackController(if (kind == "episode") listOf(episode) + fakeQueue(5) else fakeQueue(12)).apply {
        // Shell names the queue itself; "Infinity Mix" is what turns the dial and the thumbs on.
        ShellQueue.play(this, state.value.queue, if (kind == "infinity") "Infinity Mix" else "Road Trip")
        update { it.copy(isPlaying = kind == "infinity") }
    }

    /** Upstream's view model with only its state filled in: the player reads that, and the rest of it wants a whole app. */
    private val viewModel = (Unsafe.allocateInstance(PlayerViewModel::class.java) as PlayerViewModel).also { vm ->
        val state = PlayerViewModel.PlayerUiState(
            lyrics = lyrics, queueTitle = if (kind == "infinity") "Infinity Mix" else "Road Trip",
            queueEntryKeys = controller.state.value.queue.indices.map { it.toLong() },
        )
        val flow = MutableStateFlow(state)
        for (name in listOf("_uiState", "uiState")) PlayerViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }.set(vm, flow)
    }
    val slot = PlayerSlot(viewModel, onClose = {}, onNavigateToAlbum = {}, onNavigateToArtist = {}, collapsed = false)
}

private val Unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe

/** Shell's TV layout around [page]: the rail and the page area. Give it a [PageFrame] with LocalIsTv on. */
@Composable
fun TvFrame(page: @Composable () -> Unit) {
    val base = fakeNavigationSlot(LocalNavigator.current)
    ShellNavigation(
        NavigationSlot(
            items = base.items, selectedIndex = base.selectedIndex, onSelect = base.onSelect, navigationVisible = true, bottomBar = false, floating = false,
            onOccupiedHeightChanged = {}, header = {}, footer = null, modifier = Modifier, content = page,
        ),
    )
}
