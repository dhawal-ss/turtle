package app.turtleplayer.ui.screens

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.ui.components.FittedText
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.ui.components.tvFocusRing
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_theme_body
import app.turtleplayer.ui.generated.resources.shell_theme_open
import app.turtleplayer.ui.generated.resources.shell_theme_title
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPalette
import app.turtleplayer.ui.theme.ShellPalettes
import app.turtleplayer.ui.theme.ShellTheme
import org.jetbrains.compose.resources.stringResource

/** Whether the theme sheet is open (opened from Home's palette button). */
internal object ShellAppearance {
    var open by mutableStateOf(false)
}

/**
 * The palette button for a phone's Home top bar, beside History and the account (HOOKS.md #73).
 * Desktop has no such bar and keeps the button beside Home's filter chips.
 */
internal fun themeTopBarAction(): com.metrolist.shared.turtle.TopBarActionSlot =
    com.metrolist.shared.turtle.TopBarActionSlot(
        icon = Glyphs.Palette,
        label = { stringResource(Res.string.shell_theme_open) },
        modifier = { themeButtonOnTv() },
        onClick = { ShellAppearance.open = true },
    )

/**
 * On a TV the palette button is the way into the top bar: Up from the top of Home lands on it, Down
 * goes back to where Home was, Left to the rail. It wears Shell's focus ring; upstream's button has
 * no mark a couch can see.
 */
@Composable
private fun themeButtonOnTv(): Modifier {
    if (!isTv()) return Modifier
    var focused by remember { mutableStateOf(false) }
    val ring = if (focused) Modifier.tvFocusRing(CircleShape, Shell.colors.accent, Shell.colors.ground) else Modifier
    return Modifier
        .focusRequester(ShellTv.topBar)
        .focusProperties {
            down = ShellTv.page?.focus ?: FocusRequester.Default
            left = if (ShellTv.railShown) ShellTv.rail else FocusRequester.Default
        }
        .onFocusChanged { focused = it.isFocused }
        .then(ring)
}

/** Spicetify-style colour schemes: pick one and the whole app re-skins at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShellThemeSheet() = ShellTheme {
    val c = Shell.colors
    val close = { ShellAppearance.open = false }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            ShellBottomSheet(visible = true, onDismiss = close) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Text(stringResource(Res.string.shell_theme_title), style = Shell.type.headline.copy(fontSize = Shell.type.headline.fontSize * 0.85f), color = c.ink)
                    Text(stringResource(Res.string.shell_theme_body), style = Shell.type.bodySmall, color = c.ink2)
                    Spacer(Modifier.height(16.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                        ShellPalettes.all.forEach { p -> Swatch(p, p.id == ShellPalettes.selected.id) { ShellPalettes.choose(p) } }
                    }
                }
            }
        }
    }
}

/** A palette preview: its ground and surfaces, an ink line and its accent. */
@Composable
internal fun Swatch(p: ShellPalette, selected: Boolean, onClick: () -> Unit) {
    val c = Shell.colors
    val k = p.colors
    val ring by animateDpAsState(if (selected) 2.dp else 1.dp, ShellMotion.emphasized())
    val shape = RoundedCornerShape(10.dp)
    val name = stringResource(p.name)
    Column(
        Modifier.width(104.dp).clip(shape).border(ring, if (selected) c.accent else c.hairline, shape)
            .shellPressable(onClick, label = name, focusShape = shape),
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp).background(k.ground).padding(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.width(56.dp).height(6.dp).clip(CircleShape).background(k.ink))
                Box(Modifier.width(38.dp).height(6.dp).clip(CircleShape).background(k.ink2))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(k.surface2))
                    Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(k.surface3))
                }
            }
            val accent = if (p.dynamic) Brush.sweepGradient(listOf(Color(0xFFFF6B6B), Color(0xFFFFD166), Color(0xFF06D6A0), Color(0xFF4CC9F0), Color(0xFFB388FF), Color(0xFFFF6B6B))) else Brush.linearGradient(listOf(k.accent, k.accent))
            Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                if (selected) Glyph(Glyphs.Check, if (p.dynamic) Color.White else k.onAccent, 12.dp)
            }
        }
        // Large text gets two lines, and every card the room for them, so a row's cards stay the same height.
        val density = LocalDensity.current
        val lines = if (density.fontScale > 1f) 2 else 1
        val style = Shell.type.bodySmall
        FittedText(
            name, style = style.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) c.ink else c.ink2, maxLines = lines,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp).then(if (lines > 1) Modifier.heightIn(min = with(density) { style.lineHeight.toDp() } * lines) else Modifier),
        )
    }
}
