package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.TurtleBackupCheck
import app.turtleplayer.bridge.TurtleBackupInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What Settings > Turtle data says about a picked backup, and how the restore confirmation reads. */
class ShellTurtleDataTest {
    private val info =
        TurtleBackupInfo(plays = 12_340, firstPlayDay = "2024-03-03", lastPlayDay = "2026-11-30", madeAtDay = "2026-12-01", schemaVersion = 8)

    @Test
    fun eachFileThatCannotBeRestoredSaysWhy() {
        assertEquals("shell_data_not_turtle", ShellTurtleData.checkMessage(TurtleBackupCheck.NotTurtle)?.key)
        assertEquals("shell_data_damaged_backup", ShellTurtleData.checkMessage(TurtleBackupCheck.Damaged)?.key)
        assertEquals("shell_data_too_new", ShellTurtleData.checkMessage(TurtleBackupCheck.TooNew(9))?.key)
        assertNull(ShellTurtleData.checkMessage(TurtleBackupCheck.Ready(info)))
    }

    @Test
    fun theConfirmationNamesTheDaysWhenAllAreKnown() {
        val (body, args) = ShellTurtleData.confirmBody(info, "12340 plays", "57 plays")
        assertEquals("shell_data_restore_confirm_body", body.key)
        assertEquals(listOf("12340 plays", "2024-03-03", "2026-11-30", "2026-12-01", "57 plays"), args)
    }

    @Test
    fun theConfirmationFallsBackToTheCountsWhenADayIsUnknown() {
        for (partial in listOf(info.copy(madeAtDay = null), info.copy(firstPlayDay = null), info.copy(lastPlayDay = null))) {
            val (body, args) = ShellTurtleData.confirmBody(partial, "12340 plays", "57 plays")
            assertEquals("shell_data_restore_confirm_body_short", body.key)
            assertEquals(listOf("12340 plays", "57 plays"), args)
        }
    }

    @Test
    fun aHugeCountStillHasAPluralQuantity() {
        assertEquals(3, ShellTurtleData.quantity(3))
        assertEquals(Int.MAX_VALUE, ShellTurtleData.quantity(Long.MAX_VALUE))
    }
}
