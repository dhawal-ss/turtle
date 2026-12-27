package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.HiddenSet
import app.turtleplayer.bridge.HomeLayout
import app.turtleplayer.bridge.HomeRowsPick
import app.turtleplayer.bridge.HomeYouTubeRows
import app.turtleplayer.bridge.NotInterested
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.taste.DayPart
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Served
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.ui.components.tvPage
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.HoverPlayButton
import app.turtleplayer.ui.components.InfinityCube
import app.turtleplayer.ui.components.MixCard
import app.turtleplayer.ui.components.FittedText
import app.turtleplayer.ui.components.indexCase
import androidx.compose.ui.platform.LocalLocale
import app.turtleplayer.ui.components.PlayPauseButton
import app.turtleplayer.ui.components.SectionHeader
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.ShortcutTile
import app.turtleplayer.ui.components.cardHover
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.tvRingRoom
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_inf_tune
import app.turtleplayer.ui.generated.resources.shell_inf_more_genres
import app.turtleplayer.ui.generated.resources.shell_inf_seed_from
import app.turtleplayer.ui.generated.resources.shell_inf_opening
import app.turtleplayer.ui.generated.resources.shell_liked_songs
import app.turtleplayer.ui.generated.resources.shell_home_jump_back_in
import app.turtleplayer.ui.generated.resources.shell_theme_open
import app.turtleplayer.ui.generated.resources.shell_inf_blend_familiar
import app.turtleplayer.ui.generated.resources.shell_inf_blend_new
import app.turtleplayer.ui.generated.resources.shell_inf_resteered
import app.turtleplayer.ui.generated.resources.shell_and_more
import app.turtleplayer.ui.generated.resources.shell_filter_all
import app.turtleplayer.ui.generated.resources.shell_filter_music
import app.turtleplayer.ui.generated.resources.shell_sp_filter_audiobooks
import app.turtleplayer.ui.generated.resources.shell_sp_filter_podcasts
import app.turtleplayer.ui.generated.resources.shell_home_loading
import app.turtleplayer.ui.generated.resources.shell_home_offline_body
import app.turtleplayer.ui.generated.resources.shell_home_offline_title
import app.turtleplayer.ui.generated.resources.shell_infinity_label
import app.turtleplayer.ui.generated.resources.shell_infinity_subtitle
import app.turtleplayer.ui.generated.resources.shell_infinity_title
import app.turtleplayer.ui.generated.resources.shell_made_for_you
import app.turtleplayer.ui.generated.resources.shell_pause_infinity
import app.turtleplayer.ui.generated.resources.shell_play_infinity
import app.turtleplayer.ui.theme.LocalShellGround
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellShapes
import app.turtleplayer.ui.theme.ShellTheme
import app.turtleplayer.ui.theme.readableTint
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLive
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.HomeSlot
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.screens.HomeShelf
import com.metrolist.shared.ui.screens.HomeShelfCache
import com.metrolist.shared.ui.screens.HomeShelfStyle
import com.metrolist.shared.viewmodels.HomePaginationTrigger
import com.metrolist.shared.viewmodels.HomeViewModel.HomeUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal val MIX_TINTS = listOf(0xFFC4577A, 0xFF3E6FD8, 0xFF2E9E7A, 0xFFE8B04B, 0xFF8A4FD1, 0xFFD9704A, 0xFF2E7E9E)
    // MixCard's titles are white and sit on the bare tint until the artwork loads: darkened just enough to read.
    .map { readableTint(Color(it), listOf(Color.White)) }

/** "Made for you" turns from a scrolling row into a grid of this many columns on wide desktop windows. */
private const val MIX_GRID_COLUMNS = 5

/** The longest Home holds its layout for Turtle's shelves at startup. */
private const val SHELVES_WAIT_MS = 4_000L

private enum class HomeFilter { ALL, MUSIC, PODCASTS, AUDIOBOOKS }

/** One of our mixes with what its card needs, worked out once per shelf list rather than per frame. */
private class MixEntry(
    val shelf: HomeShelf,
    val songs: List<SongItem>,
    val names: String,
    val tint: Color,
    /** Set for a Right now mix: its card says why instead of naming artists. */
    val dayPart: DayPart?,
)

/** Home's Jump back in row key, for play attribution (not a Turtle "turtle:" shelf: its songs carry no engine origin). */
private const val JUMP_BACK_IN_KEY = "turtle_jump_back_in"

/**
 * Everything Home draws, from the bridge's [HomeLayout] (the order, the grid and which YouTube rows
 * show), plus what the cards need, worked out once per change rather than per frame.
 */
private class HomeLists(
    val layout: HomeLayout,
    val mixes: List<MixEntry>,
    val gridSongs: List<SongItem>,
    val artUrls: List<String?>,
    /** Turtle's recents not already in the grid, as their own row (null when too few). Titled by Home. */
    val jumpBackIn: HomeShelf?,
) {
    companion object {
        fun of(
            shelves: List<HomeShelf>,
            s: HomeUiState,
            jumpBackIn: List<SongItem>?,
            pick: HomeRowsPick?,
            mode: HomeYouTubeRows?,
            hidden: HiddenSet,
        ): HomeLists {
            // HomeLayout applies what the listener marked "Not interested" before anything takes a tile.
            val layout = HomeLayout.of(shelves, s, jumpBackIn, pick, mode, hidden)
            val mixes =
                layout.mixes.mapIndexed { i, shelf ->
                    val songs = shelf.items.filterIsInstance<SongItem>()
                    val names =
                        songs
                            .flatMap { song -> song.artists.map { it.name } }
                            .distinct()
                            .take(3)
                            .joinToString(", ")
                    // Abouts are published before the shelves, so a new shelf's is already there.
                    MixEntry(shelf, songs, names, MIX_TINTS[i % MIX_TINTS.size], TurtleBridge.mixAbout(shelf.key)?.dayPart)
                }
            val artUrls =
                ((layout.mixes + layout.moreLike).flatMap { it.items } + s.quickPicks)
                    .map { it.displayThumbnailUrl }
                    .distinct()
                    .take(9)
            val recents =
                layout.jumpBackIn.takeIf { it.isNotEmpty() }?.let {
                    HomeShelf(key = JUMP_BACK_IN_KEY, title = "", items = it, style = HomeShelfStyle.CAROUSEL)
                }
            return HomeLists(layout, mixes, layout.grid.filterIsInstance<SongItem>(), artUrls, recents)
        }
    }
}

/** The Liked Songs tile's place in the shortcut grid. */
private object LikedSongsTile

/** A grid slot held for a YouTube suggestion that has not arrived yet. */
private object PendingTile

/**
 * Shell's Home, the listener's own music first: filter chips, a 2×4 grid of shortcuts (Infinity Mix
 * first), Made for you, the Infinity card, Jump back in, More like X, then at most a few of YouTube's
 * rows that match their taste ("YouTube Music suggestions on Home" chooses how many). Upstream's
 * callbacks are kept, so navigation, menus and the like behave exactly as before.
 */
@Composable
fun ShellHome(slot: HomeSlot) = ShellTheme {
    val c = Shell.colors
    val playback = LocalPlaybackController.current
    // Without the position tick: Home only cares about song, queue and play/pause changes.
    val calm = playback.rememberCalmState()
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableIntStateOf(HomeFilter.ALL.ordinal) }
    val localCache = remember { HomeShelfCache() }
    val infinityTitle = stringResource(Res.string.shell_infinity_title)
    // The one place Home decides "the Infinity Mix is what's playing". Read it only inside leaves.
    val infinityPlaying by remember(infinityTitle) {
        derivedStateOf { calm.value.isPlaying && ShellQueue.activeTitle(calm.value) == infinityTitle }
    }
    val infinityBusy by remember(infinityTitle) {
        derivedStateOf { ShellQueue.activeTitle(calm.value) == infinityTitle && (calm.value.isLoading || calm.value.isReconnecting) }
    }

    fun playInfinity() {
        if (ShellQueue.activeTitle(playback.state.value) == infinityTitle) return playback.togglePlayPause()
        ShellActions.playInfinity(playback, infinityTitle)
    }

    fun openInfinity() {
        ShellInfinity.sheetOpen = true
    }

    // Songs in the shortcut grid record that they were played from it, and where the tile came from.
    fun openShortcut(
        item: YTItem,
        origin: String,
    ) {
        if (item !is SongItem) return slot.onItemClick(item)
        ShellHomeFeedback.play(PlayPlace.HOME_GRID, origin, listOf(item)) { slot.onItemClick(item) }
    }

    fun playShortcuts(
        song: SongItem,
        songs: List<SongItem>,
        origin: String,
    ) = ShellHomeFeedback.play(PlayPlace.HOME_GRID, origin, songs) { playback.play(song, songs) }
    InfinitySheetHost()
    ArtistPicksSheetHost()
    if (ShellAppearance.open) ShellThemeSheet()

    val ground = LocalShellGround.current ?: c.ground
    val desktop = ShellPlatform.desktop
    // Browse (both platforms), Search's category tiles and the artist picks read Home's data and opener.
    SideEffect { ShellBrowse.home = slot }
    // Spotify's header glow: takes the color of the shortcut under the pointer, calm lime otherwise.
    var glowArt by remember { mutableStateOf<String?>(null) }
    var glowInfinity by remember { mutableStateOf(false) }
    val glowSeed = artworkTint(glowArt, 0.38f, base = ground)
    val glow by animateColorAsState(
        if (glowInfinity || glowArt == null) lerp(ground, c.accent, 0.10f) else glowSeed,
        ShellMotion.timed(ShellMotion.TINT_MS),
    )
    val rise = rememberRiseIn(slot.listState)
    // A hidden Podcasts chip (upstream's "hide podcasts" setting) falls back to All.
    val current = filter.takeUnless { it == HomeFilter.PODCASTS.ordinal && Settings.shared.hidePodcasts } ?: HomeFilter.ALL.ordinal
    LaunchedEffect(playback) { ShellSpoken.track(playback) }
    val mode = ShellHomeRows.mode
    // All and Music show YouTube's rows, so both page in more as you near the end: each page brings
    // more rows to score. Random chip feeds load only under the All setting; Off pages nothing.
    // A TV shows the first page and stops: Home there is a place to start something, not a feed to scroll.
    val tv = isTv()
    LoadMoreNearEnd(
        slot,
        enabled = (current == HomeFilter.ALL.ordinal || current == HomeFilter.MUSIC.ordinal) && mode != HomeYouTubeRows.OFF && !tv,
        allowChipFeeds = mode == HomeYouTubeRows.ALL,
    )
    // Tapping Home again closes an open mix first. Otherwise Android's upstream scrolls Home to the top
    // itself; desktop's doesn't, so Shell does.
    OnTabReselected("home") {
        if (ShellMixDetails.current != null) ShellMixDetails.close() else if (desktop) slot.listState.animateScrollToItem(0)
    }
    val likedTitle = stringResource(Res.string.shell_liked_songs)
    // A mix's details page, open over Home's list (which keeps its scroll in upstream's list state).
    val openMix = ShellMixDetails.current

    BoxWithConstraints(slot.modifier.fillMaxSize().background(ground).tvPage(topBar = true)) {
        if (desktop && openMix == null) {
            val list = slot.listState
            // Scroll position and the glow color are read in the layer and draw phases, so neither
            // scrolling nor the tint animation recomposes Home.
            Box(
                Modifier.fillMaxWidth().height(300.dp)
                    .graphicsLayer { translationY = if (list.firstVisibleItemIndex > 0) -size.height else -list.firstVisibleItemScrollOffset.toFloat() }
                    .drawBehind { drawRect(Brush.verticalGradient(listOf(glow, ground))) },
            )
        }
        // Desktop passes no cache (upstream builds one inside HomeContent), so keep our own. build() is
        // not wrapped in remember: it memoizes upstream's part, and our shelves are Compose state read in it.
        val cache = slot.shelfCache ?: localCache
        val ui = slot.uiState
        val shelves = cache.build(ui, slot.text, maxWidth)
        // Bridge and setting state, read here so a change recomposes Home.
        val hidden = TurtleBridge.hiddenSet
        val recents = TurtleBridge.homeJumpBackIn
        val pick = TurtleBridge.homeRowsPick
        val lists = remember(shelves, ui, recents, pick, mode, hidden) { HomeLists.of(shelves, ui, recents, pick, mode, hidden) }
        val layout = lists.layout
        // Kept after Home leaves the screen: the mix can be started from anywhere.
        val starters = remember(shelves, ui.quickPicks, hidden) { infinityStarters(shelves, ui.quickPicks, hidden) }
        LaunchedEffect(starters) { if (starters.isNotEmpty()) ShellInfinity.starters = starters }
        // The bridge scores YouTube's rows off the UI thread whenever upstream's rows change.
        // Without what the listener hid, so rows are picked and ordered on the songs they will show.
        val candidates =
            remember(shelves, ui, mode, hidden) {
                HomeLayout.candidates(HomeLayout.visible(shelves, hidden), ui, mode ?: HomeYouTubeRows.MATCHED)
            }
        val gridCandidates = remember(shelves, ui) { HomeLayout.gridCandidates(shelves, ui) }
        // From upstream's state: the grid is mostly Turtle's recents now, so it can't tell whether YouTube loaded.
        val noContent = !ui.hasHomeFeedContent()
        val failed = noContent && ui.error != null
        val waiting = noContent && !failed &&
            (ui.isLoading || ui.isContentLoading || ui.isAllContentPending || ui.isRestoringCache || (ui.data == null && ui.sections.isEmpty()))
        // Not while YouTube is still loading: a pick for that empty input would mark a short grid ready,
        // and its suggestions would then pop in after first paint.
        LaunchedEffect(candidates, gridCandidates, mode, waiting) {
            if (mode == HomeYouTubeRows.MATCHED && !waiting) TurtleBridge.scoreHomeRows(candidates, gridCandidates)
        }
        // Turtle's mixes sit between the grid and everything below it, so the layout waits for them
        // (capped) instead of letting them push the Infinity card and rows down after first paint.
        var shelvesWaitOver by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(SHELVES_WAIT_MS)
            shelvesWaitOver = true
        }
        val shelvesReady = TurtleBridge.homeShelvesReady || shelvesWaitOver
        // Grid slots held for YouTube's suggestions pulse for at most this long: a network that never
        // answers leaves a short grid, not pulsing tiles forever.
        var suggestionsWaitOver by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(SHELVES_WAIT_MS)
            suggestionsWaitOver = true
        }
        val pendingTiles = if (suggestionsWaitOver) 0 else layout.pendingTiles
        val wide = maxWidth > 840.dp
        val gridColumns = if (wide) 4 else 2
        val mixGrid = desktop && maxWidth - 16.dp >= 900.dp

        if (openMix != null) {
            ShellMixPage(openMix, slot, onBack = ShellMixDetails::close)
        } else LazyColumn(
            state = slot.listState,
            contentPadding = PaddingValues(top = slot.contentPadding.calculateTopPadding() + 12.dp, bottom = slot.contentPadding.calculateBottomPadding() + 24.dp),
            modifier = Modifier.fillMaxSize().padding(horizontal = if (desktop) 8.dp else 0.dp),
        ) {
            item(key = "chips") {
                Row(Modifier.fillMaxWidth().padding(end = if (desktop) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    // The chips can overflow a phone's width, so they scroll. On desktop the palette button
                    // stays put beside them; on a phone it sits in the top bar (themeTopBarAction).
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = if (desktop) 8.dp else 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ShellChip(stringResource(Res.string.shell_filter_all), current == HomeFilter.ALL.ordinal, { filter = HomeFilter.ALL.ordinal })
                        ShellChip(stringResource(Res.string.shell_filter_music), current == HomeFilter.MUSIC.ordinal, { filter = HomeFilter.MUSIC.ordinal })
                        if (!Settings.shared.hidePodcasts) {
                            ShellChip(stringResource(Res.string.shell_sp_filter_podcasts), current == HomeFilter.PODCASTS.ordinal, { filter = HomeFilter.PODCASTS.ordinal })
                        }
                        ShellChip(stringResource(Res.string.shell_sp_filter_audiobooks), current == HomeFilter.AUDIOBOOKS.ordinal, { filter = HomeFilter.AUDIOBOOKS.ordinal })
                    }
                    if (desktop) GlyphButton(Glyphs.Palette, stringResource(Res.string.shell_theme_open), { ShellAppearance.open = true }, c.ink2, size = 36.dp, iconSize = 20.dp)
                }
                Spacer(Modifier.height(14.dp))
            }

            // Podcasts and Audiobooks replace the music shelves with their own (ShellPodcasts.kt, ShellAudiobooks.kt).
            if (current == HomeFilter.PODCASTS.ordinal || current == HomeFilter.AUDIOBOOKS.ordinal) {
                item(key = if (current == HomeFilter.PODCASTS.ordinal) "podcasts" else "audiobooks") {
                    if (current == HomeFilter.PODCASTS.ordinal) ShellPodcastsSection(slot) else ShellAudiobooksSection(slot)
                }
                return@LazyColumn
            }

            if (failed) {
                item(key = "offline") { OfflineCard(Modifier.riseIn(rise, "offline", 1)) }
            }

            // The listener's own tiles (Infinity, Liked Songs, pins, recents) draw as soon as they are known
            // locally; YouTube's suggestions fill the held slots when they come, never pushing a tile.
            if (!layout.localReady) {
                item(key = "shortcuts_loading") { PlaceholderShortcuts(gridColumns) }
            } else {
                item(key = "shortcuts") {
                    val now = calm.value
                    // Infinity first, then Liked Songs (as in Spotify's grid), then pins, recents and suggestions.
                    val tiles = remember(lists, pendingTiles) { listOf<Any?>(null, LikedSongsTile) + layout.grid + List(pendingTiles) { PendingTile } }
                    Column(Modifier.riseIn(rise, "shortcuts", 1).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tiles.chunked(gridColumns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { item ->
                                    if (item === PendingTile) {
                                        PulseTile(Modifier.weight(1f))
                                    } else if (item === LikedSongsTile) {
                                        ShortcutTile(
                                            title = likedTitle,
                                            art = { m -> Box(m.background(c.surface3), contentAlignment = Alignment.Center) { Glyph(Glyphs.Heart, c.accent, 24.dp) } },
                                            playing = false,
                                            // Upstream's opener knows its built-in playlists (Android's playlist route, desktop's openHomeItem).
                                            onClick = { slot.onItemClick(PlaylistItem(id = BuiltinPlaylist.LIKED.id, title = likedTitle, thumbnail = null)) },
                                            modifier = Modifier.weight(1f),
                                            onHover = { if (it) { glowInfinity = true; glowArt = null } },
                                        )
                                    } else if (item !is YTItem) {
                                        val playing = infinityPlaying
                                        ShortcutTile(
                                            title = infinityTitle,
                                            art = { m -> Box(m.background(c.accent), contentAlignment = Alignment.Center) { Glyph(Glyphs.Infinity, c.onAccent, 26.dp) } },
                                            playing = playing,
                                            onClick = ::openInfinity,
                                            modifier = Modifier.weight(1f),
                                            onPlay = if (playing || ShellInfinity.opening) null else ::playInfinity,
                                            onHover = { if (it) { glowInfinity = true; glowArt = null } },
                                        )
                                    } else {
                                        val origin = layout.gridOrigin(item)
                                        ShortcutTile(
                                            title = item.title,
                                            art = { m -> ShellArt(item.displayThumbnailUrl, m, shape = RectangleShape) },
                                            playing = now.isPlaying && now.currentSong?.id == item.id,
                                            onClick = { openShortcut(item, origin) },
                                            modifier = Modifier.weight(1f),
                                            onPlay = (item as? SongItem)?.let { s -> { playShortcuts(s, lists.gridSongs, origin) } },
                                            onHover = { if (it) { glowInfinity = false; glowArt = item.displayThumbnailUrl } },
                                            onLongClick = slot.onItemLongClick?.let { f -> { ShellHomeFeedback.openMenu(item, f) } },
                                        )
                                    }
                                }
                                repeat(gridColumns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            // Made for you sits right under the grid, so the mixes are reachable without scrolling on a phone.
            // Its space is held (capped) until Turtle's shelves are published, so nothing below jumps; a
            // young profile with no mixes gets the artist picks card in the same slot.
            val picks = TurtleBridge.artistPicks
            if (!shelvesReady) {
                item(key = "made_for_you_loading") { PlaceholderMixes(wide, mixGrid) }
            } else if (lists.mixes.isEmpty() && picks != null && picks.offer && !tv) {
                item(key = "artist_picks") {
                    ArtistPicksCard(
                        onPick = { ShellArtistPicks.open(shelves.flatMap { it.items } + ui.quickPicks) },
                        // In the picks' own scope: leaving Home right after the tap must not cancel the skip.
                        onSkip = ShellArtistPicks::skip,
                        onPlay = ::playInfinity,
                        modifier = Modifier.riseIn(rise, "artist_picks", 2),
                    )
                }
            } else if (lists.mixes.isNotEmpty()) {
                item(key = "made_for_you") {
                    Column(Modifier.riseIn(rise, "made_for_you", 2)) {
                        Spacer(Modifier.height(24.dp))
                        HomeSectionTitle(stringResource(Res.string.shell_made_for_you))
                        Spacer(Modifier.height(12.dp))
                        if (mixGrid) {
                            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                lists.mixes.chunked(MIX_GRID_COLUMNS).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        row.forEach { mix -> MixTile(mix, Modifier.weight(1f)) }
                                        repeat(MIX_GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        } else {
                            LazyRow(contentPadding = PaddingValues(horizontal = if (desktop) 6.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 14.dp)) {
                                items(lists.mixes, key = { it.shelf.key }) { mix -> MixTile(mix, Modifier.width(if (wide) 180.dp else 142.dp)) }
                            }
                        }
                    }
                }
            }

            // Infinity needs no network to show (its cube has fallback colours), so it never waits.
            item(key = "infinity") {
                InfinityCard(
                    lists.artUrls, infinityPlaying, wide, ::playInfinity, Modifier.riseIn(rise, "infinity", 3), onOpen = ::openInfinity, busy = infinityBusy,
                )
            }

            val music = current == HomeFilter.ALL.ordinal || current == HomeFilter.MUSIC.ordinal
            val jumpBackIn = lists.jumpBackIn
            if (music && jumpBackIn != null) {
                item(key = "jump_back_in") {
                    val title = stringResource(Res.string.shell_home_jump_back_in)
                    ItemRow(jumpBackIn, slot, wide, Modifier.riseIn(rise, "jump_back_in", 4), PlayPlace.HOME_RECENT, title = title)
                }
            }

            layout.moreLike.forEachIndexed { i, shelf ->
                val key = "more_like:${shelf.key}"
                item(key = key) { ItemRow(shelf, slot, wide, Modifier.riseIn(rise, key, 5 + i), PlayPlace.HOME_TURTLE) }
            }

            if (music) {
                // W7: "Top in your country" row goes here
                layout.youtubeRows.forEachIndexed { i, shelf ->
                    val key = "row:${shelf.key}"
                    val rank = 5 + layout.moreLike.size + i
                    val order =
                        when (shelf.key) {
                            in layout.orderedRows -> Served.RANKED
                            in layout.comparisonRows -> Served.PROVIDER
                            else -> null
                        }
                    item(key = key) {
                        ItemRow(shelf, slot, wide, Modifier.riseIn(rise, key, rank), PlayPlace.HOME_YOUTUBE, youtubeOrder = order)
                    }
                }
                val retry = slot.onLoadMore
                if (ui.loadMoreError && retry != null) {
                    item(key = "load_more_retry") {
                        Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) {
                            Text(
                                slot.text.tryAgain, style = Shell.type.label, color = c.ink,
                                modifier = Modifier.clip(CircleShape).background(c.surface2).shellPressable(retry).padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Upstream's paging, for the filters that show YouTube's rows: load the next page near the end.
 * Without [allowChipFeeds], paging stops once YouTube's own Home continuation runs out: upstream then
 * falls back to random chip feeds, which only the All setting brings to Home.
 */
@Composable
private fun LoadMoreNearEnd(slot: HomeSlot, enabled: Boolean, allowChipFeeds: Boolean) {
    val state by rememberUpdatedState(slot.uiState)
    val loadMore by rememberUpdatedState(slot.onLoadMore)
    if (!enabled || slot.onLoadMore == null) return
    val list = slot.listState
    LaunchedEffect(list, slot.uiState.selectedChip, slot.uiState.isRefreshing, allowChipFeeds) {
        val trigger = HomePaginationTrigger()
        var revision = 0L
        var previous = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        snapshotFlow {
            val layout = list.layoutInfo
            val nearEnd = layout.visibleItemsInfo.lastOrNull()?.index?.let { it >= layout.totalItemsCount - 3 } == true
            Triple(state, nearEnd, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        }.collect { (current, nearEnd, position) ->
            // Only a forward scroll asks for another page after the first, as upstream does.
            if (position.first > previous.first || (position.first == previous.first && position.second > previous.second)) revision++
            previous = position
            // The check comes first: shouldLoad records the page it allows.
            if ((allowChipFeeds || current.continuation != null) && trigger.shouldLoad(current, nearEnd, revision)) loadMore?.invoke()
        }
    }
}

@Composable
private fun InfinityCard(
    artUrls: List<String?>,
    playing: Boolean,
    wide: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = onPlay,
    busy: Boolean = false,
) {
    val c = Shell.colors
    val desktop = ShellPlatform.desktop
    val genres by TurtleBridge.infinity.collectAsState()
    val picked = genres.genres.take(4).map { genreName(it) }
    val gap = if (desktop) 24.dp else 14.dp
    val cubeSize = if (wide) 132.dp else 84.dp
    val playSize = if (wide) 64.dp else 52.dp
    val cube = @Composable { InfinityCube(artUrls, playing = playing, modifier = Modifier.width(cubeSize)) }
    val copy = @Composable { copyModifier: Modifier ->
        Column(copyModifier) {
            // An IndexLabel that shrinks before large text splits its word: the cube and Play leave it little room.
            FittedText(indexCase(stringResource(Res.string.shell_infinity_label), LocalLocale.current), Shell.type.index, c.index)
            // While a seeded mix plays, it says what it started from instead of the picks.
            val seed = genres.seed?.takeIf { playing }
            Text(
                when {
                    seed != null -> stringResource(Res.string.shell_inf_seed_from, seed.title)
                    picked.isEmpty() -> stringResource(Res.string.shell_infinity_subtitle)
                    else -> picked.joinToString(" · ") + if (genres.genres.size > 4) " · " + stringResource(Res.string.shell_inf_more_genres, genres.genres.size - 4) else ""
                },
                style = Shell.type.bodySmall, color = if (seed == null && picked.isEmpty()) c.ink2 else c.accent, maxLines = if (picked.isEmpty() && seed == null) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            )
            Text(stringResource(Res.string.shell_inf_tune), style = Shell.type.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = c.ink, modifier = Modifier.padding(top = 6.dp))
        }
    }
    val play = @Composable {
        PlayPauseButton(
            playing = playing, onClick = onPlay, size = playSize,
            background = c.accent, contentColor = c.onAccent,
            playLabel = stringResource(Res.string.shell_play_infinity), pauseLabel = stringResource(Res.string.shell_pause_infinity),
            busy = busy || ShellInfinity.opening,
            busyLabel = if (ShellInfinity.opening) stringResource(Res.string.shell_inf_opening) else null,
        )
    }
    BoxWithConstraints(
        modifier.padding(16.dp, 20.dp, 16.dp, 0.dp).fillMaxWidth()
            .clip(if (desktop) RoundedCornerShape(8.dp) else ShellShapes.Card)
            .background(if (desktop) c.surface2 else c.surface1)
            // The card opens the Infinity sheet (genres, moods, steer); the round button plays.
            .shellPressable(onOpen, label = stringResource(Res.string.shell_inf_tune))
            .padding(gap),
    ) {
        // Large text on a small phone gets the whole width, and the cube and Play a row of their own below it.
        val copyWidth = maxWidth - cubeSize - playSize - gap * 2
        if (!desktop && copyWidth < MinCopyWidth * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                copy(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { cube(); play() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                cube()
                // On desktop the text hugs its content, so the play button follows it instead of being stranded
                // at the far edge of a wide window.
                copy(Modifier.weight(1f, fill = !desktop).then(if (desktop) Modifier.widthIn(max = 640.dp) else Modifier))
                play()
            }
        }
    }
}

/** What the Infinity card's text needs beside the cube and Play, at the normal text size. */
private val MinCopyWidth = 90.dp

@Composable
private fun MixTile(mix: MixEntry, modifier: Modifier) {
    val playback = LocalPlaybackController.current
    var menu by remember { mutableStateOf(false) }
    val snapshot = { MixSnapshot(mix.shelf.key, mix.shelf.title, mix.shelf.label, mix.tint, mix.songs, TurtleBridge.mixAbout(mix.shelf.key)) }
    Box(modifier) {
        MixCard(
            title = mix.shelf.title,
            subtitle =
                mix.dayPart?.let { stringResource(rightNowWhy(it)) }
                    ?: if (mix.names.isBlank()) mix.shelf.label.orEmpty() else stringResource(Res.string.shell_and_more, mix.names),
            artUrl = mix.songs.firstOrNull()?.displayThumbnailUrl,
            tint = mix.tint,
            // The art and title open the mix; Play plays it (as the details page's Play does).
            onOpen = { ShellMixDetails.open(snapshot()) },
            onPlay = {
                if (mix.songs.isNotEmpty()) {
                    ShellHomeFeedback.play(PlayPlace.HOME_TURTLE, mix.shelf.key, mix.songs) {
                        ShellQueue.play(playback, mix.songs, mix.shelf.title, sourceId = mix.shelf.key)
                        // "Playing from" then opens the mix's details page.
                        ShellQueue.markSource(mix.shelf.key, mix.songs, QueueSource.Mix(snapshot()))
                    }
                }
            },
            onLongClick = { menu = true },
        )
        MixMenu(menu, { menu = false }, NotInterested.Mix(mix.shelf.key, mix.shelf.title))
    }
}

/** Home's section titles: the shared header on phones, the larger 24 sp desktop title otherwise. */
@Composable
private fun HomeSectionTitle(title: String) {
    if (ShellPlatform.desktop) {
        Text(
            title, style = Shell.type.sectionTitle.copy(fontSize = 24.sp, lineHeight = 28.sp), color = Shell.colors.ink,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
    } else {
        SectionHeader(title)
    }
}

/** One of upstream's rows as Spotify-style cards: songs play in the row's context, the rest navigate. */
@Composable
private fun ItemRow(
    shelf: HomeShelf,
    slot: HomeSlot,
    wide: Boolean,
    modifier: Modifier,
    place: PlayPlace,
    title: String = shelf.title,
    youtubeOrder: Served? = null,
) {
    val c = Shell.colors
    val playback = LocalPlaybackController.current
    val unique = remember(shelf.items) { shelf.items.distinctBy { it.id } }
    val songs = remember(unique) { unique.filterIsInstance<SongItem>() }
    val desktop = ShellPlatform.desktop
    val art = if (wide) 168.dp else 136.dp
    Column(modifier) {
        Spacer(Modifier.height(24.dp))
        HomeSectionTitle(title)
        Spacer(Modifier.height(12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = if (desktop) 6.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 14.dp)) {
            items(unique, key = { it.id }) { item ->
                val round = item is ArtistItem
                val (hover, hovered) = rememberHover()
                val play = { song: SongItem ->
                    ShellHomeFeedback.play(place, shelf.key, songs, youtubeOrder) { playback.play(song, songs) }
                }
                val open: () -> Unit = { if (item is SongItem) play(item) else slot.onItemClick(item) }
                // YouTube's rows keep upstream's menu as it is; Turtle's own rows offer "Not interested" in it.
                val longClick =
                    slot.onItemLongClick?.let { f ->
                        {
                            if (place == PlayPlace.HOME_YOUTUBE) f(item) else ShellHomeFeedback.openMenu(item, f)
                        }
                    }
                Column(
                    Modifier.hoverable(hover)
                        .shellPressable(open, label = item.title, onLongClick = longClick, onRightClick = longClick)
                        .tvRingRoom().cardHover(hovered).width(art),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        ShellArt(item.displayThumbnailUrl, Modifier.size(art), shape = if (round) CircleShape else ShellShapes.Art)
                        if (item is SongItem) HoverPlayButton(hovered, 44.dp, { play(item) }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
                    }
                    Text(item.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    subtitleOf(item)?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/** Shown when YouTube Music can't be reached and there is nothing cached: Infinity still works. */
@Composable
private fun OfflineCard(modifier: Modifier) {
    val c = Shell.colors
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).fillMaxWidth()
            .clip(shape).background(c.surface1).border(1.dp, c.hairline, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(Res.string.shell_home_offline_title), style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.ink)
        Text(stringResource(Res.string.shell_home_offline_body), style = Shell.type.bodySmall, color = c.ink2)
    }
}

@Composable
private fun PlaceholderShortcuts(columns: Int) {
    val c = Shell.colors
    val pulse = rememberShellPulse()
    val label = stringResource(Res.string.shell_home_loading)
    Column(
        Modifier.padding(horizontal = 16.dp).semantics { contentDescription = label }.graphicsLayer { alpha = pulse.value },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(8 / columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(columns) { Box(Modifier.weight(1f).height(56.dp).clip(ShellShapes.Tile).background(c.surface2)) }
            }
        }
    }
}

/** One held grid slot, the size of a shortcut tile, pulsing until its suggestion arrives (or the wait is capped). */
@Composable
private fun PulseTile(modifier: Modifier) {
    val c = Shell.colors
    val pulse = rememberShellPulse()
    Box(modifier.height(56.dp).graphicsLayer { alpha = pulse.value }.clip(ShellShapes.Tile).background(c.surface2))
}

/** Made for you's space, held while Turtle's shelves are published: a title bar and a row of mix-card shapes. */
@Composable
private fun PlaceholderMixes(wide: Boolean, grid: Boolean) {
    val c = Shell.colors
    val pulse = rememberShellPulse()
    val desktop = ShellPlatform.desktop
    val label = stringResource(Res.string.shell_home_loading)
    val card = if (wide) 180.dp else 142.dp
    Column(Modifier.semantics { contentDescription = label }.graphicsLayer { alpha = pulse.value }) {
        Spacer(Modifier.height(24.dp))
        Box(Modifier.padding(horizontal = 16.dp).width(160.dp).height(24.dp).clip(RoundedCornerShape(6.dp)).background(c.surface2))
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().then(if (grid) Modifier else Modifier.horizontalScroll(rememberScrollState(), enabled = false))
                .padding(horizontal = if (desktop) 6.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (grid) 16.dp else if (desktop) 2.dp else 14.dp),
        ) {
            if (grid) {
                repeat(MIX_GRID_COLUMNS) {
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(ShellShapes.Art).background(c.surface2))
                }
            } else {
                // A row of mixes scrolls; show as many card shapes as fit (the rest are clipped, as a row is).
                repeat(4) {
                    Box(Modifier.width(card).aspectRatio(1f).clip(ShellShapes.Art).background(c.surface2))
                }
            }
        }
        // The title and names under each mix card.
        Spacer(Modifier.height(44.dp))
    }
}

/**
 * Placeholder pulse: alpha 0.5 ↔ 1 over 900 ms, held at 0.75 under reduced motion. Read it in a
 * graphicsLayer so only drawing updates.
 */
@Composable
internal fun rememberShellPulse(): State<Float> {
    if (Shell.reducedMotion) return remember { mutableFloatStateOf(0.75f) }
    val transition = rememberInfiniteTransition()
    return transition.animateFloat(0.5f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse))
}

/**
 * Remembers which items have already risen in (H-Motion), so a shelf animates once: scrolling it
 * away and back, or anything first shown by scrolling, appears in place.
 */
internal class RiseIn(var settled: Boolean) {
    val seen = HashSet<Any>()
}

private const val RISE_MAX_STAGGERED = 12

@Composable
internal fun rememberRiseIn(listState: LazyListState): RiseIn {
    val rise = remember(listState) { RiseIn(settled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) }
    SettleRiseIn(rise, listState)
    return rise
}

/** Settles [rise] once [listState] scrolls, for a [RiseIn] held outside composition (Explore's). */
@Composable
internal fun SettleRiseIn(rise: RiseIn, listState: LazyListState) {
    LaunchedEffect(rise, listState) {
        if (rise.settled) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }.first { it }
        rise.settled = true
    }
}

/**
 * Fade in and rise 10 dp, 300 ms Emphasized, [index] × 40 ms after the first item; once per [key].
 * In place under reduced motion.
 */
@Composable
internal fun Modifier.riseIn(rise: RiseIn, key: Any, index: Int): Modifier {
    val animate = remember(rise, key) { rise.seen.add(key) && !rise.settled }
    if (!animate || Shell.reducedMotion) return this
    val progress = remember(rise, key) { Animatable(0f) }
    LaunchedEffect(progress) {
        val delayMs = index.coerceIn(0, RISE_MAX_STAGGERED) * ShellMotion.STAGGER_MS
        progress.animateTo(1f, tween(ShellMotion.EMPHASIZED_MS, delayMs, ShellMotion.Emphasized))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 10.dp.toPx()
    }
}

internal fun subtitleOf(item: YTItem): String? = when (item) {
    is SongItem -> item.artists.joinToString(", ") { it.name }
    is AlbumItem -> item.artists.joinToString(", ") { it.name }
    is PlaylistItem -> item.author
    else -> null
}

/** Songs Home shows that an Infinity Mix with nothing to go on can start from: quick picks, then any other row's. */
internal fun infinityStarters(
    shelves: List<HomeShelf>,
    quickPicks: List<SongItem>,
    hidden: HiddenSet,
): List<SongItem> =
    (quickPicks + HomeLayout.visible(shelves, hidden).flatMap { it.items }.filterIsInstance<SongItem>())
        .filterNot { it.isPodcast || it.isLive || hidden.hides(it) }
        .distinctBy { it.id }
        .take(MAX_STARTERS)

private const val MAX_STARTERS = 30
