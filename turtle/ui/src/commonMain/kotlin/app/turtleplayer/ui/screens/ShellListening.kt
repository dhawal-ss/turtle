package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.ListeningSong
import app.turtleplayer.bridge.ListeningState
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.events.ListeningStats
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.Surface
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_listen_albums
import app.turtleplayer.ui.generated.resources.shell_listen_artists
import app.turtleplayer.ui.generated.resources.shell_listen_back
import app.turtleplayer.ui.generated.resources.shell_listen_by_hour
import app.turtleplayer.ui.generated.resources.shell_listen_by_weekday
import app.turtleplayer.ui.generated.resources.shell_listen_days
import app.turtleplayer.ui.generated.resources.shell_listen_empty
import app.turtleplayer.ui.generated.resources.shell_listen_empty_body
import app.turtleplayer.ui.generated.resources.shell_listen_failed
import app.turtleplayer.ui.generated.resources.shell_listen_finished
import app.turtleplayer.ui.generated.resources.shell_listen_habits
import app.turtleplayer.ui.generated.resources.shell_listen_hours_minutes
import app.turtleplayer.ui.generated.resources.shell_listen_label
import app.turtleplayer.ui.generated.resources.shell_listen_longest_session
import app.turtleplayer.ui.generated.resources.shell_listen_minutes
import app.turtleplayer.ui.generated.resources.shell_listen_new_artists
import app.turtleplayer.ui.generated.resources.shell_listen_paused
import app.turtleplayer.ui.generated.resources.shell_listen_percent
import app.turtleplayer.ui.generated.resources.shell_listen_play
import app.turtleplayer.ui.generated.resources.shell_listen_play_count
import app.turtleplayer.ui.generated.resources.shell_listen_plays
import app.turtleplayer.ui.generated.resources.shell_listen_remove
import app.turtleplayer.ui.generated.resources.shell_listen_remove_body
import app.turtleplayer.ui.generated.resources.shell_listen_remove_confirm
import app.turtleplayer.ui.generated.resources.shell_listen_remove_failed
import app.turtleplayer.ui.generated.resources.shell_listen_remove_title
import app.turtleplayer.ui.generated.resources.shell_listen_repeats
import app.turtleplayer.ui.generated.resources.shell_listen_retry
import app.turtleplayer.ui.generated.resources.shell_listen_show_all
import app.turtleplayer.ui.generated.resources.shell_listen_show_less
import app.turtleplayer.ui.generated.resources.shell_listen_shuffle
import app.turtleplayer.ui.generated.resources.shell_listen_skipped
import app.turtleplayer.ui.generated.resources.shell_listen_songs
import app.turtleplayer.ui.generated.resources.shell_listen_source
import app.turtleplayer.ui.generated.resources.shell_listen_source_album
import app.turtleplayer.ui.generated.resources.shell_listen_source_artist
import app.turtleplayer.ui.generated.resources.shell_listen_source_autoplay
import app.turtleplayer.ui.generated.resources.shell_listen_source_external
import app.turtleplayer.ui.generated.resources.shell_listen_source_library
import app.turtleplayer.ui.generated.resources.shell_listen_source_playlist
import app.turtleplayer.ui.generated.resources.shell_listen_source_queue
import app.turtleplayer.ui.generated.resources.shell_listen_source_radio
import app.turtleplayer.ui.generated.resources.shell_listen_source_search
import app.turtleplayer.ui.generated.resources.shell_listen_source_shelf
import app.turtleplayer.ui.generated.resources.shell_listen_streak
import app.turtleplayer.ui.generated.resources.shell_listen_time
import app.turtleplayer.ui.generated.resources.shell_listen_title
import app.turtleplayer.ui.generated.resources.shell_listen_top_albums
import app.turtleplayer.ui.generated.resources.shell_listen_top_artists
import app.turtleplayer.ui.generated.resources.shell_listen_top_songs
import app.turtleplayer.ui.generated.resources.shell_listen_top_songs_queue
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_fri
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_mon
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_sat
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_sun
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_thu
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_tue
import app.turtleplayer.ui.generated.resources.shell_listen_weekday_wed
import app.turtleplayer.ui.generated.resources.shell_listen_when
import app.turtleplayer.ui.generated.resources.shell_listen_window_all
import app.turtleplayer.ui.generated.resources.shell_listen_window_four_weeks
import app.turtleplayer.ui.generated.resources.shell_listen_window_six_months
import app.turtleplayer.ui.generated.resources.shell_listen_window_week
import app.turtleplayer.ui.generated.resources.shell_listen_window_year
import app.turtleplayer.ui.theme.LocalShellGround
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPlatform
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.turtle.DialogSlot
import com.metrolist.shared.turtle.StatisticsPageSlot
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.utils.desktopArrowScroll
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import com.metrolist.shared.generated.resources.Res as SharedRes
import com.metrolist.shared.generated.resources.cancel

/** The listening summary as Shell reaches it: the bridge in the app, a fake in headless UI tests. */
internal interface ListeningSource {
    val state: StateFlow<ListeningState>

    fun load(
        window: ListeningWindow,
        force: Boolean,
    )

    /** Deletes every stored play of the song grouped under [identity] from [storedKeys]; false when it could not. */
    suspend fun forget(
        identity: String,
        storedKeys: Set<String>,
    ): Boolean
}

internal object ShellListeningSource {
    private object Bridge : ListeningSource {
        override val state: StateFlow<ListeningState> get() = TurtleBridge.listening

        override fun load(
            window: ListeningWindow,
            force: Boolean,
        ) = TurtleBridge.loadListening(window, force)

        override suspend fun forget(
            identity: String,
            storedKeys: Set<String>,
        ): Boolean = TurtleBridge.forgetListeningSong(identity, storedKeys)
    }

    var source: ListeningSource = Bridge
}

/**
 * Shell's listening page, in place of upstream's statistics screen (hook #72).
 *
 * It reads Turtle's own event log rather than upstream's history table, which is why it replaces that
 * page instead of sitting beside it: two pages counting the same listening differently would be worse
 * than either. What the log carries and upstream's table does not — skips, how much of a song was
 * heard, where a play came from, sessions, and imported Spotify, Last.fm and ListenBrainz history —
 * is what the lower half of the page is made of.
 *
 * The summary is computed when a period is chosen and kept for a few minutes; nothing recomputes
 * while the page is closed, so an app sitting in the tray does no work for it. The one exception is
 * a change to the stored history (a song removed here, history cleared, an import), which computes
 * the period last shown once more so it never reopens on deleted plays.
 */
@Composable
fun ShellListeningPage(slot: StatisticsPageSlot) =
    ShellTheme {
        val c = Shell.colors
        val ground = LocalShellGround.current ?: c.ground
        val source = ShellListeningSource.source
        val published by source.state.collectAsState()
        var ordinal by rememberSaveable { mutableStateOf(ListeningWindow.FOUR_WEEKS.ordinal) }
        val window = ListeningWindow.entries[ordinal.coerceIn(0, ListeningWindow.entries.lastIndex)]
        LaunchedEffect(window) { source.load(window, false) }
        // Read when a removal finishes: the listener may have picked another period meanwhile.
        val currentWindow by rememberUpdatedState(window)
        // Only what belongs to the chosen period: another period's figures must never sit under its name.
        val state = published.takeIf { it.window == window } ?: ListeningState(window, loading = true)
        // The top song whose "Remove from your listening" is being confirmed.
        var removing by remember { mutableStateOf<ListeningSong?>(null) }
        val scope = rememberCoroutineScope()

        // The play counts actually on the page, so every "12 plays" is read as its own plural form here
        // rather than inside a lazy item, where a resource read blocks the composing thread.
        val counts =
            remember(state.data) {
                val data = state.data
                buildSet {
                    data?.stats?.topTracks?.forEach { add(it.listens) }
                    data
                        ?.stats
                        ?.topArtists
                        ?.take(RANK_ROWS)
                        ?.forEach { add(it.listens) }
                    data
                        ?.stats
                        ?.topAlbums
                        ?.take(RANK_ROWS)
                        ?.forEach { add(it.listens) }
                }.sorted()
            }

        // Every label the page can draw, read once here: on the JVM a resource read inside a lazy item
        // blocks the composing thread (see ShellExplore's ExploreLabels).
        val labels =
            ListenLabels(
                title = stringResource(Res.string.shell_listen_title),
                label = stringResource(Res.string.shell_listen_label),
                windows =
                    ListeningWindow.entries.associateWith { w ->
                        stringResource(
                            when (w) {
                                ListeningWindow.WEEK -> Res.string.shell_listen_window_week
                                ListeningWindow.FOUR_WEEKS -> Res.string.shell_listen_window_four_weeks
                                ListeningWindow.SIX_MONTHS -> Res.string.shell_listen_window_six_months
                                ListeningWindow.YEAR -> Res.string.shell_listen_window_year
                                ListeningWindow.ALL -> Res.string.shell_listen_window_all
                            },
                        )
                    },
                time = stringResource(Res.string.shell_listen_time),
                plays = stringResource(Res.string.shell_listen_plays),
                songs = stringResource(Res.string.shell_listen_songs),
                artists = stringResource(Res.string.shell_listen_artists),
                albums = stringResource(Res.string.shell_listen_albums),
                habits = stringResource(Res.string.shell_listen_habits),
                streak = stringResource(Res.string.shell_listen_streak),
                days = stringResource(Res.string.shell_listen_days),
                newArtists = stringResource(Res.string.shell_listen_new_artists),
                finished = stringResource(Res.string.shell_listen_finished),
                skipped = stringResource(Res.string.shell_listen_skipped),
                repeats = stringResource(Res.string.shell_listen_repeats),
                longestSession = stringResource(Res.string.shell_listen_longest_session),
                source = stringResource(Res.string.shell_listen_source),
                surfaces = surfaceLabels(),
                when_ = stringResource(Res.string.shell_listen_when),
                byHour = stringResource(Res.string.shell_listen_by_hour),
                byWeekday = stringResource(Res.string.shell_listen_by_weekday),
                weekdays =
                    listOf(
                        stringResource(Res.string.shell_listen_weekday_mon),
                        stringResource(Res.string.shell_listen_weekday_tue),
                        stringResource(Res.string.shell_listen_weekday_wed),
                        stringResource(Res.string.shell_listen_weekday_thu),
                        stringResource(Res.string.shell_listen_weekday_fri),
                        stringResource(Res.string.shell_listen_weekday_sat),
                        stringResource(Res.string.shell_listen_weekday_sun),
                    ),
                topSongs = stringResource(Res.string.shell_listen_top_songs),
                topArtists = stringResource(Res.string.shell_listen_top_artists),
                topAlbums = stringResource(Res.string.shell_listen_top_albums),
                topSongsQueue = stringResource(Res.string.shell_listen_top_songs_queue),
                play = stringResource(Res.string.shell_listen_play),
                shuffle = stringResource(Res.string.shell_listen_shuffle),
                showAll = stringResource(Res.string.shell_listen_show_all),
                showLess = stringResource(Res.string.shell_listen_show_less),
                empty = stringResource(Res.string.shell_listen_empty),
                emptyBody = stringResource(Res.string.shell_listen_empty_body),
                paused = stringResource(Res.string.shell_listen_paused),
                failed = stringResource(Res.string.shell_listen_failed),
                retry = stringResource(Res.string.shell_listen_retry),
                back = stringResource(Res.string.shell_listen_back),
                remove = stringResource(Res.string.shell_listen_remove),
                removeTitle = stringResource(Res.string.shell_listen_remove_title),
                removeConfirm = stringResource(Res.string.shell_listen_remove_confirm),
                removeFailed = stringResource(Res.string.shell_listen_remove_failed),
                cancel = stringResource(SharedRes.string.cancel),
                hoursMinutes = stringResource(Res.string.shell_listen_hours_minutes, SLOT_A, SLOT_B),
                minutesOnly = stringResource(Res.string.shell_listen_minutes, SLOT_A),
                // Read without arguments: a resource read with them leaves "%%" doubled on screen.
                percent = stringResource(Res.string.shell_listen_percent),
                playCounts = counts.associateWith { pluralStringResource(Res.plurals.shell_listen_play_count, it, it) },
            )

        val listState = rememberLazyListState()
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val back = slot.onNavigateBack
        val top = statusTop + (if (back != null) TOP_BAR else 0.dp) + 12.dp
        var expanded by remember(window) { mutableStateOf(false) }

        Box(slot.modifier.fillMaxSize().background(ground)) {
            // A warm glow, so the page reads as the listener's own rather than as another feed.
            Box(Modifier.fillMaxWidth().height(340.dp).background(Brush.verticalGradient(listOf(lerp(ground, c.accent, 0.10f), ground))))
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth > 760.dp
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().desktopArrowScroll(listState),
                    contentPadding = PaddingValues(top = top, bottom = slot.bottomContentPadding + 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val row = Modifier.widthIn(max = PAGE_MAX).fillMaxWidth().padding(horizontal = 16.dp)
                    item(key = "header") {
                        Column(row, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            IndexLabel(labels.label)
                            Text(labels.title, style = Shell.type.display, color = c.ink, modifier = Modifier.semantics { heading() })
                            WindowChips(labels, window) { ordinal = it.ordinal }
                        }
                    }
                    val stats = state.data?.stats
                    when {
                        stats == null && state.failed -> {
                            item(key = "failed") {
                                Column(row.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    // Announced when it appears: the failure replaces a spinner nobody reads out.
                                    Text(
                                        labels.failed, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.ink,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    )
                                    ShellChip(labels.retry, null, { source.load(window, true) })
                                }
                            }
                        }

                        stats == null -> {
                            item(key = "loading") {
                                Box(row.padding(vertical = 56.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(28.dp), color = c.accent, strokeWidth = 2.5.dp)
                                }
                            }
                        }

                        stats.isEmpty -> {
                            item(key = "empty") {
                                Column(row.padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(labels.empty, style = Shell.type.headline, color = c.ink)
                                    Text(labels.emptyBody, style = Shell.type.body, color = c.ink2)
                                }
                            }
                        }

                        else -> {
                            item(key = "totals") { Totals(stats, labels, wide, row) }
                            item(key = "habits") { Habits(stats, labels, row) }
                            item(key = "when") { WhenYouListen(stats, labels, row) }
                            listeningTopSongs(state.data?.songs.orEmpty(), labels, expanded, row, onRemove = { removing = it }) { expanded = !expanded }
                            if (stats.topArtists.isNotEmpty()) {
                                item(key = "artists") {
                                    RankBlock(
                                        labels.topArtists,
                                        stats.topArtists.take(RANK_ROWS).map { it.name to it.listens },
                                        labels,
                                        row,
                                    )
                                }
                            }
                            if (stats.topAlbums.isNotEmpty()) {
                                item(key = "albums") {
                                    RankBlock(
                                        labels.topAlbums,
                                        stats.topAlbums.take(RANK_ROWS).map { it.album to it.listens },
                                        labels,
                                        row,
                                    )
                                }
                            }
                            if (Settings.shared.pauseListenHistory) {
                                item(key = "paused") {
                                    Text(labels.paused, style = Shell.type.bodySmall, color = c.ink2, modifier = row.padding(top = 24.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (back != null) ListeningTopBar(back, labels, listState, ground, statusTop)
            removing?.let { song ->
                ShellDialog(
                    DialogSlot(
                        onDismissRequest = { removing = null },
                        confirmButton = {
                            ShellDialogButton(labels.removeConfirm, primary = true) {
                                val entry = song.entry
                                removing = null
                                scope.launch {
                                    // The runtime already recomputes the period on screen; this joins it.
                                    if (source.forget(entry.identity, entry.storedKeys)) source.load(currentWindow, true) else ShellSnackbar.show(labels.removeFailed)
                                }
                            }
                        },
                        dismissButton = { ShellDialogButton(labels.cancel) { removing = null } },
                        icon = null,
                        title = { Text(labels.removeTitle) },
                        // Outside any lazy item, so reading the resource here does not block a list.
                        text = { Text(stringResource(Res.string.shell_listen_remove_body, song.entry.track.title)) },
                        properties = DialogProperties(),
                    ),
                )
            }
        }
    }

/** Back button that gains the page's name once the title scrolls away, as Shell's other pages do. */
@Composable
private fun ListeningTopBar(
    onBack: () -> Unit,
    labels: ListenLabels,
    listState: LazyListState,
    ground: Color,
    statusTop: Dp,
) {
    val c = Shell.colors
    val collapsed by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex >= 1 } }
    val bg by animateColorAsState(if (collapsed) ground else ground.copy(alpha = 0f), ShellMotion.emphasized())
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(top = statusTop)
            .height(TOP_BAR)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphButton(Glyphs.ArrowLeft, labels.back, onBack, c.ink, iconSize = 22.dp)
        AnimatedVisibility(collapsed, enter = fadeIn(ShellMotion.emphasized()), exit = fadeOut(ShellMotion.exit())) {
            Text(
                labels.title,
                style = Shell.type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun WindowChips(
    labels: ListenLabels,
    selected: ListeningWindow,
    onSelect: (ListeningWindow) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (w in ListeningWindow.entries) {
            ShellChip(labels.windows.getValue(w), w == selected, { onSelect(w) })
        }
    }
}

/** Listening time, then the four counts that answer "how much, and how varied". */
@Composable
private fun Totals(
    stats: ListeningStats,
    labels: ListenLabels,
    wide: Boolean,
    modifier: Modifier,
) {
    val c = Shell.colors
    Column(modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            Text(labels.duration(stats.msPlayed), style = Shell.type.display.copy(fontSize = if (wide) 56.sp else 44.sp), color = c.accent)
            Text(labels.time, style = Shell.type.body, color = c.ink2)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(stats.listens.toString(), labels.plays, Modifier.weight(1f))
            StatTile(stats.tracks.toString(), labels.songs, Modifier.weight(1f))
            StatTile(stats.artists.toString(), labels.artists, Modifier.weight(1f))
            StatTile(stats.albums.toString(), labels.albums, Modifier.weight(1f))
        }
    }
}

/**
 * The figures upstream's page cannot show, each left out when the log cannot answer it honestly: no
 * skip or finish rate without enough plays this device labelled itself, and no new-artist count over
 * all time, where there is no "before" to be new against.
 */
@Composable
private fun Habits(
    stats: ListeningStats,
    labels: ListenLabels,
    modifier: Modifier,
) {
    val c = Shell.colors
    val tiles =
        buildList {
            // Left out when the streak runs back to the first day the period covers: the real one is
            // longer than this period can see, and a capped number would be a wrong one.
            if (stats.streakDays > 0 && !stats.streakCapped) add(stats.streakDays.toString() to labels.streak)
            add(stats.daysListened.toString() to labels.days)
            stats.newArtists?.let { add(it.toString() to labels.newArtists) }
            stats.finishRate?.let { add(labels.percent(it) to labels.finished) }
            stats.skipRate?.let { add(labels.percent(it) to labels.skipped) }
            if (stats.repeats > 0) add(stats.repeats.toString() to labels.repeats)
            if (stats.longestSessionMs > 0) add(labels.duration(stats.longestSessionMs) to labels.longestSession)
            stats.bySurface.firstOrNull { labels.surfaces[it.first] != null }?.let { (surface, _) ->
                add(labels.surfaces.getValue(surface) to labels.source)
            }
        }
    if (tiles.isEmpty()) return
    Column(modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(labels.habits, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        // Two to a row on a phone, four on a wide window: the tiles keep their width either way.
        tiles.chunked(if (ShellPlatform.desktop) 4 else 2).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                group.forEach { (value, label) -> StatTile(value, label, Modifier.weight(1f)) }
                repeat((if (ShellPlatform.desktop) 4 else 2) - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val c = Shell.colors
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(c.surface2).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = Shell.type.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = Shell.type.bodySmall, color = c.ink2, maxLines = 2)
    }
}

/** The shape of a listening day and a listening week, from the local hour each play started at. */
@Composable
private fun WhenYouListen(
    stats: ListeningStats,
    labels: ListenLabels,
    modifier: Modifier,
) {
    val c = Shell.colors
    Column(modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(labels.when_, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(labels.byHour, style = Shell.type.bodySmall, color = c.ink2)
            Bars(stats.byHour, HOUR_BAR_HEIGHT, labelAt = { i -> if (i % 6 == 0) i.toString() else null })
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(labels.byWeekday, style = Shell.type.bodySmall, color = c.ink2)
            Bars(stats.byWeekday, WEEKDAY_BAR_HEIGHT, labelAt = { i -> labels.weekdays.getOrNull(i) })
        }
    }
}

/** A bare bar row: the tallest bar is the busiest slot, and any slot with a play is visible. */
@Composable
private fun Bars(
    values: List<Int>,
    height: Dp,
    labelAt: (Int) -> String?,
) {
    val c = Shell.colors
    val max = values.maxOrNull() ?: 0
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(height),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            values.forEachIndexed { index, value ->
                val share = if (max > 0) value.toFloat() / max else 0f
                val busiest = value == max && max > 0
                Box(
                    Modifier
                        .weight(1f)
                        .height((height * share).coerceAtLeast(if (value > 0) MIN_BAR else EMPTY_BAR))
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (busiest) {
                                c.accent
                            } else if (value > 0) {
                                c.surface3
                            } else {
                                c.hairlineSoft
                            },
                        ),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            values.indices.forEach { index ->
                Box(Modifier.weight(1f)) {
                    labelAt(index)?.let { Text(it, style = Shell.type.bodySmall.copy(fontSize = 10.sp), color = c.ink2, maxLines = 1) }
                }
            }
        }
    }
}

/** Top songs, five at a time, with the whole list as a queue behind Play and Shuffle. */
private fun LazyListScope.listeningTopSongs(
    songs: List<ListeningSong>,
    labels: ListenLabels,
    expanded: Boolean,
    rowModifier: Modifier,
    onRemove: (ListeningSong) -> Unit,
    onToggle: () -> Unit,
) {
    if (songs.isEmpty()) return
    item(key = "songs_header") {
        val playable = remember(songs) { songs.mapNotNull { it.song } }
        TopSongsHeader(labels, playable, songs.size > TOP_SONG_ROWS, expanded, rowModifier, onToggle)
    }
    val shown = if (expanded) songs else songs.take(TOP_SONG_ROWS)
    itemsIndexed(
        shown,
        key = { index, song -> "listen_song_${index}_${song.entry.track.key.value}" },
        contentType = { _, _ -> "listen_song" },
    ) { index, song ->
        TopSongRow(index + 1, song, songs, labels, rowModifier, onRemove)
    }
}

@Composable
private fun TopSongsHeader(
    labels: ListenLabels,
    playable: List<SongItem>,
    canExpand: Boolean,
    expanded: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    Column(modifier.padding(top = 32.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(labels.topSongs, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        if (playable.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShellChip(labels.play, null, { ShellQueue.play(controller, playable, labels.topSongsQueue) })
                ShellChip(labels.shuffle, null, { ShellQueue.play(controller, playable.shuffled(), labels.topSongsQueue) })
                if (canExpand) ShellChip(if (expanded) labels.showLess else labels.showAll, null, onToggle)
            }
        } else if (canExpand) {
            Row { ShellChip(if (expanded) labels.showLess else labels.showAll, null, onToggle) }
        }
    }
}

/**
 * One top song. A song that only exists in imported history has nothing on the device that can play
 * it, so its row is shown but does nothing rather than failing on a tap. Every row, that one too, can
 * be removed from the listening.
 */
@Composable
private fun TopSongRow(
    rank: Int,
    song: ListeningSong,
    all: List<ListeningSong>,
    labels: ListenLabels,
    modifier: Modifier,
    onRemove: (ListeningSong) -> Unit,
) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val item = song.song
    val onPlay = {
        if (item != null) {
            val queue = all.mapNotNull { it.song }
            ShellQueue.play(controller, queue, labels.topSongsQueue, startIndex = queue.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
        }
    }
    Row(
        modifier
            .then(if (item != null) Modifier.shellPressable(onPlay, label = song.entry.track.title) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rank.toString(),
            style = Shell.type.index,
            color = c.index,
            modifier = Modifier.width(28.dp),
            maxLines = 1,
        )
        if (item?.thumbnail != null) {
            ShellArt(item.thumbnail, Modifier.size(44.dp), sizePx = 128)
        } else {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)).background(c.surface3), contentAlignment = Alignment.Center) {
                Glyph(Glyphs.Album, c.ink2, 18.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                song.entry.track.title,
                style = Shell.type.body.copy(fontWeight = FontWeight.Bold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.entry.track.artists
                    .joinToString(", "),
                style = Shell.type.bodySmall,
                color = c.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(labels.playCount(song.entry.listens), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
        GlyphButton(Glyphs.More, labels.remove, { onRemove(song) }, c.ink2, size = 40.dp, iconSize = 18.dp)
    }
}

/** Top artists and top albums: a name, its rank and how many plays. Neither has artwork of its own here. */
@Composable
private fun RankBlock(
    title: String,
    rows: List<Pair<String, Int>>,
    labels: ListenLabels,
    modifier: Modifier,
) {
    val c = Shell.colors
    Column(modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        rows.forEachIndexed { index, (name, plays) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString(), style = Shell.type.index, color = c.index, modifier = Modifier.width(28.dp), maxLines = 1)
                Text(
                    name,
                    style = Shell.type.body.copy(fontWeight = FontWeight.Bold),
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(labels.playCount(plays), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
            }
        }
    }
}

/** The surfaces worth naming; a play whose surface is unknown names nothing. */
@Composable
private fun surfaceLabels(): Map<Surface, String> =
    mapOf(
        Surface.SEARCH to stringResource(Res.string.shell_listen_source_search),
        Surface.AUTOPLAY to stringResource(Res.string.shell_listen_source_autoplay),
        Surface.SHELF to stringResource(Res.string.shell_listen_source_shelf),
        Surface.RADIO to stringResource(Res.string.shell_listen_source_radio),
        Surface.PLAYLIST to stringResource(Res.string.shell_listen_source_playlist),
        Surface.ALBUM to stringResource(Res.string.shell_listen_source_album),
        Surface.ARTIST to stringResource(Res.string.shell_listen_source_artist),
        Surface.LIBRARY to stringResource(Res.string.shell_listen_source_library),
        Surface.QUEUE to stringResource(Res.string.shell_listen_source_queue),
        Surface.EXTERNAL to stringResource(Res.string.shell_listen_source_external),
    )

/**
 * Every string the page can draw, read once in its own composition. The formats keep their
 * placeholders ([SLOT_A], [SLOT_B]) so a number can be put in without reading the resource again.
 */
internal class ListenLabels(
    val title: String,
    val label: String,
    val windows: Map<ListeningWindow, String>,
    val time: String,
    val plays: String,
    val songs: String,
    val artists: String,
    val albums: String,
    val habits: String,
    val streak: String,
    val days: String,
    val newArtists: String,
    val finished: String,
    val skipped: String,
    val repeats: String,
    val longestSession: String,
    val source: String,
    val surfaces: Map<Surface, String>,
    val when_: String,
    val byHour: String,
    val byWeekday: String,
    val weekdays: List<String>,
    val topSongs: String,
    val topArtists: String,
    val topAlbums: String,
    val topSongsQueue: String,
    val play: String,
    val shuffle: String,
    val showAll: String,
    val showLess: String,
    val empty: String,
    val emptyBody: String,
    val paused: String,
    val failed: String,
    val retry: String,
    val back: String,
    val remove: String,
    val removeTitle: String,
    val removeConfirm: String,
    val removeFailed: String,
    val cancel: String,
    private val hoursMinutes: String,
    private val minutesOnly: String,
    private val percent: String,
    private val playCounts: Map<Int, String>,
) {
    /** Listening time as hours and minutes, or minutes alone under an hour. */
    fun duration(ms: Long): String {
        val minutes = ms / 60_000L
        return if (minutes < 60) {
            minutesOnly.replace(SLOT_A, minutes.toString())
        } else {
            hoursMinutes.replace(SLOT_A, (minutes / 60).toString()).replace(SLOT_B, (minutes % 60).toString())
        }
    }

    fun percent(share: Float): String = percent.replace(PERCENT_SLOT, (share * 100).roundToInt().toString())

    /** "12 plays", in the plural form read for that count; the bare number if it was not on the page. */
    fun playCount(count: Int): String = playCounts[count] ?: count.toString()
}

private val TOP_BAR = 56.dp
private val PAGE_MAX = 900.dp
private val HOUR_BAR_HEIGHT = 72.dp
private val WEEKDAY_BAR_HEIGHT = 56.dp
private val MIN_BAR = 3.dp
private val EMPTY_BAR = 2.dp
private const val TOP_SONG_ROWS = 5
private const val RANK_ROWS = 10

/** Placeholders put into the read formats, chosen so no translation can contain them. */
private const val SLOT_A = "\u0001"

/** The percentage format's own placeholder, since that one is read unformatted. */
private const val PERCENT_SLOT = "%1\$d"
private const val SLOT_B = "\u0002"
