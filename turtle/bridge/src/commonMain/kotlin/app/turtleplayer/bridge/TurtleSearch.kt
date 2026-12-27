package app.turtleplayer.bridge

import app.turtleplayer.core.TextNormalizer
import app.turtleplayer.events.PlayEventStore
import app.turtleplayer.search.AlbumResult
import app.turtleplayer.search.AlignMode
import app.turtleplayer.search.EditDistance
import app.turtleplayer.search.TypoTolerance
import app.turtleplayer.search.ArtistResult
import app.turtleplayer.search.HistoryAffinityProvider
import app.turtleplayer.search.Intent
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.OnlineAlbum
import app.turtleplayer.search.OnlineArtist
import app.turtleplayer.search.OnlineResults
import app.turtleplayer.search.OnlineSearchProvider
import app.turtleplayer.search.OnlineTrack
import app.turtleplayer.search.ParsedQuery
import app.turtleplayer.search.ResultItem
import app.turtleplayer.search.SearchConfig
import app.turtleplayer.search.SearchEngine
import app.turtleplayer.search.TrackResult
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.model.isVideoSong
import com.metrolist.shared.settings.BlockedContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The last online search whose every result the listener's own blocks took out, so Search can say that
 * instead of "no results": the page upstream gets back is empty either way.
 */
object SearchBlocks {
    private val query = MutableStateFlow<String?>(null)
    val emptied: StateFlow<String?> = query.asStateFlow()

    internal fun landed(query: String, emptied: Boolean) {
        this.query.value = query.takeIf { emptied }
    }
}

/**
 * Re-ranks upstream's search summary with our engine: YouTube's results plus the user's library,
 * typo-tolerant, deduplicated across uploads, personally ranked, with an intent-aware top result.
 *
 * It reuses the page upstream already fetched (no extra network) and keeps upstream's section
 * shape, whose English category titles the UI already localizes, so no new strings are needed.
 * Sections our engine does not rank (videos, playlists, podcasts) pass through unchanged.
 */
class TurtleSearch(
    private val library: LocalLibrary,
    private val events: PlayEventStore,
    private val cache: SongCache,
    /**
     * Upstream's content blocks: hidden songs, blocked artists, its own local dislikes and, with "hide
     * explicit" on, explicit songs. Every other surface Turtle fills runs them (Home rows, Explore,
     * radio, the player sheets); search did not, so a listener's own setting did nothing there and
     * blocked songs came back on the first paint of every search. Injected so a test can drive it.
     */
    private val blocked: (List<YTItem>) -> List<YTItem> = { BlockedContent.filterItems(it) },
) {
    private val affinity by lazy { HistoryAffinityProvider(events) }

    /** How taste reads history changed (repair or reset): rebuild history affinity on the next search. */
    suspend fun historyChanged() = affinity.invalidate()

    /** [playable], when given (offline), limits the ranked songs to those ids; see [local]. */
    suspend fun rerank(query: String, page: SearchSummaryPage, playable: Set<String>? = null, typing: Boolean = false): SearchSummaryPage? {
        // Blocked items are dropped before the engine sees them, so none can be ranked or become the
        // top result, and again on the way out, which is what catches the songs the local stage takes
        // from the library index and the song cache rather than from this page.
        val visible = withoutBlocked(page)
        if (page.summaries.any { it.items.isNotEmpty() }) SearchBlocks.landed(query, emptied = visible.summaries.isEmpty())
        val items = visible.summaries.flatMap { it.items }
        val songs = items.filterIsInstance<SongItem>().distinctBy { it.id }
        val artists = items.filterIsInstance<ArtistItem>().distinctBy { it.id }
        val albums = items.filterIsInstance<AlbumItem>().distinctBy { it.id }
        cache.putAll(songs)
        val online = OnlineResults(
            tracks = songs.map { OnlineTrack(it.toTrackMeta(), official = it.isOfficialUpload) },
            artists = artists.map { OnlineArtist(it.title, browseId = it.id) },
            albums = albums.map { OnlineAlbum(it.title, it.artists.firstOrNull()?.name.orEmpty(), browseId = it.id, year = it.year?.toIntOrNull()) },
        )
        var localBlocked = false
        val engine = SearchEngine(
            library = library,
            online = if (page.summaries.isEmpty()) OnlineSearchProvider.None else PageResults(online),
            affinity = if (typing) app.turtleplayer.search.AffinityProvider.None else affinity,
            config = PAGE_CONFIG,
            eligible = playable?.let { ids -> { track -> track.meta.youtubeId in ids } },
            allowedIds = { ids ->
                val candidates = cache.lookup(ids)
                val allowed = safeBlocked(candidates)
                if (allowed.size < candidates.size) localBlocked = true
                allowed.mapNotNullTo(HashSet()) {
                    it.id.takeIf { id -> playable == null || id in playable }
                }
            },
        )
        val results = withTimeoutOrNull(RERANK_TIMEOUT_MS) { engine.search(query).first { it.isFinal } } ?: return null

        val songById = songs.associateBy { it.id }
        val artistById = artists.associateBy { it.id }
        val albumById = albums.associateBy { it.id }
        suspend fun songOf(r: TrackResult): SongItem? =
            r.track.youtubeId?.takeIf { playable == null || it in playable }?.let { songById[it] ?: cache.get(it) }
        fun artistOf(r: ArtistResult): ArtistItem? = r.browseId?.let(artistById::get)
        fun albumOf(r: AlbumResult): AlbumItem? = r.browseId?.let(albumById::get)
        suspend fun itemOf(r: ResultItem?): YTItem? = when (r) {
            is TrackResult -> songOf(r)
            is ArtistResult -> artistOf(r)
            is AlbumResult -> albumOf(r)
            else -> null // a generated mix has no upstream item; keep upstream's top result
        }

        // Offline, the engine's top song may not play; the best one that does takes its place.
        val ourTop = itemOf(results.top) ?: if (playable != null) results.songs.firstNotNullOfOrNull { songOf(it) } else null
        val upstreamTop = visible.summaries.firstOrNull { it.isTopResult }?.items?.firstOrNull()
        // Title collisions: upstream's top is something our engine cannot rank (a playlist) whose title is
        // what was typed, typos allowed ("lofi lof" for the playlist "Lofi Loft"). It stays on top: our
        // pick there would be a same-name artist or another song, which is not what was asked for.
        val top = if (upstreamTop != null && !isRanked(upstreamTop) && titleIsQuery(query, upstreamTop.title)) upstreamTop else ourTop ?: upstreamTop
        // Our engine lists its top in no section; when it lost the top spot, it leads its own section instead.
        val demoted = ourTop?.takeIf { it !== top }
        val rankedSongs = (listOfNotNull(demoted as? SongItem) + results.songs.mapNotNull { songOf(it) }).filter { it.id != top?.id }.distinctBy { it.id }
        val rankedArtists = (listOfNotNull(demoted as? ArtistItem) + results.artists.mapNotNull(::artistOf)).filter { it.id != top?.id }.distinctBy { it.id }
        val rankedAlbums = (listOfNotNull(demoted as? AlbumItem) + results.albums.mapNotNull(::albumOf)).filter { it.id != top?.id }.distinctBy { it.id }
        // Nothing ranked (an emoji, or text our matching cannot read): keep upstream's page rather than drop
        // its sections — but only when the block lists took nothing, because returning null here means
        // upstream draws its own unfiltered page, which would put the blocked items straight back on
        // screen. `withoutBlocked` returns the page itself when it filtered nothing, so this compares by
        // identity.
        if (ourTop == null && rankedSongs.isEmpty() && rankedArtists.isEmpty() && rankedAlbums.isEmpty()) {
            return if (visible === page && !localBlocked) null else visible
        }

        val summaries = buildList {
            if (top != null) add(SearchSummary("", listOf(top), isTopResult = true))
            if (rankedSongs.isNotEmpty()) add(SearchSummary(SONGS, rankedSongs))
            if (rankedArtists.isNotEmpty()) add(SearchSummary(ARTISTS, rankedArtists))
            if (rankedAlbums.isNotEmpty()) add(SearchSummary(ALBUMS, rankedAlbums))
            visible.summaries.filterNot { it.isTopResult || replacedByOurs(it) }.forEach(::add)
        }
        val topFrom = if (top === upstreamTop && top !== ourTop) "upstream" else results.top?.kind ?: "upstream"
        TurtleLog.info("search: ${rankedSongs.size} songs, ${rankedArtists.size} artists, top=$topFrom")
        return withoutBlocked(visible.copy(summaries = summaries))
    }

    /** [page] without what the listener blocked; a section left empty by it is dropped, not shown bare. */
    private fun withoutBlocked(page: SearchSummaryPage): SearchSummaryPage {
        val summaries = page.summaries.mapNotNull { summary ->
            val items = safeBlocked(summary.items)
            if (items.isEmpty()) null else summary.copy(items = items)
        }
        return if (summaries == page.summaries) page else page.copy(summaries = summaries)
    }

    /** The block lists failing leaves the results as they are, as everywhere else Turtle applies them. */
    private fun safeBlocked(items: List<YTItem>): List<YTItem> =
        try {
            blocked(items)
        } catch (e: Exception) {
            TurtleLog.error("search: block lists unavailable; showing results unfiltered", e)
            items
        }

    /**
     * The local stage: the listener's own library for [query] before (or without) the network, as a
     * page of a top result and Songs. Artists and albums come only from the network page, which
     * replaces this one when it lands. Offline, [playable] keeps only the songs that can play there.
     * Null when nothing matches (or nothing playable does), so upstream's offline page shows instead.
     */
    suspend fun local(query: String, playable: Set<String>? = null, typing: Boolean = false): SearchSummaryPage? =
        rerank(query, SearchSummaryPage(emptyList()), playable, typing)

    /**
     * [query], trimmed, when our engine reads it as a mood phrase ("rainy sunday jazz"), so search can
     * offer an Infinity Mix from it; null otherwise. The parse uses the library's names, so a library
     * artist called "Chill" stays an artist. No network call.
     */
    suspend fun moodPhrase(query: String): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        // A submitted query: whole words, so no last word matches a name as a prefix.
        val parsed = SearchEngine(library = library).parse("$q ")
        return q.takeIf { parsed.intent == Intent.MOOD && parsed.mood != null }
    }

    /** Songs, artists and albums: what our engine ranks. Anything else (playlists, podcasts) passes through. */
    private fun isRanked(item: YTItem): Boolean = item is SongItem || item is ArtistItem || item is AlbumItem

    /**
     * An upstream section our Songs, Artists and Albums stand in for. YouTube titles its shelves in the
     * content language ("Canciones", "Artistas"), so beyond the English titles a section counts by what
     * it holds: only songs, artists and albums. Videos (video-typed songs) and podcasts are not ranked
     * as such, so their shelves stay, as does an English "Videos" shelf whatever its items say.
     */
    private fun replacedByOurs(s: SearchSummary): Boolean =
        s.title in OURS ||
            (
                !s.title.equals(VIDEOS, ignoreCase = true) && s.items.isNotEmpty() &&
                    s.items.all { it is ArtistItem || it is AlbumItem || (it is SongItem && !it.isVideoSong && !it.isPodcast) }
            )

    /** [title] reads as [query]: equal once normalized, or within the typos a query of that length may have. */
    private fun titleIsQuery(
        query: String,
        title: String,
    ): Boolean {
        val q = TextNormalizer.normalize(query).folded
        val t = TextNormalizer.normalize(title).folded
        if (q.isEmpty() || t.isEmpty()) return false
        return q == t || EditDistance.distance(q, t, AlignMode.WHOLE) <= TypoTolerance.maxTypos(q.length)
    }

    /** The page upstream already fetched, served to our engine as its online stage. */
    private class PageResults(private val results: OnlineResults) : OnlineSearchProvider {
        override suspend fun search(query: ParsedQuery, limit: Int) = results
        override suspend fun suggestions(prefix: String) = emptyList<String>()
    }

    private companion object {
        // Structural tags for our own sections, which the search UIs map to localized labels; never
        // matched against YouTube's own titles beyond English ones (see replacedByOurs).
        const val SONGS = "Songs"
        const val ARTISTS = "Artists"
        const val ALBUMS = "Albums"
        const val VIDEOS = "Videos"
        val OURS = setOf(SONGS, ARTISTS, ALBUMS)
        const val RERANK_TIMEOUT_MS = 800L

        // The online stage reads the page upstream already fetched, so even one character costs no request.
        val PAGE_CONFIG = SearchConfig(minOnlineChars = 1, preferSavedUpload = true)
    }
}
