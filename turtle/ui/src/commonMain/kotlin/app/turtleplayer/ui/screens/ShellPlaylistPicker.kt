package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.rememberHover
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_lib_clear_search
import app.turtleplayer.ui.generated.resources.shell_pick_add
import app.turtleplayer.ui.generated.resources.shell_pick_added
import app.turtleplayer.ui.generated.resources.shell_pick_already
import app.turtleplayer.ui.generated.resources.shell_pick_count
import app.turtleplayer.ui.generated.resources.shell_pick_create
import app.turtleplayer.ui.generated.resources.shell_pick_failed
import app.turtleplayer.ui.generated.resources.shell_pick_filter
import app.turtleplayer.ui.generated.resources.shell_pick_filter_none
import app.turtleplayer.ui.generated.resources.shell_pick_none
import app.turtleplayer.ui.generated.resources.shell_pick_row_failed
import app.turtleplayer.ui.generated.resources.shell_pick_title
import app.turtleplayer.ui.generated.resources.shell_pick_songs
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.turtle.PickerPlaylist
import com.metrolist.shared.turtle.PlaylistPickerSlot
import org.jetbrains.compose.resources.stringResource

/**
 * Shell's "Add to playlist" (turtle/HOOKS.md #33): upstream's workflow (selection, YouTube sync,
 * duplicates, create) drawn as a Shell sheet. Tick playlists, then Add; ones that already hold the
 * song say so.
 */
@Composable
fun ShellPlaylistPicker(slot: PlaylistPickerSlot) = ShellTheme {
    Dialog(onDismissRequest = { if (!slot.busy) slot.onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            ShellBottomSheet(visible = true, onDismiss = { if (!slot.busy) slot.onDismiss() }) { PickerContent(slot) }
        }
    }
}

@Composable
private fun PickerContent(slot: PlaylistPickerSlot) {
    val c = Shell.colors
    val song = slot.songs.firstOrNull()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.shell_pick_title), style = Shell.type.headline.copy(fontSize = Shell.type.headline.fontSize * 0.85f), color = c.ink, modifier = Modifier.weight(1f))
        if (song != null) ShellArt(song.thumbnail, Modifier.size(40.dp), shape = RoundedCornerShape(4.dp))
    }
    if (slot.songs.size > 1) IndexLabel(stringResource(Res.string.shell_pick_count, slot.songs.size), Modifier.padding(horizontal = 8.dp))
    // New playlist first, as in Spotify.
    PickerRow(
        title = stringResource(Res.string.shell_pick_create),
        subtitle = null,
        art = { Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(c.surface3), contentAlignment = Alignment.Center) { Glyph(Glyphs.Add, c.ink, 22.dp) } },
        trailing = {},
        onClick = slot.onCreate,
    )
    // Hook #33 passes the playlists oldest first; upstream's own sheet re-sorts them (newest first by default).
    val ids = slot.playlists.map { it.id }
    val order by produceState<List<String>?>(null, ids) { value = TurtleBridge.pickerOrder(ids) ?: ids }
    var query by rememberSaveable { mutableStateOf("") }
    val rows = remember(slot.playlists, order, query) { pickerRows(slot.playlists, order, query) }
    if (showsPickerFilter(slot.playlists.size, query)) PickerFilterField(query, { query = it })
    if (slot.playlists.isEmpty()) {
        Text(stringResource(Res.string.shell_pick_none), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.padding(12.dp))
    } else if (rows.isEmpty() && query.isNotBlank()) {
        Text(stringResource(Res.string.shell_pick_filter_none, query.trim()), style = Shell.type.bodySmall, color = c.ink2, modifier = Modifier.padding(12.dp))
    }
    // Drawn once the order is known, so the list never visibly re-sorts on open.
    if (order != null) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            items(rows, key = { it.id }) { p -> PlaylistChoiceRow(p, slot) }
        }
    }
    if (slot.failed) Text(stringResource(Res.string.shell_pick_failed), style = Shell.type.bodySmall, color = c.danger, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    val canAdd = slot.selectedIds.isNotEmpty() && !slot.busy
    val bg by animateColorAsState(if (canAdd) c.accent else c.surface3, ShellMotion.emphasized())
    val fg by animateColorAsState(if (canAdd) c.onAccent else c.ink2, ShellMotion.emphasized())
    Box(
        Modifier.padding(horizontal = 8.dp, vertical = 12.dp).fillMaxWidth().height(52.dp)
            .shellPressable({ if (canAdd) slot.onAdd() }, focusShape = CircleShape)
            .drawBehind { drawRoundRect(bg, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(slot.busy, transitionSpec = { fadeIn(ShellMotion.emphasized()) togetherWith fadeOut(ShellMotion.exit()) }) { busy ->
            if (busy) app.turtleplayer.ui.components.Equalizer(color = fg, height = 14.dp)
            else Text(stringResource(Res.string.shell_pick_add), style = Shell.type.body.copy(fontWeight = FontWeight.Bold), color = fg)
        }
    }
}

@Composable
private fun PlaylistChoiceRow(p: PickerPlaylist, slot: PlaylistPickerSlot) {
    val c = Shell.colors
    val selected = p.id in slot.selectedIds
    val done = p.id in slot.completedIds
    // A failed playlist stays ticked: Done retries it, and tapping it drops it and its mark.
    val failed = p.id in slot.failedIds
    val subtitle = when {
        done -> stringResource(Res.string.shell_pick_added)
        failed -> stringResource(Res.string.shell_pick_row_failed)
        p.contains -> stringResource(Res.string.shell_pick_already)
        else -> pluralSongs(p.songCount)
    }
    PickerRow(
        title = p.name,
        subtitle = subtitle,
        subtitleColor = when {
            done -> c.accent
            failed -> c.danger
            else -> null
        },
        art = { ShellArt(p.thumbnail, Modifier.size(48.dp), shape = RoundedCornerShape(4.dp)) },
        trailing = { Tick(selected || done) },
        onClick = { if (!slot.busy && !done) slot.onToggle(p.id) },
        role = Role.Checkbox,
        checked = selected || done,
        enabled = !slot.busy && !done,
    )
}

/**
 * The sheet's rows: upstream's [order] (null keeps the slot's), then [query] by name. Ids missing
 * from [order] lead, in slot order: they were just created or synced, so newest, and the re-read
 * that follows places them.
 */
internal fun pickerRows(playlists: List<PickerPlaylist>, order: List<String>?, query: String): List<PickerPlaylist> {
    val ordered = if (order == null) {
        playlists
    } else {
        val position = order.withIndex().associate { it.value to it.index }
        // Stable sort: unknown ids (-1) keep their slot order ahead of the rest.
        playlists.sortedBy { position[it.id] ?: -1 }
    }
    val q = query.trim()
    return if (q.isEmpty()) ordered else ordered.filter { it.name.contains(q, ignoreCase = true) }
}

private const val FILTER_FROM = 8

/**
 * The filter field shows from [FILTER_FROM] playlists, and stays while it holds a query: a sync that
 * drops the count below must not leave the list filtered with no field to clear it.
 */
internal fun showsPickerFilter(count: Int, query: String): Boolean = count >= FILTER_FROM || query.isNotEmpty()

/** Narrows the sheet's playlists by name. No autofocus, so the keyboard doesn't open over the sheet. */
@Composable
private fun PickerFilterField(query: String, onQueryChange: (String) -> Unit) {
    val c = Shell.colors
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val ring by animateColorAsState(if (focused || query.isNotEmpty()) c.accent else c.accent.copy(alpha = 0f), ShellMotion.emphasized())
    val placeholder = stringResource(Res.string.shell_pick_filter)
    val style = Shell.type.body
    // Library search's ring: a 2 dp lime border around a 2 dp gap.
    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().border(2.dp, ring, RoundedCornerShape(10.dp)).padding(2.dp)) {
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(c.surface2).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.Search, c.ink2, 18.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(placeholder, style = style, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = style.copy(color = c.ink),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = placeholder },
                )
            }
            if (query.isNotEmpty()) {
                val (source, hovered) = rememberHover()
                val bg by animateColorAsState(if (hovered) c.surface3 else Color.Transparent, ShellMotion.emphasized())
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(bg).hoverable(source)
                        .shellPressable({ onQueryChange("") }, label = stringResource(Res.string.shell_lib_clear_search), focusShape = CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Glyph(Glyphs.Close, c.ink2, 14.dp) }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}

@Composable
private fun pluralSongs(count: Int): String =
    org.jetbrains.compose.resources.pluralStringResource(Res.plurals.shell_pick_songs, count, count)

/** Spotify's round tick: an outline that fills lime with a check. */
@Composable
private fun Tick(on: Boolean) {
    val c = Shell.colors
    val fill by animateColorAsState(if (on) c.accent else Color.Transparent, ShellMotion.emphasized())
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(fill).border(1.5.dp, if (on) Color.Transparent else c.ink2, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (on) Glyph(Glyphs.Check, c.onAccent, 13.dp) }
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String?,
    art: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
    subtitleColor: Color? = null,
    role: Role = Role.Button,
    checked: Boolean? = null,
    enabled: Boolean = true,
) {
    val c = Shell.colors
    val (source, hovered) = rememberHover()
    val bg by animateColorAsState(if (hovered) c.ink.copy(alpha = 0.06f) else Color.Transparent, ShellMotion.emphasized())
    // The label replaces the merged text, so it carries the subtitle (Added, Couldn't add, ...) too.
    val label = listOfNotNull(title, subtitle).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).background(bg).hoverable(source)
            .shellPressable(onClick, role = role, label = label)
            // TalkBack reads a checkbox's checked / not checked from its toggleable state, not from `selected`.
            .then(if (checked != null) Modifier.semantics { toggleableState = ToggleableState(checked) } else Modifier)
            .then(if (!enabled) Modifier.semantics { disabled() } else Modifier)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        art()
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = Shell.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Shell.type.bodySmall, color = subtitleColor ?: c.ink2, maxLines = 1)
        }
        trailing()
    }
}
