package app.turtleplayer.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified

/**
 * Text that is drawn smaller when large text would otherwise split its longest word in the middle, or,
 * with [oneLine], would not fit on its line. It never goes below the size it has without large text, so
 * at the normal text size it is a plain Text. Pass [heading] here, not in [modifier]: with large text the
 * modifier belongs to the box round the words, and a screen reader would find a heading with nothing in it.
 */
@Composable
internal fun FittedText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    oneLine: Boolean = false,
    heading: Boolean = false,
) {
    val fontScale = LocalDensity.current.fontScale
    val lines = if (oneLine) 1 else maxLines
    val words = if (heading) Modifier.semantics { heading() } else Modifier
    if (fontScale <= 1f) {
        Text(text, style = style, color = color, maxLines = lines, overflow = overflow, modifier = modifier.then(words))
        return
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val room = constraints.maxWidth
        val fitted = remember(text, style, room, oneLine, measurer, fontScale) {
            val laid = measurer.measure(text, style).multiParagraph
            val needed = if (oneLine) laid.maxIntrinsicWidth else laid.minIntrinsicWidth
            // Letter shapes don't shrink perfectly evenly, so leave a hair to spare.
            if (needed <= room) style else style.scaled((room / needed * 0.98f).coerceAtLeast(1f / fontScale))
        }
        Text(text, style = fitted, color = color, maxLines = lines, overflow = overflow, modifier = words)
    }
}

private fun TextStyle.scaled(by: Float): TextStyle =
    copy(fontSize = fontSize * by, lineHeight = if (lineHeight.isSpecified) lineHeight * by else lineHeight)
