package app.turtleplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.turtleplayer.ui.components.isTv
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.SearchBlocks
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.ui.components.tvPage
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.Equalizer
import app.turtleplayer.ui.components.HoverMoreButton
import app.turtleplayer.ui.components.HoverPlayButton
import app.turtleplayer.ui.generated.resources.shell_item_more
import app.turtleplayer.ui.components.InfinityCube
import app.turtleplayer.bridge.InfinitySeed
import app.turtleplayer.ui.generated.resources.shell_infinity_title
import app.turtleplayer.ui.generated.resources.shell_search_mood_mix
import app.turtleplayer.ui.generated.resources.shell_search_mood_mix_body
import com.metrolist.shared.ui.playback.LocalPlaybackController
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.cardHover
import app.turtleplayer.ui.components.indexCase
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_albums
import app.turtleplayer.ui.generated.resources.shell_artists
import app.turtleplayer.ui.generated.resources.shell_browse_all
import app.turtleplayer.ui.generated.resources.shell_browse_see_all
import app.turtleplayer.ui.generated.resources.shell_search_from_library
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import app.turtleplayer.ui.generated.resources.shell_clear_search
import app.turtleplayer.ui.generated.resources.shell_search_identify
import app.turtleplayer.ui.generated.resources.shell_filter_top
import app.turtleplayer.ui.generated.resources.shell_genre_1
import app.turtleplayer.ui.generated.resources.shell_genre_2
import app.turtleplayer.ui.generated.resources.shell_genre_3
import app.turtleplayer.ui.generated.resources.shell_genre_4
import app.turtleplayer.ui.generated.resources.shell_genre_5
import app.turtleplayer.ui.generated.resources.shell_genre_6
import app.turtleplayer.ui.generated.resources.shell_genre_7
import app.turtleplayer.ui.generated.resources.shell_genre_8
import app.turtleplayer.ui.generated.resources.shell_kind_album
import app.turtleplayer.ui.generated.resources.shell_kind_artist
import app.turtleplayer.ui.generated.resources.shell_kind_playlist
import app.turtleplayer.ui.generated.resources.shell_kind_song
import app.turtleplayer.ui.generated.resources.shell_meta_pair
import app.turtleplayer.ui.generated.resources.shell_playlists
import app.turtleplayer.ui.generated.resources.shell_recent_searches
import app.turtleplayer.ui.generated.resources.shell_search_failed
import app.turtleplayer.ui.generated.resources.shell_search_offline
import app.turtleplayer.ui.generated.resources.shell_search_offline_hint
import app.turtleplayer.ui.generated.resources.shell_search_offline_typing
import app.turtleplayer.ui.generated.resources.shell_search_offline_results
import app.turtleplayer.ui.generated.resources.shell_search_offline_stale
import app.turtleplayer.ui.generated.resources.shell_search_failed_hint
import app.turtleplayer.ui.generated.resources.shell_search_asked_offline
import app.turtleplayer.ui.generated.resources.shell_search_asked_offline_hint
import app.turtleplayer.ui.generated.resources.shell_search_hidden
import app.turtleplayer.ui.generated.resources.shell_search_hidden_hint
import app.turtleplayer.ui.generated.resources.shell_search_no_results_filter
import app.turtleplayer.ui.generated.resources.shell_search_show_all
import app.turtleplayer.ui.generated.resources.shell_search_slow
import app.turtleplayer.ui.generated.resources.shell_search_more_coming
import app.turtleplayer.ui.generated.resources.shell_search_hint
import app.turtleplayer.ui.generated.resources.shell_search_liked_badge
import app.turtleplayer.ui.generated.resources.shell_search_liked_song
import app.turtleplayer.ui.generated.resources.shell_search_loading
import app.turtleplayer.ui.generated.resources.shell_search_no_results
import app.turtleplayer.ui.generated.resources.shell_search_no_results_hint
import app.turtleplayer.ui.generated.resources.shell_search_remove_history
import app.turtleplayer.ui.generated.resources.shell_search_retry
import app.turtleplayer.ui.generated.resources.shell_search_title
import app.turtleplayer.ui.generated.resources.shell_set_explicit_badge
import app.turtleplayer.ui.generated.resources.shell_songs
import app.turtleplayer.ui.generated.resources.shell_sp_episodes
import app.turtleplayer.ui.generated.resources.shell_sp_kind_episode
import app.turtleplayer.ui.generated.resources.shell_sp_kind_podcast
import app.turtleplayer.ui.generated.resources.shell_sp_podcasts
import app.turtleplayer.ui.generated.resources.shell_top_result
import app.turtleplayer.ui.generated.resources.shell_vibe_1
import app.turtleplayer.ui.generated.resources.shell_vibe_2
import app.turtleplayer.ui.generated.resources.shell_vibe_3
import app.turtleplayer.ui.generated.resources.shell_vibe_4
import app.turtleplayer.ui.generated.resources.shell_videos
import app.turtleplayer.ui.generated.resources.shell_vibes_title
import app.turtleplayer.ui.theme.LocalShellGround
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellShapes
import app.turtleplayer.ui.theme.ShellTheme
import app.turtleplayer.ui.theme.readableTint
import com.metrolist.shared.generated.resources.explicit
import com.metrolist.shared.generated.resources.Res as SharedRes
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.turtle.SearchSlot
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// Darkened where needed so the tiles' white labels read (see GenreTints on Explore).
internal val GENRE_TINTS = listOf(0xFF3E6FD8, 0xFFC4577A, 0xFF8A4FD1, 0xFF2E7E9E, 0xFFB7792B, 0xFFC2412E, 0xFF3B3F8F, 0xFF2E9E7A)
    .map { readableTint(Color(it), listOf(Color.White)) }
private val GENRES = listOf(Res.string.shell_genre_1, Res.string.shell_genre_2, Res.string.shell_genre_3, Res.string.shell_genre_4, Res.string.shell_genre_5, Res.string.shell_genre_6, Res.string.shell_genre_7, Res.string.shell_genre_8)
private val VIBES = listOf(Res.string.shell_vibe_1, Res.string.shell_vibe_2, Res.string.shell_vibe_3, Res.string.shell_vibe_4)
private val FILTERS: List<Pair<SearchFilter?, StringResource>> = listOf(
    null to Res.string.shell_filter_top,
    SearchFilter.SONG to Res.string.shell_songs,
    SearchFilter.ARTIST to Res.string.shell_artists,
    SearchFilter.ALBUM to Res.string.shell_albums,
    SearchFilter.FEATURED_PLAYLIST to Res.string.shell_playlists,
)

/** Shows and episodes, unless upstream's "hide podcasts" setting is on. */
private val PODCAST_FILTERS: List<Pair<SearchFilter?, StringResource>> = listOf(
    SearchFilter.PODCAST to Res.string.shell_sp_podcasts,
    SearchFilter.EPISODE to Res.string.shell_sp_episodes,
)

/** Only the first results rise in (H-Motion); the rest of a long list appears without delay. */
private const val RISE_COUNT = 8

private const val TYPING_LIBRARY_ROWS = 4
private const val TYPING_HISTORY_ROWS = 3

/** How long a search may run before the page says so and offers a retry. */
private const val SLOW_SEARCH_MS = 8_000L

/**
 * Shell's Search, in Spotify's familiar shape: a white search field, Browse all tiles before typing,
 * suggestions while typing, and after searching a top result followed by songs and card rows.
 * Results are upstream's search page, already re-ranked by our engine (HOOKS.md #20).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShellSearch(slot: SearchSlot) = ShellTheme {
    val c = Shell.colors
    val s = slot.uiState
    BoxWithConstraints(slot.modifier.fillMaxSize().background(LocalShellGround.current ?: c.ground).tvPage()) {
        val wide = maxWidth > 840.dp
        val tv = isTv()
        val listState = rememberLazyListState()
        // A new search or filter starts at the top; coming back to the same results keeps the place.
        val resultsKey = if (s.isQuerySubmitted) "${s.query}\u0000${s.selectedFilter}" else null
        var scrolledFor by rememberSaveable { mutableStateOf(resultsKey) }
        LaunchedEffect(resultsKey) {
            if (resultsKey != null && resultsKey != scrolledFor) listState.scrollToItem(0)
            scrolledFor = resultsKey
        }
        OnTabReselected("search") { listState.animateScrollToItem(0) }

        val memory = remember { SearchMemory() }
        val grip = remember { ResultGrip() }
        // Upstream switches the filter at once and keeps the last filter's rows until the new answer lands.
        // Those answer another question, so they are not shown; the same filter asked again keeps its own.
        if (!s.isSearching) memory.landedFilter = s.selectedFilter
        // Results, de-duplicated by id once per page so LazyColumn keys stay unique.
        val filtered = s.filteredResults.takeIf { memory.landedFilter == s.selectedFilter }
        val filteredItems = remember(filtered) { filtered?.items.orEmpty().distinctBy { it.id } }
        // Turtle's local stage: the listener's own songs for the submitted query, there before YouTube
        // answers. Keyed to the query, so a newer search cancels an older one, and tagged with it, so a
        // late answer never shows under another query. The online page (already re-ranked with the
        // library, HOOKS.md #20) replaces it when it lands; filtered searches never use it. Keyed to the
        // connection too: offline, the bridge keeps only songs that can play, so a flip asks again. The same
        // when YouTube could not be reached (upstream then fell back to its offline page).
        val network by remember { PlaybackNetworkStateStore.state }.collectAsState()
        val unreachable = s.selectedFilter == null && s.searchFailed
        val localPage by produceState<LocalPage?>(null, s.query, s.isQuerySubmitted, network.connected, unreachable) {
            value = null
            val q = s.query
            if (s.isQuerySubmitted && q.isNotBlank()) value = LocalPage(q, network.connected, unreachable, ShellSearchLocal.search(q, unreachable, false))
        }
        val local = localPage?.takeIf { it.query == s.query && it.connected == network.connected && it.unreachable == unreachable && s.isQuerySubmitted }
            ?.page?.summaries.orEmpty()
        // A submitted query Turtle's engine reads as a mood phrase ("rainy sunday jazz") can start an Infinity Mix.
        // Parsed on device; tagged with its query, so a late answer never shows under another one.
        val moodAnswer by produceState<Pair<String, String?>?>(null, s.query, s.isQuerySubmitted) {
            value = null
            val q = s.query
            if (s.isQuerySubmitted && q.isNotBlank()) value = q to TurtleBridge.infinityMoodPhrase(q)
        }
        val moodFound = moodAnswer?.takeIf { it.first == s.query && s.isQuerySubmitted }?.second
        val online = s.searchSummary?.summaries.orEmpty()
        // Whether upstream built this page offline, read when it lands: the view model re-derives
        // searchSummary (block lists) but sets unfilteredSearchSummary only when a search completes. The
        // view model outlives this screen, so the answer is kept in SearchPageOrigin for a rebuilt screen.
        // A page that landed while the screen was gone counts as online: offline, only our songs show.
        val pageAtStart = remember { s.unfilteredSearchSummary }
        val filteredAtStart = remember { s.unfilteredResults ?: s.filteredResults }
        val fetchedOffline = remember(s.unfilteredSearchSummary) {
            val page = s.unfilteredSearchSummary
            when {
                page != null && page === SearchPageOrigin.page -> SearchPageOrigin.offline
                page != null && page === pageAtStart -> false
                else -> (!network.connected).also { if (page != null) SearchPageOrigin.landed(page, it) }
            }
        }
        // Upstream's offline page: searched offline, or its fallback after YouTube could not be reached.
        val offlinePage = unreachable || (!network.connected && fetchedOffline)
        // Offline, upstream's page is a plain SQL match of the library; ours is typo-tolerant and ranked.
        val fromLibrary = s.selectedFilter == null && local.isNotEmpty() && (online.isEmpty() || !network.connected || unreachable)
        val ownPage = remember(online, local, fromLibrary, offlinePage) {
            // On upstream's offline page, its albums, artists and playlists (already limited to what plays
            // offline) stay below our ranked songs; only its song sections are ours to replace. A page
            // fetched online before the connection dropped holds YouTube's, which may not open offline.
            val shown = when {
                fromLibrary && offlinePage -> local + online.filterNot { it.isTopResult || it.items.all { i -> i is SongItem } }
                fromLibrary -> local
                else -> online
            }
            shown.map { it.copy(items = it.items.distinctBy { item -> item.id }) }
        }
        // YouTube's page takes the local one's place when it lands, unless the listener is on a row right
        // then: the page would change under the finger or the keyboard. It goes below until they leave.
        val heldLocal = memory.local?.takeIf { !fromLibrary && grip.held && memory.localKey == resultsKey && s.selectedFilter == null && network.connected && online.isNotEmpty() }
        when {
            fromLibrary -> { memory.localKey = resultsKey; memory.local = ownPage }
            heldLocal == null -> memory.local = null
        }
        val summaries = remember(ownPage, heldLocal) { if (heldLocal == null) ownPage else keepLocalAbove(heldLocal, ownPage) }
        // Its card sits above the results, so a phrase read after they came waits the same way.
        val moodPhrase = if (grip.held && resultsKey != null && summaries.isNotEmpty()) memory.phrase?.takeIf { it == moodFound } else moodFound
        memory.phrase = moodPhrase
        // As you type: the listener's recent searches and own songs for the prefix, from the first
        // character and without the network. A newer keystroke cancels the older call, and the
        // rows stay until the next answer lands so they do not flicker.
        val typingQuery = if (s.isQuerySubmitted) "" else s.query.trim()
        val typingMatches by produceState<List<YTItem>>(emptyList(), typingQuery, network.connected) {
            if (typingQuery.isEmpty()) {
                value = emptyList()
                return@produceState
            }
            value = ShellSearchLocal.search(typingQuery, false, true)?.summaries.orEmpty().flatMap { it.items }.distinctBy { it.id }.take(TYPING_LIBRARY_ROWS)
        }
        val historyMatches = remember(s.searchHistory, typingQuery) {
            if (typingQuery.isEmpty()) {
                emptyList()
            } else {
                s.searchHistory.distinct().filter { h ->
                    !h.equals(typingQuery, ignoreCase = true) &&
                        (h.startsWith(typingQuery, ignoreCase = true) || h.contains(" $typingQuery", ignoreCase = true))
                }.take(TYPING_HISTORY_ROWS)
            }
        }
        val top = remember(summaries) { summaries.firstOrNull { it.isTopResult }?.items?.firstOrNull() }
        val rest = remember(summaries) { summaries.filterNot { it.isTopResult } }
        val songsBeside = remember(rest, top, wide, heldLocal) {
            // While the local page is held, only its own songs may sit beside its top result.
            if (wide && top != null) (if (heldLocal != null) heldLocal.filterNot { it.isTopResult } else rest).firstOrNull { sm -> sm.items.isNotEmpty() && sm.items.all { it is SongItem } } else null
        }
        val sections = remember(rest, songsBeside) { rest.filter { it !== songsBeside && it.items.isNotEmpty() } }
        // Online only, so stale suggestions do not linger offline, and without what the rows above already show.
        // Upstream keeps the last query's suggestions until new ones land, and for good when that request
        // fails. A letter or two later they still help (a misspelling can keep the very same ones); under
        // other text only those that contain it stay.
        val suggestedFor = remember(s.searchSuggestions) { typingQuery }
        val sameText = typingQuery.commonPrefixWith(suggestedFor, ignoreCase = true).length >= maxOf(2, typingQuery.length - 2)
        fun stillFits(text: String) = sameText || text.contains(typingQuery, ignoreCase = true)
        val suggestionQueries = remember(s.searchSuggestions, historyMatches, network.connected, typingQuery) {
            if (!network.connected) {
                emptyList()
            } else {
                s.searchSuggestions?.queries.orEmpty().distinct().filter(::stillFits)
                    .filterNot { q -> historyMatches.any { it.equals(q, ignoreCase = true) } }.take(6)
            }
        }
        val suggested = remember(s.searchSuggestions, typingMatches, network.connected, typingQuery) {
            if (!network.connected) {
                emptyList()
            } else {
                val shown = typingMatches.mapTo(HashSet()) { it.id }
                s.searchSuggestions?.recommendedItems.orEmpty().distinctBy { it.id }
                    .filter { it.id !in shown && (stillFits(it.title) || stillFits(searchSubtitle(it).orEmpty())) }
            }
        }
        // An artist (or album, or song) typed in full leads the text suggestions instead of ending them.
        val exact = remember(suggested, typingQuery) { exactMatch(typingQuery, suggested) }
        // Rows that land while the listener is on one wait for the next keystroke, or for them to leave.
        val lastTyping = memory.typing?.takeIf { grip.held && it.query == typingQuery && it.connected == network.connected }
        val typed = lastTyping
            ?: TypingRows(typingQuery, network.connected, historyMatches, typingMatches, exact, suggestionQueries, suggested.filter { it.id != exact?.id }.take(5))
        memory.typing = typed

        val showingFiltered = s.selectedFilter != null && filtered != null
        val hasResults = if (s.selectedFilter != null) filteredItems.isNotEmpty() else summaries.any { it.items.isNotEmpty() }
        remember(s.unfilteredResults ?: s.filteredResults, s.isSearching) {
            val page = s.unfilteredResults ?: s.filteredResults
            if (!s.isSearching) memory.filteredLanded(page, network.connected, first = page === filteredAtStart)
        }
        val hiddenByBlocks by SearchBlocks.emptied.collectAsState()
        val outcome =
            searchOutcome(
                // An empty filtered page with more behind it is still loading its first row.
                hasResults = hasResults || (showingFiltered && filtered?.continuation != null),
                searching = s.isSearching || !s.hasSearched,
                localPending = s.selectedFilter == null && localPage == null,
                connected = network.connected,
                failed = s.searchFailed,
                landedOffline = if (s.selectedFilter != null) memory.filteredOffline else fetchedOffline,
                hidden =
                    if (s.selectedFilter != null) {
                        s.unfilteredResults?.items.orEmpty().isNotEmpty()
                    } else {
                        hiddenByBlocks == s.query || s.unfilteredSearchSummary?.summaries.orEmpty().any { it.items.isNotEmpty() }
                    },
                filtered = s.selectedFilter != null,
            )
        // The same question again: the query, under the filter it was asked with.
        val retry: () -> Unit = { s.selectedFilter?.let { slot.onFilterSelected(it) } ?: slot.onSearch(s.query) }
        // A search that hangs is not left as a pulsing page: after a while it says so and offers a retry.
        val slow by produceState(false, resultsKey, s.isSearching) {
            value = false
            if (resultsKey != null && s.isSearching) {
                delay(SLOW_SEARCH_MS)
                value = true
            }
        }
        // Keys of results that already rose in for this query and filter, so scrolling back never replays it.
        val risen = remember(s.query, s.selectedFilter) { mutableSetOf<Any>() }

        // Paging, keyed like upstream so a page that still leaves us near the end asks for the next one.
        LaunchedEffect(s.selectedFilter, filtered?.continuation, filteredItems.size, s.isLoadingMore, s.loadMoreFailed) {
            if (s.selectedFilter == null || filtered?.continuation == null || s.isLoadingMore || s.loadMoreFailed) return@LaunchedEffect
            snapshotFlow {
                val info = listState.layoutInfo
                info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 3
            }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) slot.onLoadMore() }
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = slot.contentPadding.calculateTopPadding() + 12.dp, bottom = slot.contentPadding.calculateBottomPadding() + 24.dp),
            modifier = grip.list(Modifier.fillMaxSize().padding(horizontal = if (ShellPlatform.desktop) 8.dp else 0.dp)),
        ) {
            if (slot.showSearchBar) {
                item(key = "title") {
                    Text(stringResource(Res.string.shell_search_title), style = Shell.type.headline, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp))
                    Spacer(Modifier.height(12.dp))
                }
                item(key = "field") { Box(grip.chrome()) { SearchField(slot) } }
            }

            when {
                !s.isQuerySubmitted && s.query.isBlank() -> {
                    val history = s.searchHistory.distinct().take(8)
                    if (history.isNotEmpty()) {
                        item(key = "recent") { SectionTitle(stringResource(Res.string.shell_recent_searches)) }
                        items(history, key = { "h:$it" }) { q -> HistoryRow(q, slot) }
                    }
                    item(key = "vibes") {
                        SectionTitle(stringResource(Res.string.shell_vibes_title))
                        VibeChips(slot)
                    }
                    // Not on a TV: a category opens upstream's own page, where the remote has no focus mark and
                    // cannot reach the tiles. The vibes above and the Infinity sheet cover moods and genres there.
                    if (!tv) item(key = "browse") {
                        val openBrowse = rememberOpenBrowse()
                        Row(verticalAlignment = Alignment.Bottom) {
                            Box(Modifier.weight(1f)) { SectionTitle(stringResource(Res.string.shell_browse_all)) }
                            // The whole of Browse, over Search: Back returns here. A 48 dp touch target; the
                            // text names it, so no separate label (it would be read twice).
                            Box(
                                Modifier.padding(end = 8.dp).heightIn(min = 48.dp).clip(CircleShape)
                                    .shellPressable(openBrowse, focusShape = CircleShape).padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(stringResource(Res.string.shell_browse_see_all), style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink2)
                            }
                        }
                        val cols = if (wide) 4 else 2
                        // YouTube Music's own categories once Home has them, or (signed in, when Home's feed has
                        // none) once Explore's own load has: each opens its Browse page as a real route through
                        // Home's opener, so Back returns to Search. Until then, the fixed tiles search for their name.
                        val homeMoods = ShellBrowse.home?.uiState?.moodsAndGenres
                        val explore = rememberExploreState(wanted = homeMoods != null && homeMoods.isEmpty())
                        val categories = remember(homeMoods, explore.data) { ShellBrowse.categories(explore.data).take(GENRES.size) }
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (categories.isNotEmpty()) {
                                categories.withIndex().chunked(cols).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        row.forEach { (i, item) -> BrowseTile(item.title, GENRE_TINTS[i % GENRE_TINTS.size], { ShellBrowse.openItem(item) }, Modifier.weight(1f)) }
                                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                GENRES.withIndex().chunked(cols).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        row.forEach { (i, res) -> val g = stringResource(res); BrowseTile(g, GENRE_TINTS[i], { slot.onSearch(g) }, Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }

                !s.isQuerySubmitted -> {
                    // A held list still lets go of a search the listener removes.
                    items(typed.history.filter { it in s.searchHistory }, key = { "th:$it" }) { q -> HistoryRow(q, slot) }
                    if (typed.library.isNotEmpty()) {
                        item(key = "typing_library") { SectionTitle(stringResource(Res.string.shell_search_from_library)) }
                        items(typed.library, key = { "tl:${it.id}" }) { item -> Box(Modifier.widthIn(max = 760.dp)) { ResultRow(item, slot) } }
                    }
                    typed.exact?.let { item -> item(key = "r:${item.id}") { Box(Modifier.widthIn(max = 760.dp)) { ResultRow(item, slot) } } }
                    items(typed.queries, key = { "q:$it" }) { q ->
                        Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().shellPressable({ slot.onSearch(q) }).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Glyphs.Search, c.ink2, 18.dp)
                            Spacer(Modifier.width(14.dp))
                            Text(q, style = Shell.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    items(typed.items, key = { "r:${it.id}" }) { item -> Box(Modifier.widthIn(max = 760.dp)) { ResultRow(item, slot) } }
                    if (!network.connected) {
                        item(key = "typing_offline") { SearchStatusLine(false, stringResource(Res.string.shell_search_offline_typing), null) }
                    }
                }

                else -> {
                    item(key = "filters") {
                        Row(grip.chrome().horizontalScroll(rememberScrollState()).padding(16.dp, 14.dp, 16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val filters = if (Settings.shared.hidePodcasts) FILTERS else FILTERS + PODCAST_FILTERS
                            filters.forEach { (f, res) -> ShellChip(stringResource(res), s.selectedFilter == f, { slot.onFilterSelected(f) }) }
                        }
                    }
                    // One line says where the rows below come from and what is still missing.
                    val libraryRows = fromLibrary || heldLocal != null
                    val landedOffline = if (s.selectedFilter != null) memory.filteredOffline else fetchedOffline
                    val status: StringResource? =
                        when {
                            slow -> Res.string.shell_search_slow
                            outcome != SearchOutcome.RESULTS -> null
                            !network.connected -> if (fromLibrary || landedOffline) Res.string.shell_search_offline_results else Res.string.shell_search_offline_stale
                            s.searchFailed -> Res.string.shell_search_failed
                            libraryRows && s.isSearching -> Res.string.shell_search_more_coming
                            landedOffline -> Res.string.shell_search_asked_offline
                            else -> null
                        }
                    if (libraryRows || status != null) {
                        val canRetry = slow || (status != null && status != Res.string.shell_search_more_coming)
                        item(key = "from_library") { SearchStatusLine(libraryRows, status?.let { stringResource(it) }, retry.takeIf { canRetry }) }
                    }
                    when {
                        outcome == SearchOutcome.SEARCHING -> item(key = "skeleton") { SkeletonRows() }
                        outcome != SearchOutcome.RESULTS -> item(key = "empty") { NothingToShow(outcome, slot, retry) }
                        s.selectedFilter != null -> {
                            itemsIndexed(filteredItems, key = { _, it -> "f:${it.id}" }) { i, item ->
                                ResultRow(item, slot, modifier = Modifier.rise("f:${item.id}", i, risen))
                            }
                            if (s.isLoadingMore || s.loadMoreFailed) {
                                item(key = "more") {
                                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                        if (s.loadMoreFailed) {
                                            ShellChip(stringResource(Res.string.shell_search_retry), null, { slot.onLoadMore() })
                                        } else {
                                            CircularProgressIndicator(Modifier.size(20.dp), color = c.ink2, strokeWidth = 2.dp)
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            var n = 0
                            // A mood phrase leads with the mix it can start; the results follow.
                            val phrase = moodPhrase?.takeIf { network.connected }
                            if (phrase != null) {
                                n = 1
                                item(key = "mood_mix") { MoodMixCard(phrase, wide, Modifier.padding(top = 14.dp).rise("mood_mix", 0, risen)) }
                            }
                            val lead = n
                            if (top != null && songsBeside != null) {
                                n = lead + 1 + minOf(4, songsBeside.items.size)
                                // Spotify's desktop shape: the top result beside the first four songs.
                                item(key = "top") {
                                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(0.42f)) {
                                            SectionTitle(stringResource(Res.string.shell_top_result))
                                            TopResultCard(top, slot, wide, Modifier.weight(1f).rise("top:${top.id}", lead, risen))
                                        }
                                        Column(Modifier.weight(0.58f)) {
                                            SectionTitle(sectionTitle(songsBeside), start = 0.dp)
                                            songsBeside.items.take(4).forEachIndexed { i, item ->
                                                ResultRow(item, slot, compact = true, modifier = Modifier.rise("sb:${item.id}", lead + i + 1, risen))
                                            }
                                        }
                                    }
                                }
                            } else if (top != null) {
                                n = lead + 1
                                item(key = "top") {
                                    SectionTitle(stringResource(Res.string.shell_top_result))
                                    TopResultCard(top, slot, wide, Modifier.rise("top:${top.id}", lead, risen))
                                }
                            }
                            sections.forEachIndexed { si, summary ->
                                if (summary.items.all { it is SongItem }) {
                                    val rows = summary.items.take(6)
                                    val base = n
                                    n += rows.size
                                    item(key = "t:$si:${summary.title}") { SectionTitle(sectionTitle(summary)) }
                                    itemsIndexed(rows, key = { _, it -> "s:$si:${it.id}" }) { i, item ->
                                        ResultRow(item, slot, modifier = Modifier.rise("s:$si:${item.id}", base + i, risen))
                                    }
                                } else {
                                    val index = n++
                                    item(key = "c:$si:${summary.title}") {
                                        Column(Modifier.rise("c:$si:${summary.title}", index, risen)) {
                                            SectionTitle(sectionTitle(summary))
                                            CardRow(summary.items, slot, wide)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * H-Motion's rise: fade in and lift 10dp, 300ms emphasized, staggered 80 + i×40ms. Only the first
 * [RISE_COUNT] results animate, and each key only once per result set ([risen]). In place under
 * reduced motion.
 */
@Composable
private fun Modifier.rise(key: Any, index: Int, risen: MutableSet<Any>): Modifier {
    if (Shell.reducedMotion) return this
    val progress = remember(key) { Animatable(if (index < RISE_COUNT && risen.add(key)) 0f else 1f) }
    LaunchedEffect(key) {
        if (progress.value < 1f) {
            progress.animateTo(1f, ShellMotion.emphasized(80 + index * ShellMotion.STAGGER_MS))
        }
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 10.dp.toPx()
    }
}

@Composable
private fun SearchField(slot: SearchSlot) {
    val c = Shell.colors
    val q = slot.uiState.query
    // A TV shows where the remote is: the ring is also the field's focus mark there.
    val tv = isTv()
    var focused by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val ring by animateColorAsState(if (q.isNotEmpty() || (tv && focused)) c.accent else c.accent.copy(alpha = 0f), ShellMotion.timed(200))
    val textStyle = Shell.type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium)
    val hint = stringResource(Res.string.shell_search_hint)
    // Song recognition is upstream's Android route (Screen.Recognition, which asks for the microphone
    // itself); desktop registers no such route, so the button stays off there.
    // A TV has no microphone to hear a song with, so it gets no button either.
    val navigator = if (ShellPlatform.desktop || tv) null else LocalNavigator.current
    val identify: (() -> Unit)? = navigator?.let { { it.navigate(Screen.Recognition) } }
    // Upstream asks for focus whenever its search screen opens or comes back from results
    // (SearchScreen's hasRequestedInitialFocus). On a phone that raised the keyboard over the tab bar
    // and half of Browse all as soon as the tab opened. There its requester is parked on an empty
    // box, where a request finds nothing to focus, and the field takes focus only from the listener:
    // a tap, Tab or a screen reader's click. Desktop has no on-screen keyboard and keeps upstream's.
    val parked = !ShellPlatform.desktop
    if (parked) Box(Modifier.focusRequester(slot.focusRequester))
    // The ring sits just outside the field, like H-Search's box-shadow: a 2dp border around a 2dp gap.
    Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().border(2.dp, ring, RoundedCornerShape(10.dp)).padding(2.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(8.dp)).background(c.ink)
                .padding(start = 12.dp, end = if (q.isEmpty() && identify == null) 12.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.Search, c.ground, 22.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                // The field carries the hint as its label, so screen readers don't read the placeholder twice.
                if (q.isEmpty()) Text(hint, style = textStyle, color = c.ground.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics {})
                BasicTextField(
                    value = q,
                    onValueChange = slot.onQueryChange,
                    singleLine = true,
                    textStyle = textStyle.copy(color = c.ground),
                    cursorBrush = SolidColor(c.ground),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { slot.onSearch(q) }),
                    modifier = Modifier.fillMaxWidth().then(if (parked) Modifier else Modifier.focusRequester(slot.focusRequester))
                        .then(
                            if (!tv) {
                                Modifier
                            } else {
                                // A text field keeps the arrow keys for its cursor, which leaves a remote stuck in it.
                                // Up and Down always move on; Left does while there is nothing to move the cursor through.
                                Modifier.onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { event ->
                                    val move = when (event.key) {
                                        Key.DirectionDown -> FocusDirection.Down
                                        Key.DirectionUp -> FocusDirection.Up
                                        Key.DirectionLeft -> FocusDirection.Left.takeIf { q.isEmpty() }
                                        else -> null
                                    }
                                    if (move != null && event.type == KeyEventType.KeyDown) focusManager.moveFocus(move)
                                    move != null
                                }
                            },
                        )
                        .semantics { contentDescription = hint },
                )
            }
            if (q.isNotEmpty()) {
                GlyphButton(Glyphs.Close, stringResource(Res.string.shell_clear_search), { slot.onQueryChange("") }, c.ground, size = 48.dp, iconSize = 16.dp)
            } else if (identify != null) {
                GlyphButton(Glyphs.Identify, stringResource(Res.string.shell_search_identify), identify, c.ground, size = 48.dp, iconSize = 20.dp)
            }
        }
    }
}

/** A recent search: tap to search again, ✕ (48dp target) to forget it. */
@Composable
private fun HistoryRow(q: String, slot: SearchSlot) {
    val c = Shell.colors
    Row(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().shellPressable({ slot.onHistoryItemClick(q) }).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Glyphs.History, c.ink2, 18.dp)
        Spacer(Modifier.width(14.dp))
        Text(q, style = Shell.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        GlyphButton(Glyphs.Close, stringResource(Res.string.shell_search_remove_history, q), { slot.onRemoveHistoryItem(q) }, c.ink2, size = 48.dp, iconSize = 14.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VibeChips(slot: SearchSlot, modifier: Modifier = Modifier.padding(horizontal = 16.dp)) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        VIBES.forEach { res -> val v = stringResource(res); ShellChip(v, null, { slot.onSearch(v) }) }
    }
}

/** Why there is nothing here, and the one thing that may help: a retry, all the results, or a vibe. */
@Composable
private fun NothingToShow(outcome: SearchOutcome, slot: SearchSlot, retry: () -> Unit) {
    val q = slot.uiState.query
    val tryAgain: @Composable () -> Unit = { ShellChip(stringResource(Res.string.shell_search_retry), null, retry) }
    val showAll: @Composable () -> Unit = { ShellChip(stringResource(Res.string.shell_search_show_all), null, { slot.onFilterSelected(null) }) }
    val vibes: @Composable () -> Unit = { VibeChips(slot, Modifier) }
    when (outcome) {
        SearchOutcome.OFFLINE -> Message(stringResource(Res.string.shell_search_offline), stringResource(Res.string.shell_search_offline_hint, q), tryAgain)
        SearchOutcome.NO_ANSWER -> Message(stringResource(Res.string.shell_search_failed), stringResource(Res.string.shell_search_failed_hint), tryAgain)
        SearchOutcome.ASKED_OFFLINE -> Message(stringResource(Res.string.shell_search_asked_offline), stringResource(Res.string.shell_search_asked_offline_hint), tryAgain)
        SearchOutcome.HIDDEN ->
            Message(
                stringResource(Res.string.shell_search_hidden, q), stringResource(Res.string.shell_search_hidden_hint),
                if (slot.uiState.selectedFilter != null) showAll else vibes,
            )
        SearchOutcome.NO_MATCH_IN_FILTER -> Message(stringResource(Res.string.shell_search_no_results_filter, q), null, showAll)
        else -> Message(stringResource(Res.string.shell_search_no_results, q), stringResource(Res.string.shell_search_no_results_hint), vibes)
    }
}

/** A short centered-left message (failed / no results) with an action below it. */
@Composable
private fun Message(title: String, hint: String?, action: @Composable () -> Unit) {
    val c = Shell.colors
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(16.dp, 28.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Shell.type.body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = c.ink)
        if (hint != null) Text(hint, style = Shell.type.bodySmall, color = c.ink2)
        Spacer(Modifier.height(6.dp))
        action()
    }
}

/** Six placeholder rows pulsing while the first results load (held at 0.75 under reduced motion). */
@Composable
private fun SkeletonRows() {
    val c = Shell.colors
    val pulse = if (Shell.reducedMotion) null else rememberInfiniteTransition()
    val alpha by if (pulse == null) remember { mutableFloatStateOf(0.75f) } else pulse.animateFloat(0.5f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse))
    val label = stringResource(Res.string.shell_search_loading)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = label }.graphicsLayer { this.alpha = alpha }.padding(top = 8.dp)) {
        repeat(6) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(c.surface2))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.55f).height(12.dp).clip(RoundedCornerShape(3.dp)).background(c.surface2))
                    Box(Modifier.fillMaxWidth(0.35f).height(10.dp).clip(RoundedCornerShape(3.dp)).background(c.surface2))
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, start: Dp = 16.dp) {
    Text(text, style = Shell.type.label.copy(fontSize = Shell.type.body.fontSize * 1.15f, fontWeight = FontWeight.Bold), color = Shell.colors.ink, modifier = Modifier.padding(start, 22.dp, 16.dp, 10.dp))
}

@Composable
private fun sectionTitle(summary: SearchSummary): String = when (summary.title.lowercase()) {
    "songs" -> stringResource(Res.string.shell_songs)
    "artists" -> stringResource(Res.string.shell_artists)
    "albums" -> stringResource(Res.string.shell_albums)
    "playlists" -> stringResource(Res.string.shell_playlists)
    "videos" -> stringResource(Res.string.shell_videos)
    "podcasts" -> stringResource(Res.string.shell_sp_podcasts)
    "episodes" -> stringResource(Res.string.shell_sp_episodes)
    else -> summary.title
}

@Composable
private fun BrowseTile(name: String, tint: Color, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.height(96.dp).clip(RoundedCornerShape(8.dp)).background(tint).shellPressable(onClick).padding(12.dp)) {
        Text(name, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = Color.White)
        Box(Modifier.align(Alignment.BottomEnd).offset(20.dp, 14.dp).rotate(25f).size(62.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x590B0B0C)))
    }
}

@Composable
private fun TopResultCard(item: YTItem, slot: SearchSlot, wide: Boolean, modifier: Modifier = Modifier) {
    val c = Shell.colors
    val (hover, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.surface3 else c.surface2, ShellMotion.emphasized())
    val isSong = item is SongItem
    val liked = isSong && SongLikeState.isLiked(item.id)
    Box(
        modifier.padding(start = 16.dp).then(if (wide) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(end = 16.dp))
            .clip(RoundedCornerShape(8.dp)).background(bg).hoverable(hover)
            .shellPressable({ playResult(slot, item) }, onLongClick = { slot.onItemLongClick(item) }, onRightClick = { slot.onItemLongClick(item) })
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ShellArt(item.displayThumbnailUrl, Modifier.size(92.dp), shape = if (item is ArtistItem) CircleShape else ShellShapes.Art)
            // Songs keep clear of the play button in the corner.
            Column(Modifier.padding(end = if (isSong) 64.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.title,
                    style = Shell.type.title.copy(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
                    color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(metaOf(item), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (liked) Text(stringResource(Res.string.shell_search_liked_song), style = Shell.type.bodySmall, color = c.accent, maxLines = 1)
            }
        }
        // Touch has no hover, so a song's play button is always there (H-Search).
        if (isSong) HoverPlayButton(true, 52.dp, { playResult(slot, item) }, Modifier.align(Alignment.BottomEnd))
        if (ShellPlatform.desktop) {
            HoverMoreButton(hovered, stringResource(Res.string.shell_item_more, item.title), { slot.onItemLongClick(item) }, Modifier.align(Alignment.TopEnd))
        }
    }
}

/** "Start an Infinity Mix · From “rainy sunday jazz”": a mood phrase starts a mix seeded by it, in the top result's shape. */
@Composable
private fun MoodMixCard(phrase: String, wide: Boolean, modifier: Modifier = Modifier) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val (hover, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.surface3 else c.surface2, ShellMotion.emphasized())
    val mixTitle = stringResource(Res.string.shell_infinity_title)
    val label = stringResource(Res.string.shell_search_mood_mix)
    val seedFailed = rememberSeedFailed()
    val start = {
        val seed = InfinitySeed.phrase(phrase)
        ShellInfinity.playFrom(controller, seed, mixTitle, onNothing = { seedFailed(seed) })
    }
    Box(
        modifier.padding(start = 16.dp, end = 16.dp).then(if (wide) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxWidth()
            .clip(RoundedCornerShape(8.dp)).background(bg).hoverable(hover)
            .shellPressable(start, label = label)
            .padding(16.dp),
    ) {
        Row(Modifier.padding(end = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            InfinityCube(emptyList(), playing = false, modifier = Modifier.width(56.dp))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = Shell.type.title.copy(fontWeight = FontWeight.Bold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(Res.string.shell_search_mood_mix_body, phrase), style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        // Touch has no hover, so the play button is always there, as on the top result.
        HoverPlayButton(true, 52.dp, start, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ResultRow(item: YTItem, slot: SearchSlot, compact: Boolean = false, modifier: Modifier = Modifier) {
    val c = Shell.colors
    val playing = slot.isPlaying && slot.currentSongId == item.id
    val liked = item is SongItem && SongLikeState.isLiked(item.id)
    val (hover, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.surface2 else Color.Transparent, ShellMotion.emphasized())
    val artSize = if (compact) 44.dp else 48.dp
    Row(
        modifier.fillMaxWidth().padding(horizontal = if (compact) 0.dp else 8.dp).clip(RoundedCornerShape(6.dp)).background(bg).hoverable(hover)
            .shellPressable({ playResult(slot, item) }, onLongClick = { slot.onItemLongClick(item) }, onRightClick = { slot.onItemLongClick(item) })
            .padding(horizontal = 8.dp, vertical = if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            ShellArt(item.displayThumbnailUrl, Modifier.size(artSize), shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(4.dp))
            if (item is SongItem && hovered) {
                Box(Modifier.size(artSize).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Glyph(Glyphs.Play, Color.White, 20.dp)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = Shell.type.body, color = if (playing) c.accent else c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = if (compact) searchSubtitle(item).orEmpty() else metaOf(item)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Explicit and clean versions are separate results; the tag tells them apart.
                if (item is SongItem && item.isExplicit) {
                    ShellExplicitTag(stringResource(Res.string.shell_set_explicit_badge), stringResource(SharedRes.string.explicit))
                    Spacer(Modifier.width(6.dp))
                }
                Text(meta, style = Shell.type.bodySmall, color = if (hovered) c.ink else c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (playing) {
            Spacer(Modifier.width(12.dp))
            Equalizer(height = 12.dp)
        }
        if (liked) {
            Spacer(Modifier.width(12.dp))
            LikedBadge()
        }
        val seconds = (item as? SongItem)?.duration ?: (item as? EpisodeItem)?.duration
        if (seconds != null && seconds > 0 && ShellPlatform.desktop) {
            Spacer(Modifier.width(16.dp))
            Text(formatTime(seconds * 1000), style = Shell.type.bodySmall, color = c.ink2)
        }
        if (ShellPlatform.desktop) {
            Spacer(Modifier.width(8.dp))
            HoverMoreButton(hovered, stringResource(Res.string.shell_item_more, item.title), { slot.onItemLongClick(item) })
        }
    }
}

/** Mono "LIKED" tag: lime on lime 12%, because lime means yours. */
@Composable
private fun LikedBadge() {
    val c = Shell.colors
    Text(
        indexCase(stringResource(Res.string.shell_search_liked_badge), LocalLocale.current),
        style = Shell.type.index.copy(fontSize = 10.sp, letterSpacing = 0.04.em),
        color = c.accent,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.accent.copy(alpha = 0.12f)).padding(horizontal = 7.dp, vertical = 4.dp),
    )
}

@Composable
private fun CardRow(items: List<YTItem>, slot: SearchSlot, wide: Boolean) {
    val c = Shell.colors
    val desktop = ShellPlatform.desktop
    LazyRow(contentPadding = PaddingValues(horizontal = if (desktop) 6.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 14.dp)) {
        items(items, key = { it.id }) { item ->
            val size = if (wide) 160.dp else 132.dp
            val (hover, hovered) = rememberHover()
            Column(
                Modifier.hoverable(hover).cardHover(hovered).width(size)
                    .shellPressable({ playResult(slot, item) }, onLongClick = { slot.onItemLongClick(item) }, onRightClick = { slot.onItemLongClick(item) }),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box {
                    ShellArt(item.displayThumbnailUrl, Modifier.size(size), shape = if (item is ArtistItem) CircleShape else ShellShapes.Art)
                    if (item is SongItem) HoverPlayButton(hovered, 44.dp, { playResult(slot, item) }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
                }
                Text(item.title, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                kindOf(item)?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1) }
            }
        }
    }
}

/** "Kind · subtitle", either part optional. */
@Composable
private fun metaOf(item: YTItem): String {
    val kind = kindOf(item)
    val sub = searchSubtitle(item)?.takeIf { it.isNotBlank() }
    return if (kind != null && sub != null) stringResource(Res.string.shell_meta_pair, kind, sub) else kind ?: sub.orEmpty()
}

/** Home's subtitles, plus the host of a show and the show (or host) of an episode. */
private fun searchSubtitle(item: YTItem): String? = when (item) {
    is PodcastItem -> item.author
    is EpisodeItem -> listOfNotNull(item.author?.name, item.publishDateText).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }
    else -> subtitleOf(item)
}

/** Opens a result; a song is attributed to Search first, so its play records where it came from. */
private fun playResult(
    slot: SearchSlot,
    item: YTItem,
) {
    if (item is SongItem) TurtleBridge.attributePlay(PlayPlace.SEARCH, null, listOf(item))
    slot.onItemClick(item)
}

@Composable
private fun kindOf(item: YTItem): String? = when (item) {
    is ArtistItem -> stringResource(Res.string.shell_kind_artist)
    is AlbumItem -> stringResource(Res.string.shell_kind_album)
    is PlaylistItem -> stringResource(Res.string.shell_kind_playlist)
    is PodcastItem -> stringResource(Res.string.shell_sp_kind_podcast)
    is EpisodeItem -> stringResource(Res.string.shell_sp_kind_episode)
    is SongItem -> if (item.isPodcast) stringResource(Res.string.shell_sp_kind_episode) else stringResource(Res.string.shell_kind_song)
    else -> null
}

/** The unfiltered page Search last saw land, and whether it landed offline; it outlives the screen, like upstream's view model. */
private object SearchPageOrigin {
    var page: SearchSummaryPage? = null
        private set
    var offline = false
        private set

    fun landed(page: SearchSummaryPage, offline: Boolean) {
        this.page = page
        this.offline = offline
    }
}

/** The local stage's answer for [query], with the connection and [unreachable] it was asked under. */
private class LocalPage(val query: String, val connected: Boolean, val unreachable: Boolean, val page: SearchSummaryPage?)

/**
 * Turtle's local search stage as ShellSearch reaches it: the bridge in the app, a fake in headless UI tests.
 * `unreachable`: YouTube could not be reached, so only songs that play offline count. `typing`: an
 * as-you-type search, which may reuse the bridge's recent read of those songs.
 */
internal object ShellSearchLocal {
    val bridge: suspend (query: String, unreachable: Boolean, typing: Boolean) -> SearchSummaryPage? =
        { q, unreachable, typing -> TurtleBridge.searchLocal(q, offline = unreachable, fresh = !typing) }
    var search: suspend (query: String, unreachable: Boolean, typing: Boolean) -> SearchSummaryPage? = bridge
}
