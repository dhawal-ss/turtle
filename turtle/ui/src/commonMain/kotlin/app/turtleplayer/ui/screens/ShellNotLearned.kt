package app.turtleplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.HomeMenuLatch
import app.turtleplayer.bridge.NotLearnedEntry
import app.turtleplayer.bridge.NotLearnedKind
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_learn_again
import app.turtleplayer.ui.generated.resources.shell_learn_failed
import app.turtleplayer.ui.generated.resources.shell_learn_note
import app.turtleplayer.ui.generated.resources.shell_learn_off_playlist
import app.turtleplayer.ui.generated.resources.shell_learn_off_playlist_done
import app.turtleplayer.ui.generated.resources.shell_learn_off_song
import app.turtleplayer.ui.generated.resources.shell_learn_off_song_done
import app.turtleplayer.ui.generated.resources.shell_learn_on_done
import app.turtleplayer.ui.generated.resources.shell_learn_on_playlist
import app.turtleplayer.ui.generated.resources.shell_learn_on_song
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_empty
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_playlist_none
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_playlists
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_plays
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_songs
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_undo_a11y
import app.turtleplayer.ui.generated.resources.shell_undo
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/*
 * "Don't learn from this" (differentiation-06): a playlist or a song left out of Turtle's taste, its
 * plays kept in history. Offered in the playlist page's More menu, song menus on playlist and album
 * pages, and Now Playing's More sheet; listed in Settings > Recommendations > Taste history.
 */

/** What "Don't learn from this" is offered for. */
internal sealed interface LearnTarget {
    /** The title of the menu it belongs to (upstream's menu header). */
    val title: String
    val kind: NotLearnedKind

    /** The key the choice is stored under ([NotLearnedEntry.key]). */
    fun key(): String

    data class Song(
        val song: SongItem,
    ) : LearnTarget {
        override val title get() = song.title
        override val kind get() = NotLearnedKind.SONG

        override fun key() = TurtleBridge.learnSongKey(song)
    }

    data class Playlist(
        val id: String,
        override val title: String,
        val thumbnail: String?,
    ) : LearnTarget {
        override val kind get() = NotLearnedKind.PLAYLIST

        override fun key() = TurtleBridge.learnPlaylistKey(id)
    }
}

/** Which song or playlist the menu about to open belongs to, so its header offers "Don't learn from this" for it only. */
internal class LearnMenuLatch(
    private val nowMs: () -> Long,
    private val windowMs: Long = HomeMenuLatch.WINDOW_MS,
) {
    private class Armed(
        val target: LearnTarget,
        val atMs: Long,
    )

    @Volatile
    private var armed: Armed? = null

    fun arm(target: LearnTarget) {
        armed = Armed(target, nowMs())
    }

    fun disarm() {
        armed = null
    }

    /** The armed target if a menu titled [title] opens within the window; consumed either way, so no later menu gets it. */
    fun claim(title: String): LearnTarget? {
        val a = armed ?: return null
        armed = null
        return a.target.takeIf { it.title == title && nowMs() - a.atMs <= windowMs }
    }
}

/** The latch Shell's pages arm before opening upstream's menus. */
internal object ShellLearnMenu {
    private val origin = TimeSource.Monotonic.markNow()
    private val latch = LearnMenuLatch({ origin.elapsedNow().inWholeMilliseconds })

    fun arm(target: LearnTarget) = latch.arm(target)

    fun disarm() = latch.disarm()

    fun claim(title: String): LearnTarget? = latch.claim(title)
}

/** The snackbar texts, read during composition so a tap needs no composition. */
internal class LearnTexts(
    val undo: String,
    val playlistDone: String,
    val againDone: String,
    val failed: String,
)

@Composable
internal fun rememberLearnTexts(): LearnTexts =
    LearnTexts(
        undo = stringResource(Res.string.shell_undo),
        playlistDone = stringResource(Res.string.shell_learn_off_playlist_done),
        againDone = stringResource(Res.string.shell_learn_on_done),
        failed = stringResource(Res.string.shell_learn_failed),
    )

/** Stops or restarts learning, then says so with the plays left out and an Undo. */
internal object ShellLearn {
    // Outlives the menu or page: the change must finish after what started it has closed.
    private val scope = MainScope()

    fun stop(
        target: LearnTarget,
        texts: LearnTexts,
    ) {
        scope.launch {
            val count =
                when (target) {
                    is LearnTarget.Song -> TurtleBridge.dontLearnFromSong(target.song)
                    is LearnTarget.Playlist -> TurtleBridge.dontLearnFromPlaylist(target.id, target.title, target.thumbnail)
                }
            if (count == null) {
                ShellSnackbar.show(texts.failed)
                return@launch
            }
            val message =
                when (target) {
                    is LearnTarget.Song -> getPluralString(Res.plurals.shell_learn_off_song_done, count, count)
                    is LearnTarget.Playlist -> texts.playlistDone
                }
            val entry = NotLearnedEntry(target.kind, target.key(), target.title)
            ShellSnackbar.show(message, texts.undo, onAction = { again(entry, texts) })
        }
    }

    fun again(
        entry: NotLearnedEntry,
        texts: LearnTexts,
    ) {
        scope.launch { ShellSnackbar.show(if (TurtleBridge.learnAgain(entry)) texts.againDone else texts.failed) }
    }
}

/** True when [entries] leave out [kind] [key]. */
internal fun isNotLearned(
    entries: List<NotLearnedEntry>,
    kind: NotLearnedKind,
    key: String,
): Boolean = entries.any { it.kind == kind && it.key == key }

/** [entries] split into playlists and songs, each in the order given (newest first). */
internal fun notLearnedGroups(entries: List<NotLearnedEntry>): Pair<List<NotLearnedEntry>, List<NotLearnedEntry>> =
    entries.partition { it.kind == NotLearnedKind.PLAYLIST }

/** Inside Shell's menu header: "Don't learn from this" for the song or playlist this menu was opened for; nothing for any other menu. */
@Composable
internal fun LearnMenuRow(
    title: String,
    popup: Boolean,
) {
    val target = remember(title) { ShellLearnMenu.claim(title) } ?: return
    val c = Shell.colors
    val entries by TurtleBridge.notLearned.collectAsState()
    val key = remember(target) { target.key() }
    // Whether it was left out when tapped: the label stays as it was, so the row does not flip under the finger.
    var tappedWhileExcluded by remember(target) { mutableStateOf<Boolean?>(null) }
    val excluded = tappedWhileExcluded ?: isNotLearned(entries, target.kind, key)
    val done = tappedWhileExcluded != null
    val texts = rememberLearnTexts()
    val (source, hovered) = rememberHover()
    val shape = RoundedCornerShape(if (popup) 6.dp else 0.dp)
    val bg by animateColorAsState(if (hovered && !done) c.ink.copy(alpha = 0.07f) else Color.Transparent, ShellMotion.emphasized())
    val label =
        stringResource(
            when (target) {
                is LearnTarget.Song -> if (excluded) Res.string.shell_learn_on_song else Res.string.shell_learn_off_song
                is LearnTarget.Playlist -> if (excluded) Res.string.shell_learn_on_playlist else Res.string.shell_learn_off_playlist
            },
        )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = if (popup) 4.dp else 20.dp)
            .heightIn(min = if (popup) 40.dp else 54.dp)
            .clip(shape)
            .background(bg)
            .hoverable(source)
            .then(
                if (done) {
                    Modifier
                } else {
                    Modifier.shellPressable(
                        {
                            tappedWhileExcluded = excluded
                            if (excluded) {
                                ShellLearn.again(NotLearnedEntry(target.kind, key, target.title), texts)
                            } else {
                                ShellLearn.stop(target, texts)
                            }
                        },
                        label = label,
                        focusShape = shape,
                    )
                },
            ).padding(horizontal = if (popup) 8.dp else 0.dp, vertical = if (popup) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(if (done) Glyphs.Check else Glyphs.History, if (done) c.accent else c.ink2, if (popup) 18.dp else 22.dp)
        Spacer(Modifier.width(if (popup) 12.dp else 16.dp))
        Text(
            label,
            style = if (popup) Shell.type.label.copy(fontSize = 14.sp) else Shell.type.body,
            color = if (done) c.ink2 else c.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Under a playlist's header while Turtle isn't learning from it: says so, with "Learn again". Nothing otherwise. */
@Composable
internal fun NotLearnedNote(playlistId: String) {
    val entries by TurtleBridge.notLearned.collectAsState()
    val key = remember(playlistId) { TurtleBridge.learnPlaylistKey(playlistId) }
    val entry = entries.firstOrNull { it.kind == NotLearnedKind.PLAYLIST && it.key == key } ?: return
    val c = Shell.colors
    val texts = rememberLearnTexts()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Glyphs.History, c.ink2, 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(Res.string.shell_learn_note), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        LearnAgainPill(stringResource(Res.string.shell_learn_again), stringResource(Res.string.shell_set_not_learned_undo_a11y, entry.title)) {
            ShellLearn.again(entry, texts)
        }
    }
}

/** Settings' "Not learning from": each playlist and song Turtle leaves out, with what it covers and "Learn again". */
@Composable
internal fun NotLearnedList() {
    val c = Shell.colors
    val entries by TurtleBridge.notLearned.collectAsState()
    if (entries.isEmpty()) {
        Text(
            stringResource(Res.string.shell_set_not_learned_empty),
            style = Shell.type.bodySmall,
            color = c.ink2,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        return
    }
    val (playlists, songs) = notLearnedGroups(entries)
    val texts = rememberLearnTexts()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        listOf(
            stringResource(Res.string.shell_set_not_learned_playlists) to playlists,
            stringResource(Res.string.shell_set_not_learned_songs) to songs,
        ).forEach { (title, rows) ->
            if (rows.isEmpty()) return@forEach
            Text(
                title,
                style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold),
                color = c.ink2,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            rows.forEach { entry -> NotLearnedRow(entry, texts) }
        }
    }
}

@Composable
private fun NotLearnedRow(
    entry: NotLearnedEntry,
    texts: LearnTexts,
) {
    val c = Shell.colors
    val shape = RoundedCornerShape(6.dp)
    val leftOut = entry.leftOut
    val count =
        when {
            leftOut == null -> null
            leftOut == 0 && entry.kind == NotLearnedKind.PLAYLIST -> stringResource(Res.string.shell_set_not_learned_playlist_none)
            else -> pluralStringResource(Res.plurals.shell_set_not_learned_plays, leftOut, leftOut)
        }
    val subtitle = listOfNotNull(entry.subtitle, count).joinToString(" • ").ifEmpty { null }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumbnail = entry.thumbnail
        if (thumbnail != null) {
            ShellArt(thumbnail, Modifier.size(40.dp), shape = shape)
        } else {
            Box(Modifier.size(40.dp).clip(shape).background(c.surface3), contentAlignment = Alignment.Center) {
                Glyph(Glyphs.History, c.ink2, 18.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, style = Shell.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(12.dp))
        LearnAgainPill(stringResource(Res.string.shell_learn_again), stringResource(Res.string.shell_set_not_learned_undo_a11y, entry.title)) {
            ShellLearn.again(entry, texts)
        }
    }
}

/** The Hidden page's "Show again" pill, inside a 48 dp touch target. */
@Composable
internal fun LearnAgainPill(
    text: String,
    label: String,
    onClick: () -> Unit,
) {
    val c = Shell.colors
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).shellPressable(onClick, label = label, focusShape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold),
            color = c.ink,
            modifier = Modifier.clip(CircleShape).background(c.surface2).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
