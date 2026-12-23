package app.turtleplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.TasteClusterUi
import app.turtleplayer.bridge.TasteClustersState
import app.turtleplayer.bridge.TasteClustersStatus
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_set_hidden_taste_fallback
import app.turtleplayer.ui.generated.resources.shell_taste_done_clear
import app.turtleplayer.ui.generated.resources.shell_taste_done_clear_up_next
import app.turtleplayer.ui.generated.resources.shell_taste_done_less
import app.turtleplayer.ui.generated.resources.shell_taste_done_less_up_next
import app.turtleplayer.ui.generated.resources.shell_taste_done_more
import app.turtleplayer.ui.generated.resources.shell_taste_done_more_up_next
import app.turtleplayer.ui.generated.resources.shell_taste_failed
import app.turtleplayer.ui.generated.resources.shell_taste_few_plays
import app.turtleplayer.ui.generated.resources.shell_taste_learning
import app.turtleplayer.ui.generated.resources.shell_taste_less
import app.turtleplayer.ui.generated.resources.shell_taste_less_desc
import app.turtleplayer.ui.generated.resources.shell_taste_less_on
import app.turtleplayer.ui.generated.resources.shell_taste_listening_note
import app.turtleplayer.ui.generated.resources.shell_taste_more
import app.turtleplayer.ui.generated.resources.shell_taste_more_desc
import app.turtleplayer.ui.generated.resources.shell_taste_more_on
import app.turtleplayer.ui.generated.resources.shell_taste_no_links
import app.turtleplayer.ui.generated.resources.shell_taste_remixing
import app.turtleplayer.ui.generated.resources.shell_taste_share
import app.turtleplayer.ui.generated.resources.shell_taste_title
import app.turtleplayer.ui.generated.resources.shell_undo
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The taste clusters as Shell reaches them: the bridge in the app, a fake in headless UI tests. */
internal interface TasteSource {
    val state: StateFlow<TasteClustersState>

    fun load()

    /** Sets the steer on the shown cluster [key]; false when it could not. */
    suspend fun steer(
        key: String,
        to: ClusterSteer,
    ): Boolean
}

// Outlives the page, so a steer and its re-mix finish even if the listener leaves right away.
private val tasteScope = MainScope()

internal object ShellTasteSource {
    private object Bridge : TasteSource {
        override val state: StateFlow<TasteClustersState> get() = TurtleBridge.tasteClusters

        override fun load() {
            tasteScope.launch { TurtleBridge.loadTasteClusters() }
        }

        override suspend fun steer(
            key: String,
            to: ClusterSteer,
        ): Boolean = TurtleBridge.steerCluster(key, to)
    }

    var source: TasteSource = Bridge
}

/** Tapping the lit chip clears the steer; tapping the other one switches to it. */
internal fun nextSteer(
    current: ClusterSteer,
    tapped: ClusterSteer,
): ClusterSteer = if (tapped == current) ClusterSteer.NONE else tapped

/** The confirmation after a steer to [to]; [upNext] when a playing Infinity Mix was re-mixed too. */
internal fun steerDone(
    to: ClusterSteer,
    upNext: Boolean,
): StringResource =
    when (to) {
        ClusterSteer.MORE -> if (upNext) Res.string.shell_taste_done_more_up_next else Res.string.shell_taste_done_more
        ClusterSteer.LESS -> if (upNext) Res.string.shell_taste_done_less_up_next else Res.string.shell_taste_done_less
        ClusterSteer.NONE -> if (upNext) Res.string.shell_taste_done_clear_up_next else Res.string.shell_taste_done_clear
    }

internal enum class TasteNoteKind { FEW_PLAYS, NO_LINKS, LEARNING }

/** The page's honest line about how much it knows: [finishedPlays] of [playsNeeded]. */
internal data class TasteNote(
    val kind: TasteNoteKind,
    val finishedPlays: Int = 0,
    val playsNeeded: Int = 0,
)

/** What to say about thin history; null when the corners are learned from enough plays (or not read yet). */
internal fun tasteNote(state: TasteClustersState): TasteNote? =
    when (state.status) {
        TasteClustersStatus.FEW_PLAYS -> TasteNote(TasteNoteKind.FEW_PLAYS, state.finishedPlays, state.playsNeeded)
        TasteClustersStatus.NO_LINKS -> TasteNote(TasteNoteKind.NO_LINKS)
        TasteClustersStatus.READY -> if (state.learning) TasteNote(TasteNoteKind.LEARNING, state.finishedPlays, state.playsNeeded) else null
        TasteClustersStatus.LOADING, TasteClustersStatus.UNAVAILABLE -> null
    }

private val TASTE_DONE =
    listOf(
        Res.string.shell_taste_done_more,
        Res.string.shell_taste_done_more_up_next,
        Res.string.shell_taste_done_less,
        Res.string.shell_taste_done_less_up_next,
        Res.string.shell_taste_done_clear,
        Res.string.shell_taste_done_clear_up_next,
    )

/**
 * Every string the taste cards draw, read once outside any lazy item (see [ListenLabels]). The
 * formats keep their placeholders, filled without reading the resource again.
 */
internal class TasteLabels(
    val title: String,
    val listeningNote: String,
    val more: String,
    val less: String,
    val moreOn: String,
    val lessOn: String,
    val remixing: String,
    val noLinks: String,
    val failed: String,
    val undo: String,
    val fallback: String,
    private val share: String,
    private val moreDesc: String,
    private val lessDesc: String,
    private val learning: String,
    private val fewPlays: String,
    private val done: Map<StringResource, String>,
) {
    fun share(percent: Int): String = share.replace(TASTE_PERCENT_SLOT, percent.toString())

    fun moreDesc(artists: String): String = moreDesc.replace(TASTE_SLOT_A, artists)

    fun lessDesc(artists: String): String = lessDesc.replace(TASTE_SLOT_A, artists)

    fun note(n: TasteNote): String =
        when (n.kind) {
            TasteNoteKind.NO_LINKS -> noLinks
            TasteNoteKind.FEW_PLAYS -> fewPlays.fill(n)
            TasteNoteKind.LEARNING -> learning.fill(n)
        }

    fun done(
        res: StringResource,
        artists: String,
    ): String = done[res]?.replace(TASTE_SLOT_A, artists) ?: artists

    private fun String.fill(n: TasteNote) = replace(TASTE_SLOT_A, n.finishedPlays.toString()).replace(TASTE_SLOT_B, n.playsNeeded.toString())
}

@Composable
internal fun rememberTasteLabels(): TasteLabels {
    // The count's plural form follows how many plays taste needs.
    val needed by ShellTasteSource.source.state.collectAsState()
    val quantity = needed.playsNeeded.coerceAtLeast(0)
    return TasteLabels(
        title = stringResource(Res.string.shell_taste_title),
        listeningNote = stringResource(Res.string.shell_taste_listening_note),
        more = stringResource(Res.string.shell_taste_more),
        less = stringResource(Res.string.shell_taste_less),
        moreOn = stringResource(Res.string.shell_taste_more_on),
        lessOn = stringResource(Res.string.shell_taste_less_on),
        remixing = stringResource(Res.string.shell_taste_remixing),
        noLinks = stringResource(Res.string.shell_taste_no_links),
        failed = stringResource(Res.string.shell_taste_failed),
        undo = stringResource(Res.string.shell_undo),
        fallback = stringResource(Res.string.shell_set_hidden_taste_fallback),
        // Read without arguments: a resource read with them leaves "%%" doubled on screen.
        share = stringResource(Res.string.shell_taste_share),
        moreDesc = stringResource(Res.string.shell_taste_more_desc, TASTE_SLOT_A),
        lessDesc = stringResource(Res.string.shell_taste_less_desc, TASTE_SLOT_A),
        learning = pluralStringResource(Res.plurals.shell_taste_learning, quantity, TASTE_SLOT_A, TASTE_SLOT_B),
        fewPlays = pluralStringResource(Res.plurals.shell_taste_few_plays, quantity, TASTE_SLOT_A, TASTE_SLOT_B),
        done = TASTE_DONE.associateWith { stringResource(it, TASTE_SLOT_A) },
    )
}

/**
 * The taste clusters ("corners") Turtle learned, each with More of this and Less of this. A steer
 * re-mixes Made for you before it confirms, then a playing Infinity Mix; the snackbar says which
 * and offers Undo. With thin history it says so, with the numbers. Draws nothing when Turtle's
 * runtime is unavailable.
 */
@Composable
internal fun TasteClusters(
    labels: TasteLabels,
    modifier: Modifier,
    showHeading: Boolean,
) {
    val source = ShellTasteSource.source
    LaunchedEffect(source) { source.load() }
    val state by source.state.collectAsState()
    if (state.status == TasteClustersStatus.UNAVAILABLE) return
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    // Clusters whose steer is in flight: their chips wait, and the card says it is re-mixing.
    var busy by remember { mutableStateOf(emptySet<String>()) }

    fun steer(
        cluster: TasteClusterUi,
        tapped: ClusterSteer,
    ) {
        if (cluster.key in busy) return
        val previous = cluster.steer
        val next = nextSteer(previous, tapped)
        val artists = cluster.artists.joinToString(", ").ifBlank { labels.fallback }
        busy = busy + cluster.key
        tasteScope.launch {
            val ok =
                try {
                    source.steer(cluster.key, next)
                } finally {
                    busy = busy - cluster.key
                }
            if (!ok) {
                ShellSnackbar.show(labels.failed)
                return@launch
            }
            fun say(upNext: Boolean) = ShellSnackbar.show(labels.done(steerDone(next, upNext), artists), labels.undo, onAction = {
                tasteScope.launch {
                    if (source.steer(cluster.key, previous)) ShellInfinity.resteer(controller) else ShellSnackbar.show(labels.failed)
                }
            })
            // Up next is only mentioned once it has really changed.
            say(upNext = false)
            ShellInfinity.resteer(controller, quiet = true) { if (it == InfinitySteer.REMIXED) say(upNext = true) }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showHeading) {
            Text(labels.title, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
            Text(labels.listeningNote, style = Shell.type.bodySmall, color = c.ink2)
        }
        if (state.status == TasteClustersStatus.LOADING) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = c.accent, strokeWidth = 2.5.dp)
            }
        }
        tasteNote(state)?.let { note ->
            val style = if (note.kind == TasteNoteKind.LEARNING) Shell.type.bodySmall else Shell.type.body
            Text(labels.note(note), style = style, color = c.ink2)
        }
        state.clusters.forEach { cluster ->
            TasteClusterCard(cluster, labels, cluster.key in busy) { tapped -> steer(cluster, tapped) }
        }
    }
}

/** One corner: its artists, its share, three of its songs, and the two steers with what the lit one does. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteClusterCard(
    cluster: TasteClusterUi,
    labels: TasteLabels,
    busy: Boolean,
    onSteer: (ClusterSteer) -> Unit,
) {
    val c = Shell.colors
    val artists = cluster.artists.joinToString(", ").ifBlank { labels.fallback }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface2).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(artists, style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(labels.share(cluster.sharePercent), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
        }
        cluster.samples.forEach { sample ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ShellArt(sample.thumbnail, Modifier.size(40.dp), shape = RoundedCornerShape(6.dp), fallback = c.surface3)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(sample.title, style = Shell.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    sample.artist?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val moreDesc = labels.moreDesc(artists)
            val lessDesc = labels.lessDesc(artists)
            ShellChip(
                labels.more,
                selected = cluster.steer == ClusterSteer.MORE,
                onClick = { if (!busy) onSteer(ClusterSteer.MORE) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = moreDesc },
            )
            ShellChip(
                labels.less,
                selected = cluster.steer == ClusterSteer.LESS,
                onClick = { if (!busy) onSteer(ClusterSteer.LESS) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = lessDesc },
            )
        }
        when {
            busy ->
                Row(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = c.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(labels.remixing, style = Shell.type.bodySmall, color = c.ink2)
                }

            cluster.steer == ClusterSteer.MORE -> Text(labels.moreOn, style = Shell.type.bodySmall, color = c.ink2)
            cluster.steer == ClusterSteer.LESS -> Text(labels.lessOn, style = Shell.type.bodySmall, color = c.ink2)
        }
    }
}

/** Placeholders put into the read formats, chosen so no translation can contain them. */
private const val TASTE_SLOT_A = "\u0001"
private const val TASTE_SLOT_B = "\u0002"

/** The share format's own placeholder, since that one is read unformatted. */
private const val TASTE_PERCENT_SLOT = "%1\$d"
