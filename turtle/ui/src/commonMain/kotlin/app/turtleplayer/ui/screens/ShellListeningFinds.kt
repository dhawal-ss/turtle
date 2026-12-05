package app.turtleplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.FindSong
import app.turtleplayer.bridge.ListeningFinds
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.taste.Find
import app.turtleplayer.taste.FindSource
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_listen_find_kept_both
import app.turtleplayer.ui.generated.resources.shell_listen_find_kept_replayed
import app.turtleplayer.ui.generated.resources.shell_listen_find_kept_saved
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_daily_mix
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_fresh
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_home
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_infinity
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_more_like
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_radio
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_smart_shuffle
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_up_next
import app.turtleplayer.ui.generated.resources.shell_listen_find_source_weekly
import app.turtleplayer.ui.generated.resources.shell_listen_finds_all
import app.turtleplayer.ui.generated.resources.shell_listen_finds_chip
import app.turtleplayer.ui.generated.resources.shell_listen_finds_kept
import app.turtleplayer.ui.generated.resources.shell_listen_finds_note
import app.turtleplayer.ui.generated.resources.shell_listen_finds_queue
import app.turtleplayer.ui.generated.resources.shell_listen_finds_save
import app.turtleplayer.ui.generated.resources.shell_listen_finds_title
import app.turtleplayer.ui.generated.resources.shell_listen_finds_tried
import app.turtleplayer.ui.generated.resources.shell_listen_play
import app.turtleplayer.ui.generated.resources.shell_listen_show_all
import app.turtleplayer.ui.generated.resources.shell_listen_show_less
import app.turtleplayer.ui.generated.resources.shell_listen_shuffle
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.LocalPlaybackController
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Fewer kept songs than this read as chance, not as Turtle finding anything: the section stays hidden. */
internal const val MIN_FINDS = 3

private const val FIND_ROWS = 5

/** Placeholders put into the chip format, chosen so no translation can contain them. */
private const val FIND_SLOT_A = "\u0001"
private const val FIND_SLOT_B = "\u0002"

/**
 * Save as playlist for the finds: upstream's add-to-playlist flow, as a mix's Save. A seam, because
 * headless tests have no player platform to provide it.
 */
internal object ShellFindsSaver {
    var saver: @Composable () -> ((List<SongItem>) -> Unit)? = { rememberMixSaver() }
}

/** Every string the finds section draws, read once at page level: a read inside a lazy item blocks the JVM. */
internal class FindsLabels(
    val title: String,
    /** "songs Turtle found that you kept", in the plural form for the count shown. */
    val kept: String,
    /** "out of N new songs Turtle played you", for the count shown. */
    val tried: String,
    val all: String,
    val keptSaved: String,
    val keptReplayed: String,
    val keptBoth: String,
    val queueTitle: String,
    val play: String,
    val shuffle: String,
    val save: String,
    val showAll: String,
    val showLess: String,
    val note: String,
    private val chip: String,
    private val sources: Map<FindSource, String>,
) {
    fun sourceName(source: FindSource): String = sources[source].orEmpty()

    /** "Infinity Mix 6": where Turtle found songs and how many of them were kept. */
    fun sourceChip(
        source: FindSource,
        count: Int,
    ): String = chip.replace(FIND_SLOT_A, sourceName(source)).replace(FIND_SLOT_B, count.toString())

    /** Why a find counts. */
    fun keepLabel(find: Find): String =
        when {
            find.saved && find.replayed -> keptBoth
            find.saved -> keptSaved
            else -> keptReplayed
        }
}

@Composable
internal fun findsLabels(
    kept: Int,
    tried: Int,
): FindsLabels =
    FindsLabels(
        title = stringResource(Res.string.shell_listen_finds_title),
        kept = pluralStringResource(Res.plurals.shell_listen_finds_kept, kept),
        tried = pluralStringResource(Res.plurals.shell_listen_finds_tried, tried, tried),
        all = stringResource(Res.string.shell_listen_finds_all),
        keptSaved = stringResource(Res.string.shell_listen_find_kept_saved),
        keptReplayed = stringResource(Res.string.shell_listen_find_kept_replayed),
        keptBoth = stringResource(Res.string.shell_listen_find_kept_both),
        queueTitle = stringResource(Res.string.shell_listen_finds_queue),
        play = stringResource(Res.string.shell_listen_play),
        shuffle = stringResource(Res.string.shell_listen_shuffle),
        save = stringResource(Res.string.shell_listen_finds_save),
        showAll = stringResource(Res.string.shell_listen_show_all),
        showLess = stringResource(Res.string.shell_listen_show_less),
        note = stringResource(Res.string.shell_listen_finds_note),
        chip = stringResource(Res.string.shell_listen_finds_chip, FIND_SLOT_A, FIND_SLOT_B),
        sources =
            FindSource.entries.associateWith { source ->
                stringResource(
                    when (source) {
                        FindSource.UP_NEXT -> Res.string.shell_listen_find_source_up_next
                        FindSource.INFINITY -> Res.string.shell_listen_find_source_infinity
                        FindSource.RADIO -> Res.string.shell_listen_find_source_radio
                        FindSource.SMART_SHUFFLE -> Res.string.shell_listen_find_source_smart_shuffle
                        FindSource.DAILY_MIX -> Res.string.shell_listen_find_source_daily_mix
                        FindSource.MORE_LIKE -> Res.string.shell_listen_find_source_more_like
                        FindSource.WEEKLY_DISCOVERY -> Res.string.shell_listen_find_source_weekly
                        FindSource.FRESH_FOR_YOU -> Res.string.shell_listen_find_source_fresh
                        FindSource.HOME_MIX -> Res.string.shell_listen_find_source_home
                    },
                )
            },
    )

/** Shown once there are enough kept songs to mean something. */
internal fun findsVisible(finds: ListeningFinds?): Boolean = finds != null && finds.report.kept.size >= MIN_FINDS

/** The sources that gave at least one kept song, with how many: most first, then in Turtle's order. */
internal fun findSources(finds: ListeningFinds): List<Pair<FindSource, Int>> =
    finds.report.bySource
        .filterValues { it.kept > 0 }
        .map { (source, tally) -> source to tally.kept }
        .sortedWith(compareByDescending<Pair<FindSource, Int>> { it.second }.thenBy { it.first.ordinal })

/** The finds from [filter], or all of them when null. */
internal fun findsShown(
    finds: ListeningFinds,
    filter: FindSource?,
): List<FindSong> = if (filter == null) finds.songs else finds.songs.filter { it.find.source == filter }

/**
 * "Your finds": how many songs Turtle found that the listener kept, out of how many new songs it
 * played them, a filter per source, and the songs themselves, five at a time.
 */
internal fun LazyListScope.listeningFinds(
    finds: ListeningFinds,
    labels: FindsLabels,
    filter: FindSource?,
    onFilter: (FindSource?) -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
    row: Modifier,
) {
    val sources = findSources(finds)
    // A filter left over from before a recompute that no longer matches anything reads as All.
    val active = filter?.takeIf { f -> sources.any { it.first == f } }
    val songs = findsShown(finds, active)
    item(key = "finds_header") {
        FindsHeader(finds, sources, active, songs, labels, onFilter, songs.size > FIND_ROWS, expanded, onToggle, row)
    }
    val shown = if (expanded) songs else songs.take(FIND_ROWS)
    itemsIndexed(
        shown,
        key = { index, song -> "find_${index}_${song.find.identity.value}" },
        contentType = { _, _ -> "find_song" },
    ) { _, song ->
        FindRow(song, songs, labels, row)
    }
    item(key = "finds_note") {
        Text(labels.note, style = Shell.type.bodySmall, color = Shell.colors.ink2, modifier = row.padding(top = 8.dp))
    }
}

@Composable
private fun FindsHeader(
    finds: ListeningFinds,
    sources: List<Pair<FindSource, Int>>,
    active: FindSource?,
    songs: List<FindSong>,
    labels: FindsLabels,
    onFilter: (FindSource?) -> Unit,
    canExpand: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val playable = remember(songs) { songs.mapNotNull { it.song } }
    val save = ShellFindsSaver.saver()
    Column(modifier.padding(top = 32.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(labels.title, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        // Read as one sentence: "14 songs Turtle found that you kept, out of 52 new songs Turtle played you".
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text(finds.report.kept.size.toString(), style = Shell.type.display.copy(fontSize = 44.sp), color = c.accent)
            Text(labels.kept, style = Shell.type.body, color = c.ink)
            Text(labels.tried, style = Shell.type.bodySmall, color = c.ink2)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShellChip(labels.all, active == null, { onFilter(null) })
            for ((source, count) in sources) {
                ShellChip(labels.sourceChip(source, count), active == source, { onFilter(source) })
            }
        }
        if (playable.isNotEmpty() || canExpand) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (playable.isNotEmpty()) {
                    ShellChip(labels.play, null, { ShellQueue.play(controller, playable, labels.queueTitle) })
                    ShellChip(labels.shuffle, null, { ShellQueue.play(controller, playable.shuffled(), labels.queueTitle) })
                    if (save != null) {
                        // One action, as a mix's Save: Turtle's learning must not take it as a like for every song.
                        ShellChip(labels.save, null, {
                            TurtleBridge.expectBulkPlaylistAdd(playable.map { it.id })
                            save(playable)
                        })
                    }
                }
                if (canExpand) ShellChip(if (expanded) labels.showLess else labels.showAll, null, onToggle)
            }
        }
    }
}

/**
 * One find: where Turtle found it and why it counts. As a top song, one that nothing can play (only
 * imported, hidden or blocked) is listed without a play action.
 */
@Composable
private fun FindRow(
    song: FindSong,
    all: List<FindSong>,
    labels: FindsLabels,
    modifier: Modifier,
) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val item = song.song
    val track = song.find.track
    val onPlay = {
        if (item != null) {
            val queue = all.mapNotNull { it.song }
            ShellQueue.play(controller, queue, labels.queueTitle, startIndex = queue.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
        }
    }
    Row(
        modifier
            .then(if (item != null) Modifier.shellPressable(onPlay, label = track.title) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
                track.title,
                style = Shell.type.body.copy(fontWeight = FontWeight.Bold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.artists.joinToString(", "),
                style = Shell.type.bodySmall,
                color = c.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                labels.sourceName(song.find.source) + " · " + labels.keepLabel(song.find),
                style = Shell.type.bodySmall,
                color = c.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
