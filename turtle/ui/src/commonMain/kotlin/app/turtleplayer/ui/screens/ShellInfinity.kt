package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.InfinityCategories
import app.turtleplayer.bridge.InfinityCategory
import app.turtleplayer.bridge.InfinityGenres
import app.turtleplayer.bridge.InfinitySeed
import app.turtleplayer.bridge.InfinityWhy
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.InfinityCube
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.tvStartFocus
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_inf_cancel
import app.turtleplayer.ui.generated.resources.shell_inf_none_picked_new
import app.turtleplayer.ui.generated.resources.shell_inf_opening
import app.turtleplayer.ui.generated.resources.shell_inf_problem_pick
import app.turtleplayer.ui.generated.resources.shell_inf_problem_refused
import app.turtleplayer.ui.generated.resources.shell_inf_problem_songs
import app.turtleplayer.ui.generated.resources.shell_inf_steer_added
import app.turtleplayer.ui.generated.resources.shell_inf_steer_kept
import app.turtleplayer.ui.generated.resources.shell_inf_try_again
import app.turtleplayer.ui.generated.resources.shell_inf_seed_drop
import app.turtleplayer.ui.generated.resources.shell_inf_seed_failed
import app.turtleplayer.ui.generated.resources.shell_inf_seed_from
import app.turtleplayer.ui.generated.resources.shell_inf_why_seed
import app.turtleplayer.ui.generated.resources.shell_inf_why_seed_start
import app.turtleplayer.ui.generated.resources.shell_inf_your_picks
import app.turtleplayer.ui.generated.resources.shell_inf_thumb_up
import app.turtleplayer.ui.generated.resources.shell_inf_thumb_down
import app.turtleplayer.ui.generated.resources.shell_inf_fresh
import app.turtleplayer.ui.generated.resources.shell_inf_fresh_confirm
import app.turtleplayer.ui.generated.resources.shell_inf_fresh_body
import app.turtleplayer.ui.generated.resources.shell_add_to_playlist
import app.turtleplayer.ui.generated.resources.shell_infinity_title
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.isRecommendationGeneratedQueueSource
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.turtleplayer.ui.generated.resources.shell_inf_sheet_title
import app.turtleplayer.ui.generated.resources.shell_inf_sheet_body
import app.turtleplayer.ui.generated.resources.shell_inf_genres
import app.turtleplayer.ui.generated.resources.shell_inf_moods
import app.turtleplayer.ui.generated.resources.shell_inf_start
import app.turtleplayer.ui.generated.resources.shell_inf_update
import app.turtleplayer.ui.generated.resources.shell_inf_clear
import app.turtleplayer.ui.generated.resources.shell_inf_none_picked
import app.turtleplayer.ui.generated.resources.shell_inf_tuned
import app.turtleplayer.ui.generated.resources.shell_inf_tuned_likes
import app.turtleplayer.ui.generated.resources.shell_inf_tuned_passes
import app.turtleplayer.ui.generated.resources.shell_inf_leaning
import app.turtleplayer.ui.generated.resources.shell_inf_tune
import app.turtleplayer.ui.generated.resources.shell_inf_why_familiar
import app.turtleplayer.ui.generated.resources.shell_inf_why_genre
import app.turtleplayer.ui.generated.resources.shell_inf_why_more_like
import app.turtleplayer.ui.generated.resources.shell_inf_why_more_like_kept
import app.turtleplayer.ui.generated.resources.shell_inf_why_for_you
import app.turtleplayer.ui.generated.resources.shell_inf_blend_familiar
import app.turtleplayer.ui.generated.resources.shell_inf_blend_new
import app.turtleplayer.ui.generated.resources.shell_inf_resteered
import app.turtleplayer.ui.generated.resources.shell_genre_pop
import app.turtleplayer.ui.generated.resources.shell_genre_hiphop
import app.turtleplayer.ui.generated.resources.shell_genre_rnb
import app.turtleplayer.ui.generated.resources.shell_genre_rock
import app.turtleplayer.ui.generated.resources.shell_genre_indie
import app.turtleplayer.ui.generated.resources.shell_genre_alternative
import app.turtleplayer.ui.generated.resources.shell_genre_electronic
import app.turtleplayer.ui.generated.resources.shell_genre_house
import app.turtleplayer.ui.generated.resources.shell_genre_techno
import app.turtleplayer.ui.generated.resources.shell_genre_dance
import app.turtleplayer.ui.generated.resources.shell_genre_lofi
import app.turtleplayer.ui.generated.resources.shell_genre_jazz
import app.turtleplayer.ui.generated.resources.shell_genre_soul
import app.turtleplayer.ui.generated.resources.shell_genre_funk
import app.turtleplayer.ui.generated.resources.shell_genre_classical
import app.turtleplayer.ui.generated.resources.shell_genre_country
import app.turtleplayer.ui.generated.resources.shell_genre_latin
import app.turtleplayer.ui.generated.resources.shell_genre_reggaeton
import app.turtleplayer.ui.generated.resources.shell_genre_afrobeats
import app.turtleplayer.ui.generated.resources.shell_genre_kpop
import app.turtleplayer.ui.generated.resources.shell_genre_metal
import app.turtleplayer.ui.generated.resources.shell_genre_punk
import app.turtleplayer.ui.generated.resources.shell_genre_folk
import app.turtleplayer.ui.generated.resources.shell_genre_blues
import app.turtleplayer.ui.generated.resources.shell_genre_reggae
import app.turtleplayer.ui.generated.resources.shell_genre_ambient
import app.turtleplayer.ui.generated.resources.shell_genre_bollywood
import app.turtleplayer.ui.generated.resources.shell_genre_punjabi
import app.turtleplayer.ui.generated.resources.shell_genre_chill
import app.turtleplayer.ui.generated.resources.shell_genre_focus
import app.turtleplayer.ui.generated.resources.shell_genre_workout
import app.turtleplayer.ui.generated.resources.shell_genre_party
import app.turtleplayer.ui.generated.resources.shell_genre_sleep
import app.turtleplayer.ui.generated.resources.shell_genre_romance
import app.turtleplayer.ui.generated.resources.shell_genre_sad
import app.turtleplayer.ui.generated.resources.shell_genre_feelgood
import app.turtleplayer.ui.generated.resources.shell_genre_throwback
import app.turtleplayer.ui.generated.resources.shell_genre_roadtrip

/**
 * The Infinity Mix outside of any screen: it starts the mix, keeps the queue topped up from our
 * engine (genres, favourites and the discovery dial blend), and re-mixes Up Next when the listener
 * steers. Lives in a MainScope, so it outlives the sheet or card that started it.
 */
internal object ShellInfinity {
    private val scope = MainScope()
    private var watcher: Job? = null
    private val ownedIds = MutableStateFlow<Set<String>?>(null)
    private var ownedSaver: Job? = null
    private val fills = InfinityFills(active = { isActive(it) }, onOwned = ::saveOwned)
    val change: MixChange? get() = fills.change
    fun skipping(id: String) = fills.skipping(id)
    fun skipArtist(id: String) = fills.skipArtist(id)

    /** The listener moved this queued song: tuning the mix no longer takes it out. */
    fun placed(id: String) = fills.placed(id)
    private var title: String? = null
    private var resumeTried = false

    /** Whether the Infinity sheet is showing; any surface can open it. */
    var sheetOpen by mutableStateOf(false)

    /** Composed hosts; only the first one shows the sheet, so it never opens twice. */
    internal val hosts = mutableStateListOf<Any>()

    /** True from a Play tap until the mix's opening songs are playing; the same tap again is ignored meanwhile. */
    var opening by mutableStateOf(false)
        private set

    /** Why the last start without a seed played nothing, for the sheet to say; null once the listener acts on it. */
    var problem by mutableStateOf<InfinityProblem?>(null)

    /**
     * Songs Home shows that can be played, newest first known: what a mix with nothing picked and no
     * listening to go on starts from. Never used in place of a seed or of picks the listener made.
     */
    var starters: List<SongItem> by mutableStateOf(emptyList())

    // The start under way and what it starts from, so another choice replaces it.
    private var openJob: Job? = null
    private var openSeed: InfinitySeed? = null

    /**
     * Starts a fresh mix and keeps it going. The mix's opening songs play at once; the rest of its first
     * batch is built behind them. What is playing now goes on until the player has the new queue.
     *
     * Every start ends in music or in something the listener can see, whichever screen asked and
     * whether or not it is still there: without a [seed] the sheet opens (or stays) and says what to
     * do; with one, [onNothing] runs.
     */
    fun play(
        controller: PlaybackController,
        mixTitle: String,
        seed: InfinitySeed? = null,
        onNothing: () -> Unit = {},
    ) = open(controller, mixTitle, seed, onNothing) {}

    /** Stops a start that has not played anything yet. */
    fun cancelOpening() {
        openJob?.cancel()
        openJob = null
        opening = false
    }

    private fun open(
        controller: PlaybackController,
        mixTitle: String,
        seed: InfinitySeed?,
        onNothing: () -> Unit,
        prepare: suspend () -> Unit,
    ) {
        if (opening) {
            if (seed?.kind == openSeed?.kind && seed?.title == openSeed?.title) return
            openJob?.cancel()
        }
        val intent = MixStartIntent(controller)
        val timing = MixStartTiming()
        opening = true
        openSeed = seed
        problem = null
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                prepare()
                if (intent.superseded(controller)) {
                    timing.finish(MixOutcome.SUPERSEDED)
                    return@launch
                }
                val before = intent.before
                var fromEngine = true
                val head = TurtleBridge.infinityMix(seed).ifEmpty {
                    fromEngine = false
                    if (seed != null || TurtleBridge.infinity.value.genres.isNotEmpty()) emptyList() else starters.shuffled()
                }
                timing.lookupFinished()
                if (intent.superseded(controller)) {
                    timing.finish(MixOutcome.SUPERSEDED)
                    // The listener chose something else while the mix was being built: theirs wins.
                    if (fromEngine) TurtleBridge.infinityAbandonResume()
                    return@launch
                }
                if (head.isEmpty()) {
                    timing.finish(MixOutcome.EMPTY)
                    val problem = if (TurtleBridge.infinity.value.genres.isEmpty()) InfinityProblem.NOTHING_TO_GO_ON else InfinityProblem.NO_SONGS
                    return@launch if (seed != null) onNothing() else explain(problem)
                }
                if (!fromEngine) TurtleBridge.infinityOpenWith(head)
                if (intent.superseded(controller)) {
                    timing.finish(MixOutcome.SUPERSEDED)
                    TurtleBridge.infinityAbandonResume()
                    return@launch
                }
                val mark = ShellQueue.mark()
                timing.dispatch()
                ShellQueue.play(controller, head, mixTitle)
                val pending = ShellQueue.mark()
                // Only a queue seen playing is the mix; the player may refuse it (Android starts it asynchronously).
                if (!ShellQueue.started(controller, head, START_MS)) {
                    timing.finish(if (pending !== ShellQueue.mark()) MixOutcome.SUPERSEDED else MixOutcome.UNCONFIRMED)
                    if (pending !== ShellQueue.mark()) return@launch
                    if (ShellQueue.activeTitle(controller.state.value) != mixTitle) {
                        ShellQueue.rollBack(mark)
                        TurtleBridge.infinityAbandonResume()
                    }
                    return@launch if (startedElsewhere(before, controller.state.value)) Unit else if (seed != null) onNothing() else explain(InfinityProblem.REFUSED)
                }
                if (pending !== ShellQueue.mark()) {
                    timing.finish(MixOutcome.SUPERSEDED)
                    return@launch
                }
                timing.accepted()
                scope.launch(start = CoroutineStart.UNDISPATCHED) { timing.observe(controller, head.mapTo(HashSet()) { it.id }) }
                fills.reset(if (fromEngine) head.map { it.id } else emptyList())
                watch(controller, mixTitle)
                // Playing now: storing the anchor must not hold the controls on "Starting".
                if (openJob === job) opening = false
                if (seed == null) sheetOpen = false
                // The player restores its queue after a relaunch; this lets [resumeOnce] know it is the mix.
                runCatching { TurtleBridge.setUiPref(ANCHOR_PREF, head.first().id) }
                // Another start took over meanwhile; the rest of this batch is not its.
                if (openJob !== job) return@launch
                fills.fill(controller, TurtleBridge.infinityRestAfter(head.size), head.mapTo(HashSet()) { it.id })
            } catch (failure: Throwable) {
                if (failure !is kotlinx.coroutines.CancellationException) timing.finish(MixOutcome.ERROR)
                throw failure
            } finally {
                timing.finishIfPending()
                // A start that replaced this one, or a cancel, has already spoken for the flag.
                if (openJob === job) opening = false
            }
        }
        openJob = job
        job.start()
    }

    private fun explain(what: InfinityProblem) {
        problem = what
        sheetOpen = true
    }

    /**
     * Picks up the mix the player restored after a relaunch, once per run: puts back the anchor,
     * re-tags the queued mix songs and re-arms the refill, so thumbs, reasons and steering work again.
     */
    fun resumeOnce(controller: PlaybackController, mixTitle: String) {
        if (resumeTried) return
        resumeTried = true
        scope.launch {
            val anchorId = runCatching { TurtleBridge.uiPref(ANCHOR_PREF) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@launch
            var resumed = false
            try {
                // Android restores the queue in its service, possibly after Shell attaches.
                val s = withTimeoutOrNull(RESUME_WAIT_MS) { controller.state.first { it.queue.isNotEmpty() } } ?: return@launch
                val restored = resumeQueue(anchorId, s, ShellQueue.hasAnchor || title != null) ?: return@launch
                if (!TurtleBridge.infinityResume(restored.ids, restored.currentIndex)) return@launch
                // The listener may have started something while the bridge worked.
                if (!ShellQueue.restore(anchorId, mixTitle)) {
                    TurtleBridge.infinityAbandonResume()
                    return@launch
                }
                val saved = runCatching { TurtleBridge.uiPref(OWNED_PREF) }.getOrNull().orEmpty()
                fills.reset(ownedIn(restored.ids, saved.split('\n').filterTo(HashSet()) { it.isNotBlank() }))
                watch(controller, mixTitle)
                resumed = true
            } finally {
                // A one-shot marker: a launch that does not pick the mix up forgets it, unless a mix started meanwhile owns it.
                if (!resumed && title == null) runCatching { TurtleBridge.setUiPref(ANCHOR_PREF, "") }
            }
        }
    }

    /** Keeps which queued songs are the mix's own, newest last: one writer, so an older set can't land after a newer one. */
    private fun saveOwned(ids: Set<String>) {
        ownedIds.value = ids
        if (ownedSaver?.isActive == true) return
        ownedSaver = scope.launch {
            ownedIds.filterNotNull().collect { runCatching { TurtleBridge.setUiPref(OWNED_PREF, it.joinToString("\n")) } }
        }
    }

    /** True while the queue playing is the Infinity Mix. */
    fun isActive(controller: PlaybackController): Boolean = title != null && ShellQueue.activeTitle(controller.state.value) == title

    private fun watch(controller: PlaybackController, mixTitle: String) {
        title = mixTitle
        watcher?.cancel()
        watcher = scope.launch {
            // Let the opening queue land before judging how much is left.
            delay(SETTLE_MS)
            controller.state
                .map { s -> Triple(ShellQueue.activeTitle(s) == mixTitle, s.queue, s.currentQueueIndex) }
                .distinctUntilChanged()
                .collect { (active, queue, index) ->
                    if (!active) {
                        title = null
                        fills.reset()
                        // A mix the listener left is not picked up again after a relaunch.
                        scope.launch { runCatching { TurtleBridge.setUiPref(ANCHOR_PREF, "") } }
                        watcher?.cancel()
                        return@collect
                    }
                    fills.seen(queue.map { it.id })
                    // Beside the collector, so a slow top-up never hides a queue change from it.
                    if (queue.size - index - 1 < REFILL_AT) launch { fills.fillIfIdle(controller, BATCH) }
                }
        }
    }

    /**
     * After the dial or the picks change: swaps the mix songs after the next two for ones picked with
     * the new blend, so the prepared transition stays intact. The old ones go only once the new ones are
     * queued, and songs the listener added stay. [onDone] gets how it went; one that changed nothing
     * is also said in a snackbar, unless [quiet]. Returns false when no mix is playing.
     */
    fun resteer(controller: PlaybackController, quiet: Boolean = false, onDone: (InfinitySteer) -> Unit = {}): Boolean {
        if (!isActive(controller)) return false
        scope.launch {
            val how = fills.resteer(controller, BATCH)
            when (how) {
                InfinitySteer.KEPT -> if (!quiet) ShellSnackbar.show(getString(Res.string.shell_inf_steer_kept))
                InfinitySteer.ADDED -> if (!quiet) ShellSnackbar.show(getString(Res.string.shell_inf_steer_added))
                InfinitySteer.REMIXED, InfinitySteer.SUPERSEDED -> Unit
            }
            onDone(how)
        }
        return true
    }

    /** Call before saving a setting that a [resteer] follows: songs still being gathered for the old one are dropped, so the save need not wait for them. */
    fun settingChanging() = fills.supersede()

    /**
     * A new mix started from [seed] (a song, artist, playlist, album, mood phrase or category). It never
     * opens the picker first; [onNothing] runs when nothing could be built from the seed.
     */
    fun playFrom(controller: PlaybackController, seed: InfinitySeed, mixTitle: String, onNothing: () -> Unit) =
        play(controller, mixTitle, seed, onNothing)

    /** Back to the whole mix: the playing mix stops following its seed, and Up Next re-mixes at once. */
    fun dropSeed(controller: PlaybackController) {
        // Whatever is being gathered still follows the seed, and the bridge waits for it.
        fills.supersede()
        scope.launch {
            TurtleBridge.infinityDropSeed()
            resteer(controller)
        }
    }

    /** Saves the picks ([categories] describes the YouTube ones), then starts the mix or re-mixes what is queued. */
    fun applyPicks(
        controller: PlaybackController,
        genres: List<String>,
        mixTitle: String,
        playing: Boolean,
        categories: List<InfinityCategory> = emptyList(),
    ) {
        if (!playing) return open(controller, mixTitle, null, {}) { TurtleBridge.setInfinityGenres(genres, categories) }
        // Whatever is being gathered is for the old picks, and the bridge waits for it.
        fills.supersede()
        scope.launch {
            TurtleBridge.setInfinityGenres(genres, categories)
            // A listener who left the mix while saving must not be pulled back into it.
            resteer(controller)
        }
    }

    /** Forgets the mix's tuning, outliving the sheet that asked. */
    fun startFresh() {
        scope.launch { TurtleBridge.infinityStartFresh() }
    }

    private const val SETTLE_MS = 1_500L
    private const val REFILL_AT = 3
    private const val BATCH = 6

    // turtle.db's ui_infinity_anchor: the first song of the mix Shell last started.
    private const val ANCHOR_PREF = "infinity_anchor"

    // turtle.db's ui_infinity_owned: the ids of the queued songs the mix put there itself, one per line.
    private const val OWNED_PREF = "infinity_owned"
    private const val RESUME_WAIT_MS = 20_000L

    // Android's player service may have to start first.
    private const val START_MS = 10_000L
}

/** Why a mix without a seed played nothing. */
internal enum class InfinityProblem {
    /** Nothing picked, nothing heard yet, and Home has no songs to start from. */
    NOTHING_TO_GO_ON,

    /** The picks brought no songs: offline, or YouTube did not answer. */
    NO_SONGS,

    /** There were songs, but the player did not take them. */
    REFUSED,
}

/**
 * True when the listener started another queue between [before] and [now]. A queue the player merely
 * restored is not playing, and songs added behind the old one leave its first song in place.
 */
internal fun startedElsewhere(before: PlaybackUiState, now: PlaybackUiState): Boolean {
    if (!now.isPlaying && !now.isLoading) return false
    val first = now.queue.firstOrNull()?.id ?: return false
    return first != before.queue.firstOrNull()?.id
}

/** The restored queue as [ShellInfinity.resumeOnce] hands it to the bridge. */
internal class ResumeQueue(val ids: List<String>, val currentIndex: Int)

/**
 * The queue the player restored, when it is the mix Shell last started ([anchorId] is queued and
 * Shell has started no queue in this run, [shellQueue]): without upstream's autoplay songs, which
 * are not the mix's, and with the playing song's place in what is left. Null otherwise.
 */
internal fun resumeQueue(anchorId: String, state: PlaybackUiState, shellQueue: Boolean): ResumeQueue? {
    if (shellQueue || state.queue.none { it.id == anchorId }) return null
    val kept = state.queue.withIndex().filterNot { it.value.queueSourceTitle.isRecommendationGeneratedQueueSource() }
    return ResumeQueue(kept.map { it.value.id }, kept.indexOfLast { it.index <= state.currentQueueIndex })
}

/**
 * Up to [max] songs that stand for a playlist or album as an Infinity seed: evenly spaced through it,
 * the first song first, one per id.
 */
internal fun infinitySeedSample(songs: List<SongItem>, max: Int = 8): List<SongItem> {
    val distinct = songs.distinctBy { it.id }
    if (max <= 0) return emptyList()
    if (distinct.size <= max) return distinct
    return List(max) { i -> distinct[i * distinct.size / max] }
}

/**
 * The picks to save, in order: those among [shown] chips in the order shown, then picks not on show
 * (a YouTube category while Settings shows Turtle's own chips) in their [saved] order, then any other.
 */
internal fun orderedInfinityPicks(shown: List<String>, picks: Set<String>, saved: List<String>): List<String> {
    val onShow = shown.distinct().filter { it in picks }
    val rest = (saved + picks).distinct().filter { it in picks && it !in onShow }
    return onShow + rest
}

/** Says a seeded mix could not start (offline, or nothing came back for the seed). */
@Composable
internal fun rememberSeedFailed(): (InfinitySeed) -> Unit {
    // Read while composing with a marker for the seed, which is only known when the tap fails.
    val template = stringResource(Res.string.shell_inf_seed_failed, "\u0000")
    return remember(template) { { seed: InfinitySeed -> ShellSnackbar.show(template.replace("\u0000", seed.title)) } }
}

/** Shows the Infinity sheet when it is open; put one in every top-level surface. */
@Composable
internal fun InfinitySheetHost() {
    val token = remember { Any() }
    DisposableEffect(token) {
        ShellInfinity.hosts.add(token)
        onDispose { ShellInfinity.hosts.remove(token) }
    }
    if (ShellInfinity.sheetOpen && ShellInfinity.hosts.firstOrNull() === token) ShellInfinitySheet()
}

/** "NEW · HIP-HOP" under a mix song's title: why the mix picked it, so the dial's effect is visible. */
@Composable
internal fun InfinityWhyLabel(songId: String, modifier: Modifier = Modifier, color: Color = Shell.colors.accent) {
    val state by TurtleBridge.infinity.collectAsState()
    val why = state.why[songId] ?: return
    val text = when (why) {
        InfinityWhy.Familiar -> stringResource(Res.string.shell_inf_why_familiar)
        InfinityWhy.ForYou -> stringResource(Res.string.shell_inf_why_for_you)
        is InfinityWhy.Genre -> stringResource(Res.string.shell_inf_why_genre, genreName(why.id))
        is InfinityWhy.MoreLike -> stringResource(if (why.liked) Res.string.shell_inf_why_more_like else Res.string.shell_inf_why_more_like_kept, why.title)
        is InfinityWhy.Seed ->
            if (why.start) stringResource(Res.string.shell_inf_why_seed_start) else stringResource(Res.string.shell_inf_why_seed, why.title)
    }
    // The song or seed title keeps its own casing; the label's words are capitals in the string itself.
    IndexLabel(text, modifier, color = color, caps = why !is InfinityWhy.MoreLike && why !is InfinityWhy.Seed)
}

/** "Tuned by 1 like and 2 passes": each count picks its own plural form. */
@Composable
internal fun infinityTunedLine(likes: Int, passes: Int): String =
    stringResource(
        Res.string.shell_inf_tuned,
        pluralStringResource(Res.plurals.shell_inf_tuned_likes, likes, likes),
        pluralStringResource(Res.plurals.shell_inf_tuned_passes, passes, passes),
    )

/** "From Blinding Lights": what the playing mix started from. Nothing for a mix of the whole taste. */
@Composable
internal fun InfinitySeedLine(modifier: Modifier = Modifier, color: Color = Shell.colors.accent) {
    val state by TurtleBridge.infinity.collectAsState()
    val seed = state.seed ?: return
    Text(
        stringResource(Res.string.shell_inf_seed_from, seed.title),
        style = Shell.type.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** A pick's name: Turtle's own for its fixed genres and moods, YouTube's for a category. */
@Composable
internal fun genreName(id: String): String {
    if (InfinityCategories.isCategory(id)) {
        val titles = TurtleBridge.infinity.collectAsState().value.genreTitles
        return titles[id] ?: id
    }
    return genreRes(id)?.let { stringResource(it) } ?: id
}

private fun genreRes(id: String): StringResource? = when (id) {
        "pop" -> Res.string.shell_genre_pop
        "hiphop" -> Res.string.shell_genre_hiphop
        "rnb" -> Res.string.shell_genre_rnb
        "rock" -> Res.string.shell_genre_rock
        "indie" -> Res.string.shell_genre_indie
        "alternative" -> Res.string.shell_genre_alternative
        "electronic" -> Res.string.shell_genre_electronic
        "house" -> Res.string.shell_genre_house
        "techno" -> Res.string.shell_genre_techno
        "dance" -> Res.string.shell_genre_dance
        "lofi" -> Res.string.shell_genre_lofi
        "jazz" -> Res.string.shell_genre_jazz
        "soul" -> Res.string.shell_genre_soul
        "funk" -> Res.string.shell_genre_funk
        "classical" -> Res.string.shell_genre_classical
        "country" -> Res.string.shell_genre_country
        "latin" -> Res.string.shell_genre_latin
        "reggaeton" -> Res.string.shell_genre_reggaeton
        "afrobeats" -> Res.string.shell_genre_afrobeats
        "kpop" -> Res.string.shell_genre_kpop
        "metal" -> Res.string.shell_genre_metal
        "punk" -> Res.string.shell_genre_punk
        "folk" -> Res.string.shell_genre_folk
        "blues" -> Res.string.shell_genre_blues
        "reggae" -> Res.string.shell_genre_reggae
        "ambient" -> Res.string.shell_genre_ambient
        "bollywood" -> Res.string.shell_genre_bollywood
        "punjabi" -> Res.string.shell_genre_punjabi
        "chill" -> Res.string.shell_genre_chill
        "focus" -> Res.string.shell_genre_focus
        "workout" -> Res.string.shell_genre_workout
        "party" -> Res.string.shell_genre_party
        "sleep" -> Res.string.shell_genre_sleep
        "romance" -> Res.string.shell_genre_romance
        "sad" -> Res.string.shell_genre_sad
        "feelgood" -> Res.string.shell_genre_feelgood
        "throwback" -> Res.string.shell_genre_throwback
        "roadtrip" -> Res.string.shell_genre_roadtrip
    else -> null
}

/** The Infinity sheet: genres and moods to put in, the Steer dial, and Start or Update. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShellInfinitySheet() = ShellTheme {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val state by TurtleBridge.infinity.collectAsState()
    val mixTitle = stringResource(Res.string.shell_infinity_title)
    // The listener's picks while the sheet is open; saved on Start or Update.
    var picks by remember(state.configured) { mutableStateOf(state.genres.toSet()) }
    val playing = ShellQueue.activeTitle(controller.state.value) == mixTitle
    val close = {
        ShellInfinity.sheetOpen = false
        ShellInfinity.problem = null
    }
    val opening = ShellInfinity.opening && !playing
    val needsPick = !playing && !opening && picks.isEmpty() && ShellInfinity.starters.isEmpty() &&
        ShellInfinity.problem == InfinityProblem.NOTHING_TO_GO_ON
    // YouTube's own Moods & genres, as Explore loads them; Turtle's fixed chips when the page is not there.
    val moods = rememberMoodsState(true)
    val groups = moods.data?.groups.orEmpty().filter { it.items.isNotEmpty() }
    val shownCategories = remember(groups) { groups.flatMap { g -> g.items.map { TurtleBridge.infinityCategory(it) } }.associateBy { it.id } }
    val shown = if (shownCategories.isNotEmpty()) shownCategories.keys.toList() else InfinityGenres.all.map { it.id }
    // Picks the chips on show do not hold: Turtle's own while YouTube's page shows, or a category it no longer offers.
    val yours = (state.genres + picks).distinct().filter { it !in shown }
    val toggle = { id: String ->
        ShellInfinity.problem = null
        picks = if (id in picks) picks - id else picks + id
    }
    // A young profile has no listening for the mix to follow yet, so say what it starts from instead.
    val young = TurtleBridge.artistPicks?.offer == true
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            ShellBottomSheet(visible = true, onDismiss = close) {
                Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 8.dp)) {
                    // The picks scroll; Start stays pinned under them, so it is on screen after any pick.
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            InfinityCube(emptyList(), playing = playing, modifier = Modifier.width(56.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.shell_inf_sheet_title), style = Shell.type.headline.copy(fontSize = Shell.type.headline.fontSize * 0.85f), color = c.ink)
                                Text(stringResource(Res.string.shell_inf_sheet_body), style = Shell.type.bodySmall, color = c.ink2)
                            }
                        }
                        if (playing && state.seed != null) {
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                InfinitySeedLine(Modifier.weight(1f).padding(start = 4.dp))
                                val dropLabel = stringResource(Res.string.shell_inf_seed_drop)
                                Box(
                                    Modifier.height(48.dp).clip(CircleShape).background(c.surface2)
                                        .shellPressable({
                                            close()
                                            ShellInfinity.dropSeed(controller)
                                        }, label = dropLabel, focusShape = CircleShape)
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(dropLabel, style = Shell.type.body, color = c.ink) }
                            }
                        }
                        TuningLine(state.likes, state.passes, state.weights, picks)
                        if (yours.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            IndexLabel(stringResource(Res.string.shell_inf_your_picks))
                            Spacer(Modifier.height(8.dp))
                            ChipFlow(yours, picks, onToggle = toggle)
                        }
                        if (shownCategories.isNotEmpty()) {
                            groups.forEachIndexed { index, group ->
                                Spacer(Modifier.height(16.dp))
                                group.title?.let {
                                    IndexLabel(it)
                                    Spacer(Modifier.height(8.dp))
                                }
                                val ids = group.items.map { TurtleBridge.infinityCategory(it).id }
                                val titles = group.items.associate { TurtleBridge.infinityCategory(it).id to it.title }
                                ChipFlow(ids, picks, focusFirst = needsPick && index == 0, label = { titles[it] ?: it }, onToggle = toggle)
                            }
                        } else {
                            Spacer(Modifier.height(16.dp))
                            IndexLabel(stringResource(Res.string.shell_inf_genres))
                            Spacer(Modifier.height(8.dp))
                            ChipFlow(InfinityGenres.all.filter { !it.mood }.map { it.id }, picks, focusFirst = needsPick, onToggle = toggle)
                            Spacer(Modifier.height(16.dp))
                            IndexLabel(stringResource(Res.string.shell_inf_moods))
                            Spacer(Modifier.height(8.dp))
                            ChipFlow(InfinityGenres.all.filter { it.mood }.map { it.id }, picks, onToggle = toggle)
                        }
                        SteerCard(c.surface2, modifier = Modifier.padding(top = 12.dp))
                        if (state.configured || state.likes + state.passes > 0) StartFresh { picks = emptySet() }
                    }
                    val problem = ShellInfinity.problem
                    val note =
                        when {
                            problem == InfinityProblem.NOTHING_TO_GO_ON -> Res.string.shell_inf_problem_pick
                            problem == InfinityProblem.NO_SONGS -> Res.string.shell_inf_problem_songs
                            problem == InfinityProblem.REFUSED -> Res.string.shell_inf_problem_refused
                            picks.isNotEmpty() -> null
                            !young -> Res.string.shell_inf_none_picked
                            ShellInfinity.starters.isNotEmpty() -> Res.string.shell_inf_none_picked_new
                            else -> Res.string.shell_inf_problem_pick
                        }
                    if (note != null) {
                        Text(
                            stringResource(note),
                            style = Shell.type.bodySmall,
                            color = if (problem != null) c.ink else c.ink2,
                            // Said aloud when it changes: a start that failed must not only be seen.
                            modifier = Modifier.padding(top = 10.dp, start = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val label = stringResource(
                            when {
                                opening -> Res.string.shell_inf_opening
                                playing -> Res.string.shell_inf_update
                                problem == InfinityProblem.NO_SONGS || problem == InfinityProblem.REFUSED -> Res.string.shell_inf_try_again
                                else -> Res.string.shell_inf_start
                            },
                        )
                        Box(
                            // On a TV the remote starts on Start, so OK twice from Home plays the mix.
                            Modifier.weight(1f).height(52.dp).tvStartFocus(enabled = !needsPick, once = true)
                                .shellPressable({
                                    // Starting keeps the sheet up until the mix plays, so a start that fails can say so here.
                                    if (!opening) {
                                        val chosen = orderedInfinityPicks(yours + shown, picks, state.genres)
                                        if (playing) close()
                                        ShellInfinity.applyPicks(controller, chosen, mixTitle, playing, chosen.mapNotNull { shownCategories[it] })
                                    }
                                }, label = label, focusShape = CircleShape)
                                .drawBehind { drawRoundRect(c.accent.copy(alpha = if (opening) 0.6f else 1f), cornerRadius = CornerRadius(size.height / 2)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Glyph(Glyphs.Infinity, c.onAccent, 20.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(label, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        // After Start, so Start stays put when the first pick brings this in.
                        if (opening || picks.isNotEmpty()) {
                            Box(
                                Modifier.height(52.dp).clip(CircleShape).shellPressable({
                                    ShellInfinity.problem = null
                                    if (opening) ShellInfinity.cancelOpening() else picks = emptySet()
                                }, focusShape = CircleShape).padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(stringResource(if (opening) Res.string.shell_inf_cancel else Res.string.shell_inf_clear), style = Shell.type.body, color = c.ink2) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TuningLine(likes: Int, passes: Int, weights: Map<String, Double>, picks: Set<String>) {
    val c = Shell.colors
    val leaning = weights.filter { it.key in picks && it.value >= LEANING_AT }.entries.sortedByDescending { it.value }.take(2).map { it.key }
    val parts = buildList {
        if (likes + passes > 0) add(infinityTunedLine(likes, passes))
        if (leaning.isNotEmpty()) add(stringResource(Res.string.shell_inf_leaning, leaning.map { genreName(it) }.joinToString(", ")))
    }
    AnimatedVisibility(parts.isNotEmpty(), enter = fadeIn(ShellMotion.emphasized()), exit = fadeOut(ShellMotion.exit())) {
        Row(Modifier.padding(top = 12.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(Glyphs.Check, c.accent, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(parts.joinToString(" · "), style = Shell.type.bodySmall, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipFlow(
    ids: List<String>,
    picks: Set<String>,
    focusFirst: Boolean = false,
    label: @Composable (String) -> String = { genreName(it) },
    onToggle: (String) -> Unit,
) {
    // Each chip's 48 dp touch target already spaces the rows.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        ids.forEachIndexed { index, id -> GenreChip(label(id), id in picks, focusFirst && index == 0) { onToggle(id) } }
    }
}

@Composable
private fun GenreChip(label: String, on: Boolean, focus: Boolean, onClick: () -> Unit) {
    val c = Shell.colors
    val bg by animateColorAsState(if (on) c.accent else c.surface2, ShellMotion.emphasized())
    val fg by animateColorAsState(if (on) c.onAccent else c.ink, ShellMotion.emphasized())
    Row(
        Modifier.tvStartFocus(enabled = focus).minimumInteractiveComponentSize().heightIn(min = 36.dp).clip(CircleShape).background(bg).border(1.dp, if (on) Color.Transparent else c.hairline, CircleShape)
            .shellPressable(onClick, label = label, focusShape = CircleShape).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(on) {
            Row {
                Glyph(Glyphs.Check, fg, 14.dp)
                Spacer(Modifier.size(6.dp))
            }
        }
        Text(label, style = Shell.type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = fg)
    }
}

private const val LEANING_AT = 1.3

/**
 * The Infinity Mix's only two reactions: thumbs down skips the song and steers away from it, thumbs
 * up likes it (Liked Songs) and pulls more like it into the mix. Both retune the mix at once.
 */
@Composable
internal fun InfinityThumbs(
    song: SongItem,
    controller: PlaybackController,
    tint: Color,
    size: androidx.compose.ui.unit.Dp = 48.dp,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    onFeedback: (liked: Boolean) -> Unit = {},
) {
    val c = Shell.colors
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val liked = com.metrolist.shared.state.SongLikeState.isLiked(song.id)
    val pop = remember { androidx.compose.animation.core.Animatable(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    GlyphButton(Glyphs.ThumbDown, stringResource(Res.string.shell_inf_thumb_down), {
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject)
        onFeedback(false)
        ShellActions.lessLikeThis(controller, song)
    }, tint, size = size, iconSize = iconSize)
    Box(Modifier.graphicsLayerScale(pop.value)) {
        GlyphButton(Glyphs.ThumbUp, stringResource(Res.string.shell_inf_thumb_up), {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            val now = com.metrolist.shared.state.SongLikeState.toggleLike(song)
            if (now) scope.launch { pop.snapTo(0.8f); pop.animateTo(1f, ShellMotion.spring()) }
            onFeedback(now)
        }, if (liked) c.accent else tint, size = size, iconSize = iconSize, dot = liked, state = onOffState(liked))
    }
}

private fun Modifier.graphicsLayerScale(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }

/** Add to playlist in one tap, from any player surface. */
@Composable
internal fun AddToPlaylistButton(song: SongItem, onAdd: (SongItem) -> Unit, tint: Color, size: androidx.compose.ui.unit.Dp = 48.dp, iconSize: androidx.compose.ui.unit.Dp = 22.dp) {
    GlyphButton(Glyphs.PlaylistAdd, stringResource(Res.string.shell_add_to_playlist), { onAdd(song) }, tint, size = size, iconSize = iconSize)
}

/** "Start fresh" with a second tap to confirm, so nobody wipes their tuning by accident. */
@Composable
private fun StartFresh(onDone: () -> Unit) {
    val c = Shell.colors
    var armed by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(armed) { if (armed) { delay(4_000); armed = false } }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
        Row(
            Modifier.clip(CircleShape).shellPressable({
                if (!armed) armed = true else {
                    armed = false
                    ShellInfinity.startFresh()
                    onDone()
                }
            }, focusShape = CircleShape).padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.Repeat, if (armed) c.danger else c.ink2, 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (armed) Res.string.shell_inf_fresh_confirm else Res.string.shell_inf_fresh),
                style = Shell.type.body.copy(fontWeight = FontWeight.SemiBold), color = if (armed) c.danger else c.ink,
            )
        }
        Text(stringResource(Res.string.shell_inf_fresh_body), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.padding(start = 4.dp))
    }
}
