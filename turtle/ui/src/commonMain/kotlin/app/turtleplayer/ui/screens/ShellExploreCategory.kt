package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.SectionHeader
import app.turtleplayer.ui.components.TvReturn
import app.turtleplayer.ui.components.tvReturnFocus

import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.turtle.HomeSlot
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import com.metrolist.shared.viewmodels.BrowseViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

/**
 * One category (a genre, a mood, the charts) opened over Explore on a TV. It holds the page's scroll
 * and its loader, so Back from a playlist opened here finds the page as it was, without loading again.
 */
internal class ExploreCategory(val item: BrowseItem) {
    val list = LazyListState()

    /** Each section row's own scroll, by its place on the page. */
    val rows = mutableMapOf<Int, LazyListState>()

    /** The card a TV gives focus to: the first one when the page first shows, then whichever opened a page, on Back. */
    val back = TvReturn().apply { id = FIRST_CARD }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Upstream's own loader for a browse page, paging included; it starts loading when first read. */
    val model by lazy { BrowseViewModel(item.id, item.params, item.title, scope) }

    fun close() = scope.cancel()
}

/**
 * A category's page on a TV, drawn by Shell: its title, then YouTube Music's sections as rows of
 * cards. Upstream's own page for this has no focus mark and no way in for a remote, so on a TV a
 * genre tile opens this instead. A card opens through Home's opener (an album, a playlist: Shell's
 * pages) or plays; a category inside a category opens the same page again, and Back steps out.
 */
@Composable
internal fun ExploreCategoryPage(category: ExploreCategory, home: HomeSlot, entry: ExploreEntry, labels: ExploreLabels, active: Boolean) {
    val c = Shell.colors
    NavigationBackHandler(enabled = active) { entry.closeCategory() }
    val model = category.model
    val page = model.page
    val sections = remember(page) { page.sections.filter { it.items.isNotEmpty() } }
    // The next page of sections is asked for as the list nears its end.
    val nearEnd by remember(category) {
        derivedStateOf {
            val info = category.list.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(nearEnd, page) { if (nearEnd && model.hasMore) model.loadMore() }
    // A card that is not on screen when the page comes back cannot take focus; its claim is dropped.
    // The first card's claim waits for the page to load.
    val loaded = sections.isNotEmpty()
    LaunchedEffect(category, loaded) {
        if (!loaded) return@LaunchedEffect
        delay(TV_RETURN_CLAIM_MS)
        category.back.id = null
    }
    val open: (YTItem) -> Unit = {
        // Another page (an album, a playlist) comes back to its card by the page's own memory (TvPage).
        if (it is BrowseItem) entry.openCategory(it, from = it.id) else home.onItemClick(it)
    }
    LazyColumn(state = category.list, contentPadding = PaddingValues(top = 28.dp, bottom = 32.dp), modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        item(key = "header") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                IndexLabel(labels.exploreIndex)
                Spacer(Modifier.height(6.dp))
                Text(page.title?.takeIf { it.isNotBlank() } ?: category.item.title, style = Shell.type.display, color = c.ink, modifier = Modifier.semantics { heading() })
            }
        }
        when {
            sections.isNotEmpty() -> itemsIndexed(sections, key = { i, _ -> "section_$i" }) { i, section ->
                CategoryRow(section, first = i == 0, category.rows.getOrPut(i) { LazyListState() }, category.back, home, open)
            }
            model.loadFailed -> item(key = "failed") { ExploreFailed(labels.failed, labels.retry) { model.load() } }
            else -> item(key = "loading") { Text(labels.loading, style = Shell.type.body, color = c.ink2, modifier = Modifier.padding(start = 16.dp, top = 28.dp)) }
        }
        if (model.isLoadingMore) item(key = "more") { Text(labels.loading, style = Shell.type.body, color = c.ink2, modifier = Modifier.padding(start = 16.dp, top = 20.dp)) }
    }
}

/** One of a category's sections: YouTube's heading, then its items as a row. A card takes focus when [back] names it. */
@Composable
private fun CategoryRow(section: HomeSection, first: Boolean, row: LazyListState, back: TvReturn, home: HomeSlot, open: (YTItem) -> Unit) {
    val songs = remember(section) { section.items.filterIsInstance<SongItem>() }
    // YouTube can repeat an item within a section; keyed cards need each id once.
    val items = remember(section) { section.items.distinctBy { it.id } }
    Spacer(Modifier.height(28.dp))
    if (section.hasTitle && section.title.isNotBlank()) {
        SectionHeader(section.title)
        Spacer(Modifier.height(10.dp))
    }
    LazyRow(state = row, contentPadding = PaddingValues(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        itemsIndexed(items, key = { _, item -> item.id }) { i, item ->
            val claim = if (first && i == 0 && back.id == FIRST_CARD) FIRST_CARD else item.id
            ExploreCard(item, songs, home, Modifier.width(168.dp), Modifier.size(168.dp), open, Modifier.tvReturnFocus(back, claim))
        }
    }
}

/** How long a page that just came back keeps a claim on focus for the control that left it. */
internal const val TV_RETURN_CLAIM_MS = 1500L

/** [ExploreCategory.back]'s claim for the page's first card, whatever it turns out to be. */
private const val FIRST_CARD = "\u0000first"
