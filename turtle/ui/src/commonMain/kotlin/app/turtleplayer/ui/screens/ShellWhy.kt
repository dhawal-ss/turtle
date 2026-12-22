package app.turtleplayer.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.turtleplayer.bridge.SongWhy
import app.turtleplayer.bridge.SongWhyMap
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_undo
import app.turtleplayer.ui.generated.resources.shell_why_added
import app.turtleplayer.ui.generated.resources.shell_why_added_like
import app.turtleplayer.ui.generated.resources.shell_why_done
import app.turtleplayer.ui.generated.resources.shell_why_done_none
import app.turtleplayer.ui.generated.resources.shell_why_fans_of
import app.turtleplayer.ui.generated.resources.shell_why_fresh_from
import app.turtleplayer.ui.generated.resources.shell_why_liked
import app.turtleplayer.ui.generated.resources.shell_why_new_radio
import app.turtleplayer.ui.generated.resources.shell_why_new_radio_from
import app.turtleplayer.ui.generated.resources.shell_why_picked
import app.turtleplayer.ui.generated.resources.shell_why_played
import app.turtleplayer.ui.generated.resources.shell_why_radio
import app.turtleplayer.ui.generated.resources.shell_why_radio_from
import app.turtleplayer.ui.generated.resources.shell_why_rediscover
import app.turtleplayer.ui.generated.resources.shell_why_replayed
import app.turtleplayer.ui.generated.resources.shell_why_similar
import app.turtleplayer.ui.generated.resources.shell_why_taste
import app.turtleplayer.ui.generated.resources.shell_why_taste_with
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Which reason line a song Turtle added shows. */
internal enum class WhyText {
    ADDED_LIKE, ADDED, RADIO_FROM, NEW_RADIO_FROM, RADIO, NEW_RADIO, REPLAYED, LIKED, PLAYED, SIMILAR, FANS_OF, TASTE_WITH, TASTE,
    FRESH_FROM, REDISCOVER, PICKED,
}

/** A reason line: its wording, the name it carries and, for Rediscover, the days since the last play. */
internal data class WhyLine(val text: WhyText, val subject: String? = null, val days: Int? = null)

/**
 * The honest line for [why], or null when it can't be said: a name it needs is missing, or the reason
 * describes only a whole mix. "Liked" is said only for the engine's BecauseYouLiked, which comes from a like.
 */
internal fun whyLine(why: SongWhy): WhyLine? {
    val subject = why.subject?.takeIf { it.isNotBlank() }
    fun named(text: WhyText) = subject?.let { WhyLine(text, it) }
    return when (why.place) {
        PlayPlace.SMART_SHUFFLE -> if (subject != null) WhyLine(WhyText.ADDED_LIKE, subject) else WhyLine(WhyText.ADDED)
        PlayPlace.RADIO -> {
            val new = why.newToYou == true
            when {
                subject != null -> WhyLine(if (new) WhyText.NEW_RADIO_FROM else WhyText.RADIO_FROM, subject)
                else -> WhyLine(if (new) WhyText.NEW_RADIO else WhyText.RADIO)
            }
        }
        PlayPlace.HOME_TURTLE ->
            when (why.reason) {
                is Reason.BecauseYouReplayed -> named(WhyText.REPLAYED)
                is Reason.BecauseYouLiked -> named(WhyText.LIKED)
                is Reason.BecauseYouListened -> named(WhyText.PLAYED)
                is Reason.SimilarTo, is Reason.UpstreamRadio -> named(WhyText.SIMILAR)
                is Reason.ListenersAlsoPlay -> named(WhyText.FANS_OF)
                is Reason.FromYourTaste -> if (subject != null) WhyLine(WhyText.TASTE_WITH, subject) else WhyLine(WhyText.TASTE)
                is Reason.FreshFrom -> named(WhyText.FRESH_FROM)
                is Reason.Rediscover -> why.sinceDays?.let { WhyLine(WhyText.REDISCOVER, subject, it) }
                is Reason.RadioFrom -> named(WhyText.RADIO_FROM)
                is Reason.BecauseYouPicked -> named(WhyText.PICKED)
                // Shelf-level reasons (a whole mix's), or none.
                else -> null
            }
        else -> null
    }
}

/**
 * Queue indices after [currentIndex] that Turtle added for [reasonKey] and that "Not for this reason"
 * takes out. Never the current entry, nor anything before it.
 */
internal fun upcomingForReason(
    queue: List<SongItem>,
    currentIndex: Int,
    whys: SongWhyMap,
    reasonKey: String,
): Set<Int> =
    ((currentIndex + 1).coerceAtLeast(0) until queue.size).filterTo(LinkedHashSet()) { i ->
        val why = whys[queue[i].id]
        why != null && why.canDismiss && why.reason?.key == reasonKey
    }

/** [why] as the listener reads it; null when there is nothing honest to say. */
@Composable
internal fun whyText(why: SongWhy): String? {
    val line = whyLine(why) ?: return null
    val s = line.subject.orEmpty()
    return when (line.text) {
        WhyText.ADDED_LIKE -> stringResource(Res.string.shell_why_added_like, s)
        WhyText.ADDED -> stringResource(Res.string.shell_why_added)
        WhyText.RADIO_FROM -> stringResource(Res.string.shell_why_radio_from, s)
        WhyText.NEW_RADIO_FROM -> stringResource(Res.string.shell_why_new_radio_from, s)
        WhyText.RADIO -> stringResource(Res.string.shell_why_radio)
        WhyText.NEW_RADIO -> stringResource(Res.string.shell_why_new_radio)
        WhyText.REPLAYED -> stringResource(Res.string.shell_why_replayed, s)
        WhyText.LIKED -> stringResource(Res.string.shell_why_liked, s)
        WhyText.PLAYED -> stringResource(Res.string.shell_why_played, s)
        WhyText.SIMILAR -> stringResource(Res.string.shell_why_similar, s)
        WhyText.FANS_OF -> stringResource(Res.string.shell_why_fans_of, s)
        WhyText.TASTE_WITH -> stringResource(Res.string.shell_why_taste_with, s)
        WhyText.TASTE -> stringResource(Res.string.shell_why_taste)
        WhyText.FRESH_FROM -> stringResource(Res.string.shell_why_fresh_from, s)
        WhyText.REDISCOVER -> stringResource(Res.string.shell_why_rediscover, line.days ?: 0)
        WhyText.PICKED -> stringResource(Res.string.shell_why_picked, s)
    }
}

/**
 * The lime line under a song's title saying why Turtle added it ("ADDED BY TURTLE · LIKE X"), for Smart
 * Shuffle, radio and Turtle mix songs; with [infinity], an Infinity Mix song's own reason otherwise.
 */
@Composable
internal fun TurtleWhyLabel(
    songId: String,
    modifier: Modifier = Modifier,
    infinity: Boolean = true,
    color: Color = Shell.colors.accent,
) {
    val whys by TurtleBridge.songWhys.collectAsState()
    // Always the current queue's: the map is replaced whenever a new queue begins.
    val text = whys[songId]?.let { whyText(it) }
    if (text != null) {
        IndexLabel(text, modifier, color = color)
    } else if (infinity) {
        InfinityWhyLabel(songId, modifier, color)
    }
}

/** "Not for this reason" from the queue or the More menu, outliving the surface that asked. */
internal object ShellWhy {
    private val scope = MainScope()

    /**
     * Turtle stops adding songs for [why]'s reason (listed on the Hidden page as [title]), and the upcoming
     * songs it added for that reason leave the queue at once. A snackbar says how many, with Undo.
     */
    fun notForReason(
        controller: PlaybackController,
        editor: ShellQueueEditor?,
        why: SongWhy,
        title: String,
    ) {
        val reason = why.reason ?: return
        val state = controller.state.value
        val indices = upcomingForReason(state.queue, state.currentQueueIndex, TurtleBridge.songWhys.value, reason.key)
        // Settle the last undo first: the platforms keep one pending queue undo at a time.
        ShellSnackbar.dismiss()
        val undo =
            when {
                indices.isEmpty() -> null
                editor != null -> editor.remove(indices)
                else -> {
                    ShellQueue.remove(controller, indices)
                    null
                }
            }
        val applied = scope.async { TurtleBridge.notForReason(reason, title) }
        scope.launch {
            // An editor that refused took nothing out, so the message must not count its songs.
            val n = if (editor != null && undo == null) 0 else indices.size
            val message = if (n == 0) getString(Res.string.shell_why_done_none) else getPluralString(Res.plurals.shell_why_done, n, n)
            ShellSnackbar.show(
                message, getString(Res.string.shell_undo),
                onAction = {
                    undo?.restore?.invoke()
                    // Only a reason this tap dismissed comes back: one dismissed before stays.
                    scope.launch { if (applied.await()) TurtleBridge.undoNotForReason(reason) }
                },
                onDismiss = undo?.discard,
            )
        }
    }
}
