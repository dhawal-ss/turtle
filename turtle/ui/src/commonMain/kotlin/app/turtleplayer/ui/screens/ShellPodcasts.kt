package app.turtleplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.PodcastCategory
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.HoverPlayButton
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.cardHover
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_sp_category_empty
import app.turtleplayer.ui.generated.resources.shell_sp_continue
import app.turtleplayer.ui.generated.resources.shell_sp_left
import app.turtleplayer.ui.generated.resources.shell_sp_loading
import app.turtleplayer.ui.generated.resources.shell_sp_new_episodes
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_business
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_comedy
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_education
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_fiction
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_film_tv
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_health
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_history
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_kids
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_music
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_news
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_science
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_society
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_spirituality
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_sports
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_technology
import app.turtleplayer.ui.generated.resources.shell_sp_pcat_true_crime
import app.turtleplayer.ui.generated.resources.shell_sp_pod_for_you
import app.turtleplayer.ui.generated.resources.shell_sp_pod_tagline
import app.turtleplayer.ui.generated.resources.shell_sp_podcasts
import app.turtleplayer.ui.generated.resources.shell_sp_podcasts_empty_body
import app.turtleplayer.ui.generated.resources.shell_sp_podcasts_empty_title
import app.turtleplayer.ui.generated.resources.shell_sp_popular_episodes
import app.turtleplayer.ui.generated.resources.shell_sp_popular_shows
import app.turtleplayer.ui.generated.resources.shell_sp_retry
import app.turtleplayer.ui.generated.resources.shell_sp_your_shows
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellShapes
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.turtle.HomeSlot
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The categories under Home's Podcasts filter, most browsed first. */
private val PODCAST_CATEGORIES: List<Pair<PodcastCategory, StringResource>> = listOf(
    PodcastCategory.COMEDY to Res.string.shell_sp_pcat_comedy,
    PodcastCategory.TRUE_CRIME to Res.string.shell_sp_pcat_true_crime,
    PodcastCategory.NEWS to Res.string.shell_sp_pcat_news,
    PodcastCategory.SOCIETY to Res.string.shell_sp_pcat_society,
    PodcastCategory.BUSINESS to Res.string.shell_sp_pcat_business,
    PodcastCategory.TECHNOLOGY to Res.string.shell_sp_pcat_technology,
    PodcastCategory.SPORTS to Res.string.shell_sp_pcat_sports,
    PodcastCategory.HEALTH to Res.string.shell_sp_pcat_health,
    PodcastCategory.SCIENCE to Res.string.shell_sp_pcat_science,
    PodcastCategory.HISTORY to Res.string.shell_sp_pcat_history,
    PodcastCategory.EDUCATION to Res.string.shell_sp_pcat_education,
    PodcastCategory.FILM_TV to Res.string.shell_sp_pcat_film_tv,
    PodcastCategory.MUSIC to Res.string.shell_sp_pcat_music,
    PodcastCategory.FICTION to Res.string.shell_sp_pcat_fiction,
    PodcastCategory.KIDS to Res.string.shell_sp_pcat_kids,
    PodcastCategory.SPIRITUALITY to Res.string.shell_sp_pcat_spirituality,
)

/** What Home's Podcasts filter shows on its own page ("For you"). */
internal data class PodcastShelves(
    val continueEpisodes: List<SongItem>,
    val newEpisodes: List<SongItem>,
    val followed: List<PodcastItem>,
    val popular: List<PodcastItem>,
    /** The newest episode of each of the first popular shows. */
    val popularEpisodes: List<SongItem> = emptyList(),
    /** Popular shows are still being looked up (the first time takes a search per show). */
    val popularLoading: Boolean = false,
) {
    val isEmpty: Boolean get() = continueEpisodes.isEmpty() && newEpisodes.isEmpty() && followed.isEmpty()
}

/** Home's podcast shelves, kept for the session so switching chips doesn't reload them. */
internal object ShellPodcastsHome {
    private const val NETWORK_REFRESH_MS = 10 * 60_000L

    var shelves by mutableStateOf<PodcastShelves?>(null)
        private set
    private var fetchedAt: TimeMark? = null

    /** The category whose shows fill the page; null is the listener's own page. */
    var category by mutableStateOf<PodcastCategory?>(null)

    /** Each category's shows once loaded. */
    val categoryShows = mutableStateMapOf<PodcastCategory, List<PodcastItem>>()

    /** Continue listening is local and always refreshed; the network shelves at most every ten minutes. */
    suspend fun refresh(homeShows: List<PodcastItem>) {
        val spoken = TurtleBridge.spoken
        val current = shelves
        val stale = fetchedAt?.let { it.elapsedNow().inWholeMilliseconds > NETWORK_REFRESH_MS } ?: true
        if (current != null && !stale) {
            shelves = current.copy(continueEpisodes = spoken.continueEpisodes())
            return
        }
        coroutineScope {
            val followed = async { spoken.followedShows() }
            val resume = async { spoken.continueEpisodes() }
            val popular = async { spoken.popularShows() }
            val shows = followed.await()
            val fresh = spoken.newEpisodes(shows)
            val followedIds = shows.map { it.id }.toSet()
            // The listener's own shelves draw first; popular shows fill in under them when they are known.
            val own = PodcastShelves(
                continueEpisodes = resume.await(),
                newEpisodes = fresh,
                followed = shows,
                popular = current?.popular.orEmpty(),
                popularEpisodes = current?.popularEpisodes.orEmpty(),
                popularLoading = current?.popular.isNullOrEmpty(),
            )
            shelves = own
            // The well-known names lead; shows YouTube Music's Home suggests follow them.
            val known = (popular.await() + homeShows).distinctBy { it.id }.filterNot { it.id in followedIds }.take(40)
            shelves = own.copy(popular = known, popularLoading = false)
            shelves = own.copy(popular = known, popularLoading = false, popularEpisodes = spoken.latestEpisodes(known))
        }
        fetchedAt = TimeSource.Monotonic.markNow()
    }
}

/**
 * Home's Podcasts filter. "For you" is continue listening (episodes left halfway, which upstream
 * resumes), new episodes from followed shows, the shows themselves, then the best-known shows and
 * what they last put out. A category chip swaps that for the category's shows, best-known first.
 * Shows open upstream's show route through Home's own callbacks; episodes play.
 */
@Composable
internal fun ShellPodcastsSection(slot: HomeSlot, modifier: Modifier = Modifier) {
    val playback = LocalPlaybackController.current
    LaunchedEffect(playback) { ShellSpoken.track(playback) }
    LaunchedEffect(Unit) { ShellPodcastsHome.refresh(slot.uiState.podcasts) }
    val shelves = ShellPodcastsHome.shelves
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val desktop = ShellPlatform.desktop
        val wide = maxWidth > 840.dp
        // Desktop windows wide enough for a grid show rows of cards instead of a scrolling row.
        val showColumns = if (desktop && maxWidth >= 900.dp) (maxWidth / 190.dp).toInt().coerceIn(4, 8) else 0
        val episodeColumns = if (desktop && maxWidth >= 900.dp) (maxWidth / 340.dp).toInt().coerceIn(2, 4) else 0
        val category = ShellPodcastsHome.category
        val categoryColumns = if (desktop) (maxWidth / 190.dp).toInt().coerceIn(4, 8) else if (maxWidth > 600.dp) 5 else 3
        Column {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                IndexLabel(stringResource(Res.string.shell_sp_podcasts))
                Text(stringResource(Res.string.shell_sp_pod_tagline), style = Shell.type.bodySmall, color = Shell.colors.ink2)
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ShellChip(stringResource(Res.string.shell_sp_pod_for_you), category == null, { ShellPodcastsHome.category = null })
                PODCAST_CATEGORIES.forEach { (cat, res) -> ShellChip(stringResource(res), cat == category, { ShellPodcastsHome.category = cat }) }
            }
            if (category != null) {
                Spacer(Modifier.height(20.dp))
                CategoryShows(category, slot, categoryColumns)
                return@Column
            }
            if (shelves == null) {
                PodcastsPlaceholder()
                return@Column
            }
            if (shelves.continueEpisodes.isNotEmpty()) {
                EpisodeShelf(stringResource(Res.string.shell_sp_continue), shelves.continueEpisodes, slot, episodeColumns, queueAll = false)
            }
            if (shelves.newEpisodes.isNotEmpty()) {
                EpisodeShelf(stringResource(Res.string.shell_sp_new_episodes), shelves.newEpisodes, slot, episodeColumns, queueAll = true)
            }
            if (shelves.followed.isNotEmpty()) {
                ShowShelf(stringResource(Res.string.shell_sp_your_shows), shelves.followed, slot, wide, showColumns)
            }
            if (shelves.isEmpty) PodcastsEmpty()
            if (shelves.popular.isNotEmpty()) {
                ShowShelf(stringResource(Res.string.shell_sp_popular_shows), shelves.popular, slot, wide, showColumns, rows = 4)
            } else if (shelves.popularLoading) {
                Spacer(Modifier.height(24.dp))
                SpokenSectionTitle(stringResource(Res.string.shell_sp_popular_shows))
                Spacer(Modifier.height(12.dp))
                BookGridPlaceholder(if (desktop) 6 else 3)
            }
            if (shelves.popularEpisodes.isNotEmpty()) {
                EpisodeShelf(stringResource(Res.string.shell_sp_popular_episodes), shelves.popularEpisodes, slot, episodeColumns, queueAll = false)
            }
        }
    }
}

/** A category's shows as a grid, its best-known shows first; loads once per session, with a retry when nothing came. */
@Composable
private fun CategoryShows(category: PodcastCategory, slot: HomeSlot, columns: Int) {
    val c = Shell.colors
    val desktop = ShellPlatform.desktop
    var retries by remember(category) { mutableIntStateOf(0) }
    var loading by remember(category) { mutableStateOf(false) }
    LaunchedEffect(category, retries) {
        if (ShellPodcastsHome.categoryShows[category] != null && retries == 0) return@LaunchedEffect
        loading = true
        try {
            ShellPodcastsHome.categoryShows[category] = TurtleBridge.spoken.categoryShows(category, refresh = retries > 0)
        } finally {
            loading = false
        }
    }
    val shown = ShellPodcastsHome.categoryShows[category]
    when {
        shown == null || (loading && shown.isEmpty()) -> BookGridPlaceholder(columns)
        shown.isEmpty() -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.shell_sp_category_empty), style = Shell.type.body, color = c.ink2)
            ShellChip(stringResource(Res.string.shell_sp_retry), null, { retries++ })
        }
        else -> Column(Modifier.padding(horizontal = if (desktop) 6.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (desktop) 8.dp else 18.dp)) {
            shown.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 14.dp)) {
                    row.forEach { ShowCard(it, slot, null, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun EpisodeShelf(title: String, episodes: List<SongItem>, slot: HomeSlot, columns: Int, queueAll: Boolean) {
    val desktop = ShellPlatform.desktop
    Column {
        Spacer(Modifier.height(24.dp))
        SpokenSectionTitle(title)
        Spacer(Modifier.height(12.dp))
        if (columns > 0) {
            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                episodes.take(columns * 2).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { EpisodeCard(it, episodes, slot, queueAll, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = if (desktop) 6.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (desktop) 4.dp else 12.dp)) {
                items(episodes, key = { it.id }) { EpisodeCard(it, episodes, slot, queueAll, Modifier.width(300.dp)) }
            }
        }
    }
}

/** An episode as a wide card: art, title, show, time left and a progress line when started. */
@Composable
internal fun EpisodeCard(episode: SongItem, shelf: List<SongItem>, slot: HomeSlot, queueAll: Boolean, modifier: Modifier) {
    val c = Shell.colors
    val playback = LocalPlaybackController.current
    val calm by playback.rememberCalmState()
    val playing = calm.isPlaying && calm.currentSong?.id == episode.id
    val (hover, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.surface3 else c.surface2, ShellMotion.emphasized())
    val play = { playback.play(episode, if (queueAll) shelf else listOf(episode)) }
    val durationMs = (episode.duration ?: 0L) * 1000L
    val position = episode.playbackPositionMs ?: 0L
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(bg).hoverable(hover)
            .shellPressable(play, label = episode.title, onLongClick = slot.onItemLongClick?.let { f -> { f(episode) } })
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ShellArt(episode.thumbnail, Modifier.size(72.dp), shape = ShellShapes.Art)
            HoverPlayButton(hovered && !playing, 32.dp, play, Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                episode.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = if (playing) c.accent else c.ink,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val show = episode.album?.name?.takeIf { it.isNotBlank() } ?: episode.artists.firstOrNull()?.name
            if (show != null) Text(show, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playing) {
                    Equalizer(height = 10.dp)
                    Spacer(Modifier.width(6.dp))
                }
                val meta = when {
                    durationMs > 0 && position > 0 -> stringResource(Res.string.shell_sp_left, spokenLength((durationMs - position).coerceAtLeast(0L) / 1000))
                    durationMs > 0 -> spokenLength(durationMs / 1000)
                    else -> null
                }
                if (meta != null) Text(meta, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
            }
            if (durationMs > 0 && position > 0) SpokenProgress(position.toFloat() / durationMs, Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun ShowShelf(title: String, shows: List<PodcastItem>, slot: HomeSlot, wide: Boolean, columns: Int, rows: Int = 2) {
    val desktop = ShellPlatform.desktop
    Column {
        Spacer(Modifier.height(24.dp))
        SpokenSectionTitle(title)
        Spacer(Modifier.height(12.dp))
        if (columns > 0) {
            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shows.take(columns * rows).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { ShowCard(it, slot, null, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else {
            val art = spokenArt(wide)
            LazyRow(contentPadding = PaddingValues(horizontal = if (desktop) 6.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 14.dp)) {
                items(shows, key = { it.id }) { ShowCard(it, slot, art, Modifier.width(art)) }
            }
        }
    }
}

/** A show as Home's square card; opens upstream's show route (Shell's show page when installed). */
@Composable
private fun ShowCard(show: PodcastItem, slot: HomeSlot, art: Dp?, modifier: Modifier) {
    val c = Shell.colors
    val (hover, hovered) = rememberHover()
    Column(
        modifier.hoverable(hover)
            .shellPressable({ slot.onItemClick(show) }, label = show.title, onLongClick = slot.onItemLongClick?.let { f -> { f(show) } })
            .cardHover(hovered),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ShellArt(show.thumbnail, if (art != null) Modifier.size(art) else Modifier.fillMaxWidth().aspectRatio(1f), shape = ShellShapes.Art)
        Text(show.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        show.author?.takeIf { it.isNotBlank() }?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** Nothing followed or started yet: a short note with the podcast glyph (popular shows follow below). */
@Composable
private fun PodcastsEmpty() {
    val c = Shell.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth()
            .clip(shape).background(c.surface1).border(1.dp, c.hairline, shape).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) { Glyph(Glyphs.Podcast, c.accent, 22.dp) }
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.shell_sp_podcasts_empty_title), style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.ink)
            Text(stringResource(Res.string.shell_sp_podcasts_empty_body), style = Shell.type.bodySmall, color = c.ink2)
        }
    }
}

/** Pulsing placeholder rows while the shelves load. */
@Composable
internal fun PodcastsPlaceholder() {
    val c = Shell.colors
    val pulse = rememberShellPulse()
    val label = stringResource(Res.string.shell_sp_loading)
    Column(
        Modifier.padding(16.dp, 24.dp, 16.dp, 0.dp).semantics { contentDescription = label }.graphicsLayer { alpha = pulse.value },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(180.dp).height(22.dp).clip(RoundedCornerShape(4.dp)).background(c.surface2))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(2) { Box(Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(8.dp)).background(c.surface2)) }
        }
        Box(Modifier.width(140.dp).height(22.dp).clip(RoundedCornerShape(4.dp)).background(c.surface2))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) { Box(Modifier.weight(1f).aspectRatio(1f).clip(ShellShapes.Art).background(c.surface2)) }
        }
    }
}
