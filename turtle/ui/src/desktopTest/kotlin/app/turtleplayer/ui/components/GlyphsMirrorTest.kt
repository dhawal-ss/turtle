package app.turtleplayer.ui.components

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Arrows that point along the reading direction flip in RTL; playback controls keep their shape. */
class GlyphsMirrorTest {
    @Test
    fun directionalArrowsMirror() {
        listOf(Glyphs.ArrowLeft, Glyphs.ArrowRight, Glyphs.ChevronRight).forEach {
            assertTrue(it.autoMirror, "${it.name} does not mirror in RTL")
        }
    }

    @Test
    fun playbackGlyphsDoNotMirror() {
        listOf(Glyphs.SkipBack, Glyphs.SkipForward, Glyphs.Play, Glyphs.Previous, Glyphs.Next, Glyphs.Queue).forEach {
            assertFalse(it.autoMirror, "${it.name} mirrors in RTL")
        }
    }
}
