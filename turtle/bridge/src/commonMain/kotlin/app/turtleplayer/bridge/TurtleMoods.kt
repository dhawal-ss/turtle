package app.turtleplayer.bridge

import app.turtleplayer.core.Clock
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One group of category tiles as YouTube Music groups them on its Moods & genres page, for example
 * its moods group and its genres group. [title] is YouTube's own heading, so it arrives in the
 * listener's content language; it is null when the page sends a group without one, and the UI then
 * draws the tiles with no heading rather than inventing a name for them.
 */
data class MoodGroup(
    val title: String?,
    val items: List<BrowseItem>,
)

/** YouTube Music's whole Moods & genres page: every group it sends, each unique by item. */
data class MoodsData(
    val groups: List<MoodGroup> = emptyList(),
) {
    val isEmpty: Boolean get() = groups.all { it.items.isEmpty() }

    /** Every tile on the page, in the order the page sends them; for counts and flat fallbacks. */
    val all: List<BrowseItem> get() = groups.flatMap { it.items }
}

/**
 * Where the Moods & genres load stands. As with Explore, [data] survives a later failure (stale beats
 * nothing) and [failed] only says the last attempt found nothing, so the page can offer Retry.
 */
data class MoodsState(
    val data: MoodsData? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loadedAtMs: Long? = null,
)

/**
 * Reads YouTube Music's Moods & genres page into groups. Pure.
 *
 * The page is a set of grids of category tiles rather than the shelves Home sends, so this does not
 * reuse upstream's `isMoodAndGenresSection` (which requires a shelf linking to
 * `FEmusic_moods_and_genres` and would match nothing on the page itself). Any section carrying
 * [BrowseItem]s is a group. That keeps the mapping tolerant of what the page actually returns: one
 * untitled grid becomes one untitled group, titled grids become titled ones, and both render.
 */
object MoodsMapping {
    const val MOODS = "FEmusic_moods_and_genres"

    /** The page's sections as groups, dropping repeats across the whole page and empty groups. */
    fun from(sections: List<HomeSection>): MoodsData {
        val seen = mutableSetOf<Pair<String, String?>>()
        val groups = sections.mapNotNull { section ->
            val items = section.items.filterIsInstance<BrowseItem>().filter { seen.add(it.id to it.params) }
            if (items.isEmpty()) null else MoodGroup(title = section.title.takeIf { it.isNotBlank() }, items = items)
        }
        return MoodsData(groups)
    }
}

/**
 * Loads YouTube Music's Moods & genres page for Shell's Explore, independently of [TurtleExplore].
 *
 * It is deliberately its own loader rather than a third request inside Explore's: a failure here must
 * not mark the whole Explore page failed, this page can be asked for on its own, and Explore's own
 * request counts stay as they are. Explore's page carries only the handful of tiles YouTube puts on
 * it, while this page carries every category it offers.
 *
 * One load at a time: a load asked for while one runs joins it. The result is kept for the process and
 * reloaded when older than [maxAgeMs], after a failure or an empty answer, or when forced (Retry).
 * Never throws to the caller: failures are logged and leave [MoodsState.failed] set.
 */
class TurtleMoods(
    private val fetch: suspend () -> List<HomeSection>,
    private val filter: (List<HomeSection>) -> List<HomeSection> = { it },
    /**
     * What the kept page depends on besides time: YouTube sends the group headings and the set of
     * categories for a content language, a country and a sign-in state, so a kept page is stale the
     * moment any of those changes, however recently it was fetched.
     */
    private val context: () -> String = { "" },
    private val clock: Clock = Clock.System,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t -> TurtleLog.error("moods: load failed", t) },
    ),
    private val maxAgeMs: Long = MAX_AGE_MS,
) {
    private val mutable = MutableStateFlow(MoodsState())
    val state: StateFlow<MoodsState> = mutable.asStateFlow()

    private val lock = Mutex()
    private var inFlight: Deferred<MoodsState>? = null

    /** The last page fetched, unfiltered, so a later open applies blocks made since. */
    private var raw: List<HomeSection>? = null

    /** The [context] the kept page was fetched for; a different one makes it stale. */
    private var loadedContext: String? = null

    /** Starts a load in the background unless the kept result is fresh. */
    fun load(force: Boolean = false) {
        scope.launch { refresh(force) }
    }

    /** As [load], waiting for the result. Joins a load already running. */
    suspend fun refresh(force: Boolean = false): MoodsState {
        val running = lock.withLock {
            inFlight?.takeIf { it.isActive }?.let { return@withLock it }
            if (!force && isFresh()) {
                refilter()
                return@withLock null
            }
            mutable.update { it.copy(loading = true) }
            scope.async { fetchAndPublish() }.also { inFlight = it }
        }
        return running?.await() ?: mutable.value
    }

    private fun isFresh(): Boolean {
        val s = mutable.value
        val at = s.loadedAtMs ?: return false
        if (loadedContext != currentContext()) return false
        return s.data != null && !s.failed && clock.nowMs() - at < maxAgeMs
    }

    /** [context], never throwing: an unreadable context only costs the page its freshness. */
    private fun currentContext(): String =
        try {
            context()
        } catch (e: Exception) {
            TurtleLog.error("moods: could not read the content region", e)
            ""
        }

    /** Applies the block lists again to the kept page (cheap; no network). */
    private fun refilter() {
        val sections = raw ?: return
        val data = mapped(sections) ?: return
        if (!data.isEmpty) mutable.update { it.copy(data = data) }
    }

    private suspend fun fetchAndPublish(): MoodsState {
        try {
            val sections = fetch()
            val data = mapped(sections) ?: MoodsData()
            if (data.isEmpty) {
                TurtleLog.error("moods: YouTube Music returned no categories (${sections.size} sections)")
                mutable.update { it.copy(loading = false, failed = true) }
            } else {
                raw = sections
                loadedContext = currentContext()
                TurtleLog.info("moods: ${data.groups.size} groups, ${data.all.size} categories for \"${loadedContext}\"")
                mutable.value = MoodsState(data = data, loading = false, failed = false, loadedAtMs = clock.nowMs())
            }
        } catch (e: CancellationException) {
            mutable.update { it.copy(loading = false) }
            throw e
        } catch (e: Exception) {
            TurtleLog.error("moods: could not load YouTube Music's Moods & genres page", e)
            mutable.update { it.copy(loading = false, failed = true) }
        }
        return mutable.value
    }

    private fun mapped(sections: List<HomeSection>): MoodsData? =
        try {
            MoodsMapping.from(safeFilter(sections))
        } catch (e: Exception) {
            TurtleLog.error("moods: could not read the Moods & genres page", e)
            null
        }

    private fun safeFilter(sections: List<HomeSection>): List<HomeSection> =
        try {
            filter(sections)
        } catch (e: Exception) {
            TurtleLog.error("moods: block lists unavailable; showing categories unfiltered", e)
            sections
        }

    companion object {
        /** The set of categories YouTube offers changes slowly; a day keeps it current. */
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

        /**
         * The app's Moods & genres. `getBrowsePageData` (not `getHomePageData`) is what carries the
         * sign-in this browse id needs, and `loadAllPages = false` keeps it to the one request the
         * grid needs instead of paging every category's shelf.
         */
        val shared: TurtleMoods by lazy {
            TurtleMoods(
                fetch = {
                    GlobalYouTubeRepository.instance
                        .getBrowsePageData(browseId = MoodsMapping.MOODS, loadAllPages = false)
                        .sections
                },
                filter = { BlockedContent.filterSections(it) },
                // The headings and the categories themselves come from YouTube in the content language
                // and for the country the app asked for, and signing in changes what it offers, so the
                // kept page belongs to that combination and to no other.
                context = {
                    val signedIn = GlobalYouTube.innerTube.cookie != null
                    "${Settings.shared.contentLanguage}|${Settings.shared.contentCountry}|$signedIn"
                },
            )
        }
    }
}
