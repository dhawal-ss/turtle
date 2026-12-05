package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.turtle.HomeSlot
import com.metrolist.shared.ui.navigation.NavigationBackHandler

/** Explore's sections that can open a See all page. */
internal enum class ExploreShelf { NEW_RELEASES, POPULAR, TOP_ALBUMS, COMMUNITY }

/** Popular picks the main page lists; the rest wait on See all. */
internal const val POPULAR_PREVIEW = 10

/**
 * Cards a row must hold before it offers See all. A phone shows about two cards and a wide window
 * about six, so with fewer than five a separate page adds nothing.
 */
internal const val SEE_ALL_MIN_CARDS = 5

/** Whether [shelf]'s header offers See all for a section of [count] items. */
internal fun seeAllOffered(shelf: ExploreShelf, count: Int): Boolean =
    if (shelf == ExploreShelf.POPULAR) count > POPULAR_PREVIEW else count >= SEE_ALL_MIN_CARDS

/** The popular picks the main page shows, in YouTube's order. */
internal fun popularPreview(songs: List<SongItem>): List<SongItem> = songs.take(POPULAR_PREVIEW)

/**
 * Every item of one Explore section, from the list Explore already loaded: a back arrow, the section's
 * [title] and [count], then the items. Popular picks stay unranked rows (with their source line);
 * albums and playlists wrap as a grid. Its scroll lives in [entry], so Back from a page opened here
 * finds it where it was. Back (the arrow, system Back, the mouse Back button) returns to Explore's
 * main page; composed after the overlay's own handler, this one takes Back first while [active].
 */
@Composable
internal fun ExploreSeeAllPage(
    shelf: ExploreShelf,
    items: List<YTItem>,
    title: String,
    count: String,
    wide: Boolean,
    home: HomeSlot,
    entry: ExploreEntry,
    labels: ExploreLabels,
    active: Boolean,
) {
    val c = Shell.colors
    NavigationBackHandler(enabled = active) { entry.closeSeeAll() }
    val popular = shelf == ExploreShelf.POPULAR
    val songs = remember(items) { items.filterIsInstance<SongItem>() }
    LazyVerticalGrid(
        columns = if (popular) GridCells.Fixed(if (wide) 2 else 1) else GridCells.Adaptive(if (wide) 180.dp else 150.dp),
        state = entry.seeAllGrid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (popular) 4.dp else 16.dp),
        // The same 8 dp inset as Explore's main list, so the title lines up with Explore's.
        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
    ) {
        item(key = "see_all_header", span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(bottom = 8.dp)) {
                GlyphButton(Glyphs.ArrowLeft, labels.back, entry::closeSeeAll, c.ink)
                Spacer(Modifier.height(8.dp))
                IndexLabel(labels.exploreIndex)
                Spacer(Modifier.height(6.dp))
                Text(title, style = Shell.type.display, color = c.ink, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(6.dp))
                Text(count, style = Shell.type.body, color = c.ink2)
                if (popular) {
                    Spacer(Modifier.height(4.dp))
                    Text(labels.popularSource, style = Shell.type.bodySmall, color = c.ink2)
                }
            }
        }
        items(items, key = { it.id }) { item ->
            if (popular && item is SongItem) {
                PopularPickRow(item, songs, home, labels)
            } else {
                ExploreCard(item, songs, home, Modifier.fillMaxWidth(), Modifier.fillMaxWidth().aspectRatio(1f))
            }
        }
    }
}
