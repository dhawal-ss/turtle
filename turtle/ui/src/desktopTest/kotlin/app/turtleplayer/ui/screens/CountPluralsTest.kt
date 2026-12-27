package app.turtleplayer.ui.screens

import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_inf_blend_actual
import app.turtleplayer.ui.generated.resources.shell_inf_tuned
import app.turtleplayer.ui.generated.resources.shell_inf_tuned_likes
import app.turtleplayer.ui.generated.resources.shell_inf_tuned_passes
import app.turtleplayer.ui.generated.resources.shell_np_minutes
import app.turtleplayer.ui.generated.resources.shell_np_queue_left
import app.turtleplayer.ui.generated.resources.shell_set_repair_skips_on
import app.turtleplayer.ui.generated.resources.shell_set_results
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Count labels pick their plural form from the real string resources: "1 song", not "1 songs". */
class CountPluralsTest {
    private val nbsp = Char(0xA0)

    @Test
    fun queueLeftSaysOneSong() =
        runBlocking {
            assertEquals("1${nbsp}song · 3 min", getPluralString(Res.plurals.shell_np_queue_left, 1, 1, "3 min"))
            assertEquals("2${nbsp}songs · 3 min", getPluralString(Res.plurals.shell_np_queue_left, 2, 2, "3 min"))
        }

    @Test
    fun settingsSearchSaysOneResult() =
        runBlocking {
            assertEquals("1 result", getPluralString(Res.plurals.shell_set_results, 1, 1))
            assertEquals("4 results", getPluralString(Res.plurals.shell_set_results, 4, 4))
        }

    @Test
    fun infinityTuningCountsEachNounOnItsOwn() =
        runBlocking {
            val likes = getPluralString(Res.plurals.shell_inf_tuned_likes, 1, 1)
            val passes = getPluralString(Res.plurals.shell_inf_tuned_passes, 2, 2)
            assertEquals("Tuned by 1 like and 2 passes", getString(Res.string.shell_inf_tuned, likes, passes))
        }

    @Test
    fun repairSaysOneSkipIsRead() =
        runBlocking {
            val one = getPluralString(Res.plurals.shell_set_repair_skips_on, 1, 1)
            assertTrue(one.startsWith("1 skip recorded by older builds is read"), one)
            val many = getPluralString(Res.plurals.shell_set_repair_skips_on, 3, 3)
            assertTrue(many.startsWith("3 skips recorded by older builds are read"), many)
        }

    @Test
    fun sleepTimerAndBlendKeepTheirEnglish() =
        runBlocking {
            assertEquals("15 minutes", getPluralString(Res.plurals.shell_np_minutes, 15, 15))
            assertEquals("Last batch: 3 of 25 favourites", getPluralString(Res.plurals.shell_inf_blend_actual, 3, 3, 25))
        }
}
