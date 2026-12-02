package app.turtleplayer.ui.screens

import androidx.compose.ui.graphics.Color
import app.turtleplayer.ui.theme.READABLE_CONTRAST
import app.turtleplayer.ui.theme.contrast
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The genre tiles on Explore and Search and Home's mix cards draw white labels; every tint must keep them readable. */
class GenreTintContrastTest {
    @Test
    fun exploreTilesReadAtRestAndOnHover() {
        GenreTints.forEach { tint ->
            assertTrue(contrast(Color.White, tint) >= READABLE_CONTRAST, "label on $tint reads at ${contrast(Color.White, tint)}")
            val hover = genreHoverTint(tint)
            assertTrue(contrast(Color.White, hover) >= READABLE_CONTRAST, "label on hovered $tint reads at ${contrast(Color.White, hover)}")
        }
    }

    @Test
    fun searchTilesRead() {
        GENRE_TINTS.forEach { tint ->
            assertTrue(contrast(Color.White, tint) >= READABLE_CONTRAST, "label on $tint reads at ${contrast(Color.White, tint)}")
        }
    }

    /** Home's "Made for you" cards draw white titles on these until the artwork loads. */
    @Test
    fun mixCardTitlesRead() {
        MIX_TINTS.forEach { tint ->
            assertTrue(contrast(Color.White, tint) >= READABLE_CONTRAST, "title on $tint reads at ${contrast(Color.White, tint)}")
        }
        assertEquals(MIX_TINTS.size, MIX_TINTS.distinct().size)
    }

    @Test
    fun darkenedTintsStayDistinct() {
        // genreTint relies on every entry differing, so no tile matches its neighbours.
        assertEquals(GenreTints.size, GenreTints.distinct().size)
    }
}
