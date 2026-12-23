package app.turtleplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.FittedText
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.HoverMoreButton
import app.turtleplayer.ui.components.HoverPlayButton
import app.turtleplayer.ui.generated.resources.shell_item_more
import com.metrolist.shared.ui.navigation.navigationPopupSource
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.SectionHeader
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.components.TvReturn
import app.turtleplayer.ui.components.tvReturnFocus
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.bridge.ExploreMapping
import app.turtleplayer.bridge.MoodGroup
import app.turtleplayer.ui.components.cardHover
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.tvRingRoom
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_charts
import app.turtleplayer.ui.generated.resources.shell_community
import app.turtleplayer.ui.generated.resources.shell_explore_back
import app.turtleplayer.ui.generated.resources.shell_explore_charts
import app.turtleplayer.ui.generated.resources.shell_explore_charts_body
import app.turtleplayer.ui.generated.resources.shell_explore_failed
import app.turtleplayer.ui.generated.resources.shell_explore_label
import app.turtleplayer.ui.generated.resources.shell_explore_loading
import app.turtleplayer.ui.generated.resources.shell_explore_offline
import app.turtleplayer.ui.generated.resources.shell_explore_playlists
import app.turtleplayer.ui.generated.resources.shell_explore_retry
import app.turtleplayer.ui.generated.resources.shell_explore_see_all
import app.turtleplayer.ui.generated.resources.shell_explore_see_all_label
import app.turtleplayer.ui.generated.resources.shell_explore_subtitle
import app.turtleplayer.ui.generated.resources.shell_explore_title
import app.turtleplayer.ui.generated.resources.shell_explore_waiting
import app.turtleplayer.ui.generated.resources.shell_moods_genres
import app.turtleplayer.ui.generated.resources.shell_new_releases
import app.turtleplayer.ui.generated.resources.shell_popular_picks
import app.turtleplayer.ui.generated.resources.shell_popular_picks_source
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellShapes
import app.turtleplayer.ui.theme.readableTint
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.turtle.HomeSlot
import com.metrolist.shared.generated.resources.n_album
import com.metrolist.shared.generated.resources.n_song
import com.metrolist.shared.ui.playback.LocalPlaybackController
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.metrolist.shared.generated.resources.Res as SharedRes

/** Tile colors for moods and genres; [genreTint] picks one per grid cell. */
internal val GenreTints = listOf(0xFF8A4FD1, 0xFFD9704A, 0xFF2E7E9E, 0xFFC2412E, 0xFF2E9E7A, 0xFF5B4BD8, 0xFFB7792B, 0xFFC4577A, 0xFF3E6FD8, 0xFF6B8E23, 0xFFAD3E8C)
    // The labels are white: the lighter tints darken just enough to read, the rest stay as drawn.
    .map { readableTint(Color(it), listOf(Color.White)) }

/** Steps through [GenreTints] down a column; coprime to its size (11), like the step of 1 along a row. */
private const val GENRE_ROW_STEP = 4

/**
 * The tint for the genre tile at [row], [col]. Moving one tile right advances 1 through the palette
 * and one tile down advances [GENRE_ROW_STEP]; both are non-zero modulo the palette size, so a tile
 * never shares a hue with the one beside it or below it, at any column count up to the palette size.
 */
internal fun genreTint(row: Int, col: Int): Color = GenreTints[(row * GENRE_ROW_STEP + col) % GenreTints.size]

/** A genre tile's hover tint: a little lighter than [base], but never past where its white label reads. */
internal fun genreHoverTint(base: Color): Color = readableTint(lerp(base, Color.White, 0.08f), listOf(Color.White))

/**
 * Explore: where you wander outside your taste. Home stays "yours"; this page gathers YouTube Music's
 * moods and genres, new releases, charts and community playlists. Items open through upstream's
 * opener, exactly as from Home. A section's See all page ([ExploreEntry.seeAll]) covers the main
 * list; [active] is false while the overlay fades out, so that page's Back handler lets go at once.
 */
@Composable
internal fun ShellExplorePage(home: HomeSlot?, entry: ExploreEntry, modifier: Modifier = Modifier, active: Boolean = true) {
    val listState = entry.list
    val rise = entry.rise
    val c = Shell.colors
    Box(modifier.background(c.panel)) {
        if (home == null) {
            Text(stringResource(Res.string.shell_explore_waiting), style = Shell.type.body, color = c.ink2, modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        val s = home.uiState
        // On a TV a category opens Shell's own page inside Explore (ExploreCategoryPage): upstream's
        // page for it gives a remote no focus mark and no way in. Elsewhere it is upstream's route.
        val tv = isTv()
        val openCategory: (BrowseItem, String) -> Unit = { item, from -> if (tv) entry.openCategory(item, from) else home.onItemClick(item) }
        if (tv) {
            // Swapping the page inside Explore (a category, See all, and Back from either) takes the
            // focused control with it, so focus goes back into whatever shows now.
            val view = entry.seeAll to entry.categories.size
            LaunchedEffect(view) {
                delay(TV_RETURN_CLAIM_MS)
                if (entry.categories.isEmpty()) entry.back.id = null
            }
            LaunchedEffect(view) {
                repeat(TV_SWAP_FOCUS_TRIES) { frame ->
                    withFrameNanos { }
                    // For a frame or two the page still counts the control that just left as its focus.
                    if (frame < TV_SWAP_SETTLE_FRAMES) return@repeat
                    if (entry.page.held || entry.page.enter()) return@LaunchedEffect
                }
            }
        }
        // YouTube can repeat an item within a section; keyed rows need each id once.
        val homeGenres = remember(s.moodsAndGenres) {
            s.moodsAndGenres.distinctBy { it.id to it.params }.map { BrowseItem(id = it.id, title = it.name, thumbnail = it.thumbnail, params = it.params) }
        }
        // Signed out, Home's feed carries Explore's content. Signed in it has no moods and genres (nor,
        // on its first page, charts or new releases): then Explore loads YouTube Music's Explore page
        // itself, and each section Home leaves empty comes from that load. The load is asked for only while
        // Home has no genres, but what it brought keeps filling Home's empty sections after: upstream can
        // append moods to a signed-in Home once its feed is paged to the end, and that must not take away
        // the new releases and charts Explore already shows.
        val ownLoad = homeGenres.isEmpty()
        val explore = rememberExploreState(ownLoad)
        val own = explore.data
        // YouTube Music's whole Moods & genres page, on its own loader: the Explore page carries only the
        // few tiles YouTube chose to put on it, this one carries every category it offers. Asked for
        // whenever Explore is drawn, and a failure here costs the rest of the page nothing.
        val moods = rememberMoodsState(true)
        val moodGroups = moods.data?.groups.orEmpty()
        // Only a load that is actually running counts as pending. An idle source — one that was never
        // asked, or has not started yet — must not hold the page on placeholders, whose pulse never
        // settles.
        val moodsPending = moods.loading
        val genres = remember(homeGenres, own) { homeGenres.ifEmpty { own?.genres.orEmpty().distinctBy { it.id to it.params } } }
        val newReleases = remember(s.newReleases, own) { s.newReleases.ifEmpty { own?.newReleases.orEmpty() }.distinctBy { it.id } }
        // The main page shows the first ten; See all and a tap on any pick use the whole list.
        val trendingAll = remember(s.trending, own) { s.trending.ifEmpty { own?.trending.orEmpty() }.distinctBy { it.id } }
        val trending = remember(trendingAll) { popularPreview(trendingAll) }
        val albumCharts = remember(s.albumCharts, own) { s.albumCharts.ifEmpty { own?.albumCharts.orEmpty() }.distinctBy { it.id } }
        val community = remember(s.communityPlaylist, own) { s.communityPlaylist.ifEmpty { own?.community.orEmpty() }.distinctBy { it.id } }
        // Placeholders only while the load is asked for or running. When it fails (or finds nothing) the
        // page says so and offers Retry, rather than pulse placeholders forever.
        val ownPending = ownLoad && genres.isEmpty() && (explore.loading || (!explore.failed && explore.data == null))
        val ownFailed = ownLoad && genres.isEmpty() && !explore.loading && explore.failed
        // Every label the lazy items draw is read here, in the page's own composition, and passed down.
        // On JVM `stringResource` loads through `runResourceBlocking`, which parks the calling thread
        // until the resource arrives; called from an item composed during a scroll it can deadlock, and
        // it repeats the lookup on every pass. Read once, up front.
        val newReleasesTitle = stringResource(Res.string.shell_new_releases)
        val chartsTitle = stringResource(Res.string.shell_charts)
        val communityTitle = stringResource(Res.string.shell_community)
        val popularTitle = stringResource(Res.string.shell_popular_picks)
        val labels = ExploreLabels(
            moods = stringResource(Res.string.shell_moods_genres),
            newReleases = newReleasesTitle,
            charts = chartsTitle,
            community = communityTitle,
            popular = popularTitle,
            popularSource = stringResource(Res.string.shell_popular_picks_source),
            loading = stringResource(Res.string.shell_explore_loading),
            retry = stringResource(Res.string.shell_explore_retry),
            failed = stringResource(Res.string.shell_explore_failed),
            offline = stringResource(Res.string.shell_explore_offline),
            seeAll = stringResource(Res.string.shell_explore_see_all),
            back = stringResource(Res.string.shell_explore_back),
            exploreIndex = stringResource(Res.string.shell_explore_label),
            chartsTitle = stringResource(Res.string.shell_explore_charts),
            chartsBody = stringResource(Res.string.shell_explore_charts_body),
            moreTemplate = stringResource(Res.string.shell_item_more),
            seeAllLabels = mapOf(
                ExploreShelf.NEW_RELEASES to stringResource(Res.string.shell_explore_see_all_label, newReleasesTitle),
                ExploreShelf.POPULAR to stringResource(Res.string.shell_explore_see_all_label, popularTitle),
                ExploreShelf.TOP_ALBUMS to stringResource(Res.string.shell_explore_see_all_label, chartsTitle),
                ExploreShelf.COMMUNITY to stringResource(Res.string.shell_explore_see_all_label, communityTitle),
            ),
        )
        // The See all page, if one is open: only lists this page already holds. A list emptied since
        // (a block-list refilter) falls back to the main page.
        val shelf = entry.seeAll
        val shelfItems: List<YTItem> = when (shelf) {
            ExploreShelf.NEW_RELEASES -> newReleases
            ExploreShelf.POPULAR -> trendingAll
            ExploreShelf.TOP_ALBUMS -> albumCharts
            ExploreShelf.COMMUNITY -> community
            null -> emptyList()
        }
        val n = shelfItems.size
        val shelfCount = when (shelf) {
            ExploreShelf.POPULAR -> pluralStringResource(SharedRes.plurals.n_song, n, n)
            ExploreShelf.NEW_RELEASES, ExploreShelf.TOP_ALBUMS -> pluralStringResource(SharedRes.plurals.n_album, n, n)
            ExploreShelf.COMMUNITY -> pluralStringResource(Res.plurals.shell_explore_playlists, n, n)
            null -> ""
        }
        val shelfTitle = when (shelf) {
            ExploreShelf.NEW_RELEASES -> labels.newReleases
            ExploreShelf.POPULAR -> labels.popular
            ExploreShelf.TOP_ALBUMS -> labels.charts
            ExploreShelf.COMMUNITY -> labels.community
            null -> ""
        }
        // Held by the caller, so Back from a page opened here finds the list where it was.
        SettleRiseIn(rise, listState)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = when {
                maxWidth > 1300.dp -> 6
                maxWidth > 1000.dp -> 5
                maxWidth > 760.dp -> 4
                else -> 2
            }
            // Every category YouTube sends, grouped as it groups them; the flat list Home or Explore
            // carries is the fallback when the categories page itself is unavailable.
            val grid = remember(moodGroups, genres, columns) { genreBlocks(moodGroups, genres, columns) }
            // A cool, out-of-taste glow (the opposite of Home's lime): the page reads as "somewhere else".
            Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(listOf(lerp(c.panel, Color(0xFF3E6FD8), 0.22f), c.panel))))
            val category = entry.categories.lastOrNull()
            if (category != null) {
                ExploreCategoryPage(category, home, entry, labels, active)
                return@BoxWithConstraints
            }
            if (shelf != null && shelfItems.isNotEmpty()) {
                ExploreSeeAllPage(
                    shelf = shelf, items = shelfItems, title = shelfTitle, count = shelfCount,
                    wide = maxWidth > 1000.dp, home = home, entry = entry, labels = labels, active = active,
                )
                return@BoxWithConstraints
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(top = 28.dp, bottom = 32.dp), modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                item(key = "header") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        IndexLabel(stringResource(Res.string.shell_explore_label))
                        Spacer(Modifier.height(6.dp))
                        FittedText(stringResource(Res.string.shell_explore_title), style = Shell.type.display.copy(fontSize = Shell.type.display.fontSize * 1.6f, lineHeight = Shell.type.display.lineHeight * 1.6f), color = c.ink, heading = true)
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(Res.string.shell_explore_subtitle), style = Shell.type.body, color = c.ink2)
                    }
                }
                // YouTube Music's own chart page, as a real route (Back returns here, as from a genre).
                // Turtle draws no ranks of its own.
                item(key = "charts_entry") {
                    ChartsEntry(labels.chartsTitle, labels.chartsBody) {
                        openCategory(BrowseItem(id = ExploreMapping.CHARTS, title = labels.chartsTitle, thumbnail = null, params = null), "charts")
                    }
                }
                when {
                    grid.isNotEmpty() -> genreGrid(grid, columns, openCategory, entry.back, rise, labels.moods)
                    ownPending || moodsPending -> item(key = "genres_loading") { GenrePlaceholders(columns, labels) }
                    ownFailed || moods.failed -> item(key = "failed") {
                        ExploreFailed(if (s.error is com.metrolist.shared.model.YouTubeRequestError.Network) labels.offline else labels.failed, labels.retry) {
                            ShellExploreSource.source.load(true)
                            ShellMoodsSource.source.load(true)
                        }
                    }
                }
                if (newReleases.isNotEmpty()) item(key = "new") { ExploreRow(labels.newReleases, newReleases, home, labels, ExploreShelf.NEW_RELEASES, entry) }
                if (trending.isNotEmpty()) {
                    item(key = "trending") {
                        PopularPicks(
                            shown = trending, queue = trendingAll, home = home, twoColumns = maxWidth > 1000.dp, labels = labels,
                            onSeeAll = { entry.showAll(ExploreShelf.POPULAR) }.takeIf { seeAllOffered(ExploreShelf.POPULAR, trendingAll.size) },
                        )
                    }
                }
                if (albumCharts.isNotEmpty()) item(key = "charts") { ExploreRow(labels.charts, albumCharts, home, labels, ExploreShelf.TOP_ALBUMS, entry) }
                if (community.isNotEmpty()) item(key = "community") { ExploreRow(labels.community, community, home, labels, ExploreShelf.COMMUNITY, entry) }
            }
        }
    }
}

/** Explore's own labels, read once in the page's composition (see [ShellExplorePage]). */
internal class ExploreLabels(
    val moods: String,
    val newReleases: String,
    val charts: String,
    val community: String,
    val popular: String,
    val popularSource: String,
    val loading: String,
    val retry: String,
    val failed: String,
    val offline: String,
    val seeAll: String,
    val back: String,
    val exploreIndex: String,
    val chartsTitle: String,
    val chartsBody: String,
    /** "More options for %1$s", unformatted: a pick's More button fills in its title with [more]. */
    private val moreTemplate: String,
    /** Each section's See all button as a screen reader names it ("See all: Popular picks"). */
    val seeAllLabels: Map<ExploreShelf, String>,
) {
    /** A pick's More button as a screen reader names it. Formatted here because a pick is composed during a scroll. */
    fun more(title: String): String = moreTemplate.replace("%1\$s", title)
}

/** One grid of category tiles: YouTube's own group heading (null for an ungrouped page) and its rows. */
internal class GenreBlock(val title: String?, val rows: List<List<BrowseItem>>)

/**
 * The categories as grids. [groups] is YouTube Music's own grouping of its whole Moods & genres page;
 * [flat] is the shorter list Home or the Explore page carries, used only when that page is
 * unavailable. Nothing is capped: the point of the page is every category there is.
 */
internal fun genreBlocks(groups: List<MoodGroup>, flat: List<BrowseItem>, columns: Int): List<GenreBlock> = when {
    groups.isNotEmpty() -> groups.mapNotNull { g -> g.items.takeIf { it.isNotEmpty() }?.let { GenreBlock(g.title, it.chunked(columns)) } }
    flat.isNotEmpty() -> listOf(GenreBlock(null, flat.chunked(columns)))
    else -> emptyList()
}

/**
 * Draws the category grids as lazy rows, so a page of fifty tiles composes only the rows on screen
 * (the old grid composed every tile at once, which is why it was capped at three rows). Tile keys carry
 * the group and the row, because YouTube repeats a category across groups.
 */
private fun LazyListScope.genreGrid(blocks: List<GenreBlock>, columns: Int, open: (BrowseItem, String) -> Unit, back: TvReturn, rise: RiseIn, sectionTitle: String) {
    var rowsBefore = 0
    blocks.forEachIndexed { block, grid ->
        item(key = "moods_head_$block") {
            Column {
                Spacer(Modifier.height(if (block == 0) 28.dp else 20.dp))
                // Shell names the section once; each group then carries YouTube's own heading, which
                // arrives in the listener's content language.
                if (block == 0) SectionHeader(sectionTitle)
                grid.title?.let { title ->
                    if (block == 0) Spacer(Modifier.height(10.dp))
                    Text(title, style = Shell.type.label, color = Shell.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        val base = rowsBefore
        itemsIndexed(grid.rows, key = { row, tiles -> "moods_${block}_${row}_${tiles.first().id}_${tiles.first().params}" }) { row, tiles ->
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles.forEachIndexed { col, g ->
                    val id = "genre:${g.id}:${g.params}"
                    key(id) {
                        val tile = Modifier.weight(1f).riseIn(rise, id, (base + row) * columns + col).tvReturnFocus(back, id)
                        GenreTile(g, genreTint(base + row, col), { open(g, id) }, tile)
                    }
                }
                repeat(columns - tiles.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        rowsBefore += grid.rows.size
    }
}

/** Explore's own load ended with nothing to show: [message] and a Retry that loads again. */
@Composable
internal fun ExploreFailed(message: String, retry: String, onRetry: () -> Unit) {
    val c = Shell.colors
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Announced when it appears, as the load ended with nothing on screen to read.
        Text(message, style = Shell.type.body, color = c.ink2, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        // A button, not a chip (a chip reads as an unselected tab): a 48 dp target around the 32 dp pill.
        Box(
            Modifier.heightIn(min = 48.dp).clip(CircleShape).shellPressable(onRetry, focusShape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.heightIn(min = 32.dp).clip(CircleShape).background(c.surface2).padding(horizontal = 14.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                Text(retry, style = Shell.type.label, color = c.ink)
            }
        }
    }
}

/** Two pulsing rows of genre-sized tiles while YouTube Music's Explore data is still on its way. */
@Composable
private fun GenrePlaceholders(columns: Int, labels: ExploreLabels) {
    val c = Shell.colors
    val pulse = rememberShellPulse()
    val label = labels.loading
    Column {
        Spacer(Modifier.height(28.dp))
        SectionHeader(labels.moods)
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.padding(horizontal = 16.dp).semantics { contentDescription = label }.graphicsLayer { alpha = pulse.value },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(2) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { Box(Modifier.weight(1f).height(108.dp).clip(RoundedCornerShape(8.dp)).background(c.surface2)) }
                }
            }
        }
    }
}

@Composable
private fun GenreTile(item: BrowseItem, base: Color, onClick: () -> Unit, modifier: Modifier) {
    val (hover, hovered) = rememberHover()
    val hoverTint = remember(base) { genreHoverTint(base) }
    val tint by animateColorAsState(if (hovered) hoverTint else base, ShellMotion.emphasized())
    val turn by animateFloatAsState(if (hovered) 18f else 25f, ShellMotion.emphasized())
    Box(modifier.height(108.dp).clip(RoundedCornerShape(8.dp)).background(tint).hoverable(hover).shellPressable(onClick, label = item.title).padding(14.dp)) {
        Text(item.title, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box(
            Modifier.align(Alignment.BottomEnd).offset(22.dp, 16.dp).rotate(turn).size(70.dp)
                .clip(RoundedCornerShape(4.dp)).background(Color(0x400B0B0C)),
        )
    }
}

/**
 * A row of cards; [items] must already be unique by id (they key the row). Its header offers See all
 * ([shelf] on [entry]) when the section holds more than a row shows ([seeAllOffered]).
 */
@Composable
private fun ExploreRow(title: String, items: List<YTItem>, home: HomeSlot, labels: ExploreLabels, shelf: ExploreShelf, entry: ExploreEntry) {
    val songs = remember(items) { items.filterIsInstance<SongItem>() }
    val onSeeAll = if (seeAllOffered(shelf, items.size)) ({ entry.showAll(shelf) }) else null
    Spacer(Modifier.height(28.dp))
    SectionHeader(title, labels.seeAll, onSeeAll, actionLabel = labels.seeAllLabels[shelf])
    Spacer(Modifier.height(10.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(items, key = { it.id }) { item ->
            ExploreCard(item, songs, home, Modifier.width(168.dp), Modifier.size(168.dp))
        }
    }
}

/**
 * One card of an Explore row or See all grid: a song plays within [songs], anything else opens through
 * [openItem] (Home's opener unless the caller has its own). [modifier] sizes the card and [artModifier]
 * its artwork; [focus] goes ahead of the card's own press handling, where a focus handle has to sit.
 */
@Composable
internal fun ExploreCard(
    item: YTItem,
    songs: List<SongItem>,
    home: HomeSlot,
    modifier: Modifier,
    artModifier: Modifier,
    openItem: (YTItem) -> Unit = { home.onItemClick(it) },
    focus: Modifier = Modifier,
) {
    val c = Shell.colors
    val playback = LocalPlaybackController.current
    val (hover, hovered) = rememberHover()
    val open: () -> Unit = { if (item is SongItem) playback.play(item, songs) else openItem(item) }
    val menu = home.onItemLongClick?.let { f -> { f(item) } }
    // On desktop Explore sits outside Home's cursor anchor, so the menu anchors beside the card.
    Column(
        focus.navigationPopupSource(RoundedCornerShape(8.dp)).hoverable(hover)
            .shellPressable(open, label = item.title, onLongClick = menu, onRightClick = menu)
            .tvRingRoom().cardHover(hovered).then(modifier),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            ShellArt(item.displayThumbnailUrl, artModifier, shape = if (item is ArtistItem) CircleShape else ShellShapes.Art)
            if (item is SongItem) HoverPlayButton(hovered, 44.dp, { playback.play(item, songs) }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
        Text(item.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitleOf(item)?.takeIf { it.isNotBlank() }?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * Explore's way to YouTube Music's own chart page: a stats glyph, [title], [body] and a chevron. It
 * opens YouTube's page as it is; Turtle adds no ranks.
 */
@Composable
private fun ChartsEntry(title: String, body: String, onClick: () -> Unit) {
    val c = Shell.colors
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp).widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 64.dp)
            .clip(RoundedCornerShape(8.dp)).background(c.surface2)
            .shellPressable(onClick, label = "$title. $body")
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Glyphs.Stats, c.accent, 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body, style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Glyph(Glyphs.ChevronRight, c.ink2, 18.dp)
    }
}

/**
 * YouTube Music's trending songs as unranked picks. Turtle receives them flattened and deduplicated,
 * with no chart issue, market or reporting period, so their positions are not a chart: no rank
 * numbers, and a line under the header says where the songs come from. Ranked charts wait for a
 * verified source (roadmap, "Publish an honest chart experience"). Lime marks the song that is playing.
 * The page shows [shown] (the first ten); a tap plays within [queue], the whole trending list, and
 * [onSeeAll] (null when nothing is held back) opens every pick.
 */
@Composable
private fun PopularPicks(shown: List<SongItem>, queue: List<SongItem>, home: HomeSlot, twoColumns: Boolean, labels: ExploreLabels, onSeeAll: (() -> Unit)?) {
    val c = Shell.colors
    Spacer(Modifier.height(28.dp))
    SectionHeader(labels.popular, labels.seeAll, onSeeAll, actionLabel = labels.seeAllLabels[ExploreShelf.POPULAR])
    Text(
        labels.popularSource, style = Shell.type.bodySmall, color = c.ink2,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
    )
    Spacer(Modifier.height(8.dp))
    val columns = remember(shown, twoColumns) { if (twoColumns) shown.chunked((shown.size + 1) / 2) else listOf(shown) }
    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        columns.forEach { column ->
            Column(Modifier.weight(1f)) {
                column.forEach { song ->
                    key(song.id) { PopularPickRow(song, queue, home, labels) }
                }
            }
        }
    }
}

/** One popular pick: artwork, title, artist and length, with no position. A tap plays it within [queue]. */
@Composable
internal fun PopularPickRow(song: SongItem, queue: List<SongItem>, home: HomeSlot, labels: ExploreLabels, modifier: Modifier = Modifier) {
    val c = Shell.colors
    val playback = LocalPlaybackController.current
    val playing = home.isPlaying.value && home.currentSongId.value == song.id
    val (hover, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.surface2 else Color.Transparent, ShellMotion.emphasized())
    val menu = home.onItemLongClick?.let { f -> { f(song) } }
    Row(
        modifier.fillMaxWidth().navigationPopupSource(RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).background(bg).hoverable(hover)
            .shellPressable({ playback.play(song, queue) }, label = song.title, onLongClick = menu, onRightClick = menu)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // No position column: the play and "now playing" marks sit on the artwork.
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            ShellArt(song.displayThumbnailUrl, Modifier.size(44.dp), shape = RoundedCornerShape(4.dp))
            if (playing || hovered) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x990B0B0C)), contentAlignment = Alignment.Center) {
                    if (playing) Equalizer(height = 12.dp) else Glyph(Glyphs.Play, Color.White, 16.dp)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = Shell.type.body, color = if (playing) c.accent else c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artists.joinToString(", ") { it.name }, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        song.duration?.takeIf { it > 0 }?.let { Text(formatTime(it * 1000), style = Shell.type.bodySmall, color = c.ink2) }
        // Explore is also Android's Browse tab, where long press already opens the menu.
        if (menu != null && ShellPlatform.desktop) {
            Spacer(Modifier.width(8.dp))
            HoverMoreButton(hovered, labels.more(song.title), menu)
        }
    }
}

/** Frames a TV waits for the page swapped in inside Explore to have something to focus. */
private const val TV_SWAP_FOCUS_TRIES = 120
private const val TV_SWAP_SETTLE_FRAMES = 3

