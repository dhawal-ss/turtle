package app.turtleplayer.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.core.TextNormalizer
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_search_from_library
import app.turtleplayer.ui.generated.resources.shell_search_retry
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import org.jetbrains.compose.resources.stringResource

/*
 * What Search knows about its own page: why it is empty, which rows may not move right now, and
 * which filter the rows on screen answer. ShellSearch draws it.
 */

/** Why a submitted search shows what it shows. */
internal enum class SearchOutcome {
    RESULTS,
    SEARCHING,

    /** No connection, and nothing on the device matches. */
    OFFLINE,

    /** Connected, but YouTube Music did not answer. */
    NO_ANSWER,

    /** Searched without a connection that is back now, so YouTube Music was never asked. */
    ASKED_OFFLINE,

    /** Something matched, and the listener's own blocks took all of it out. */
    HIDDEN,

    /** Nothing under the picked filter. */
    NO_MATCH_IN_FILTER,
    NO_MATCH,
}

internal fun searchOutcome(
    hasResults: Boolean,
    searching: Boolean,
    localPending: Boolean,
    connected: Boolean,
    failed: Boolean,
    landedOffline: Boolean,
    hidden: Boolean,
    filtered: Boolean,
): SearchOutcome =
    when {
        hasResults -> SearchOutcome.RESULTS
        searching -> SearchOutcome.SEARCHING
        // The device's own songs are still being looked through: too early to say nothing matches.
        localPending -> SearchOutcome.SEARCHING
        !connected -> SearchOutcome.OFFLINE
        failed -> SearchOutcome.NO_ANSWER
        landedOffline -> SearchOutcome.ASKED_OFFLINE
        hidden -> SearchOutcome.HIDDEN
        filtered -> SearchOutcome.NO_MATCH_IN_FILTER
        else -> SearchOutcome.NO_MATCH
    }

/**
 * The suggested item whose name is what was typed, if any: an artist first, then an album or playlist,
 * then a song. Case, accents and spacing do not count; a typo or a partial name is not an exact match.
 */
internal fun exactMatch(query: String, items: List<YTItem>): YTItem? {
    val q = TextNormalizer.normalize(query).folded
    if (q.isEmpty()) return null
    return items.filter { TextNormalizer.normalize(it.title).folded == q }.minByOrNull {
        when (it) {
            is ArtistItem -> 0
            is AlbumItem, is PlaylistItem -> 1
            is SongItem -> 2
            else -> 3
        }
    }
}

/** The rows under the field while typing, for one [query] and connection. */
internal class TypingRows(
    val query: String,
    val connected: Boolean,
    val history: List<String>,
    val library: List<YTItem>,
    val exact: YTItem?,
    val queries: List<String>,
    val items: List<YTItem>,
)

/**
 * Whether the listener is on a result right now, by finger, mouse button or keyboard. Results that
 * land meanwhile must not move or replace what is under them. The field and the filter chips are part
 * of the same list but are not results, so focus there holds nothing.
 */
internal class ResultGrip {
    private var pressed by mutableStateOf(false)
    private var listFocused by mutableStateOf(false)
    private var chromeFocused by mutableStateOf(false)

    val held: Boolean get() = pressed || (listFocused && !chromeFocused)

    fun list(modifier: Modifier): Modifier =
        modifier.onFocusChanged { listFocused = it.hasFocus }.pointerInput(this) {
            awaitPointerEventScope {
                while (true) pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        }

    /** On the field and the chips. */
    fun chrome(modifier: Modifier = Modifier): Modifier = modifier.onFocusChanged { chromeFocused = it.hasFocus }
}

/** Plain memory across compositions; nothing redraws because of it. */
internal class SearchMemory {
    var typing: TypingRows? = null

    /** The local stage's page as last drawn, with the results it was drawn for. */
    var localKey: String? = null
    var local: List<SearchSummary>? = null

    /** The mood phrase as last drawn: its card sits above the results, so a late one waits like they do. */
    var phrase: String? = null

    /** The filter the rows in upstream's state answer. */
    var landedFilter: SearchFilter? = null

    private var filteredPage: Any? = null
    var filteredOffline = false
        private set

    fun filteredLanded(page: Any?, connected: Boolean, first: Boolean) {
        if (page === filteredPage) return
        filteredPage = page
        // A page that was there before this screen: it is not known, and online is the quiet guess.
        filteredOffline = page != null && !first && !connected
    }
}

/**
 * [local] as it stands, then what [online] adds to it: YouTube's answer while a local row is held.
 * YouTube's top result joins a section of its kind, as the page has one top already.
 */
internal fun keepLocalAbove(local: List<SearchSummary>, online: List<SearchSummary>): List<SearchSummary> {
    val shown = local.flatMap { it.items }.mapTo(HashSet()) { it.id }
    val top = online.firstOrNull { it.isTopResult }?.items?.firstOrNull()?.takeIf { it.id !in shown }
    val rest = online.filterNot { it.isTopResult }.map { s -> s.copy(items = s.items.filter { it.id !in shown && it.id != top?.id }) }
    val home = if (top == null) -1 else rest.indexOfFirst { s -> s.items.isNotEmpty() && s.items.all { it::class == top::class } }
    val added =
        when {
            top == null -> rest
            home >= 0 -> listOf(rest[home].copy(items = listOf(top) + rest[home].items)) + rest.filterIndexed { i, _ -> i != home }
            else -> listOf(SearchSummary(kindTitle(top), listOf(top))) + rest
        }
    return local + added.filter { it.items.isNotEmpty() }
}

/** The English section titles ShellSearch localizes. */
private fun kindTitle(item: YTItem): String =
    when (item) {
        is ArtistItem -> "artists"
        is AlbumItem -> "albums"
        is PlaylistItem -> "playlists"
        is SongItem -> "songs"
        else -> ""
    }

/**
 * One line above the results: where they come from and what is still missing, with a retry at its end.
 * It keeps one height whatever it says, so its words can change without moving the rows below.
 */
@Composable
internal fun SearchStatusLine(fromLibrary: Boolean, status: String?, onRetry: (() -> Unit)?) {
    val c = Shell.colors
    Row(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().heightIn(min = if (ShellPlatform.desktop) 36.dp else 48.dp)
            .padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fromLibrary) {
            Text(stringResource(Res.string.shell_search_from_library), style = Shell.type.bodySmall, color = c.ink, maxLines = 1)
            if (status != null) Spacer(Modifier.width(12.dp))
        }
        Text(status.orEmpty(), style = Shell.type.bodySmall, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onRetry != null) {
            Spacer(Modifier.width(12.dp))
            ShellChip(stringResource(Res.string.shell_search_retry), null, onRetry)
        }
    }
}
