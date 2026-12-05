package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.TasteClustersState
import app.turtleplayer.bridge.TasteClustersStatus
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_taste_done_clear
import app.turtleplayer.ui.generated.resources.shell_taste_done_clear_up_next
import app.turtleplayer.ui.generated.resources.shell_taste_done_less
import app.turtleplayer.ui.generated.resources.shell_taste_done_less_up_next
import app.turtleplayer.ui.generated.resources.shell_taste_done_more
import app.turtleplayer.ui.generated.resources.shell_taste_done_more_up_next
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Your taste's chips and what the page says: a tap toggles, the confirmation names what was re-mixed. */
class TasteSteerTest {
    @Test
    fun tappingTheLitChipClearsAndTheOtherSwitches() {
        assertEquals(ClusterSteer.NONE, nextSteer(ClusterSteer.MORE, ClusterSteer.MORE))
        assertEquals(ClusterSteer.NONE, nextSteer(ClusterSteer.LESS, ClusterSteer.LESS))
        assertEquals(ClusterSteer.LESS, nextSteer(ClusterSteer.NONE, ClusterSteer.LESS))
        assertEquals(ClusterSteer.MORE, nextSteer(ClusterSteer.LESS, ClusterSteer.MORE))
    }

    @Test
    fun theConfirmationMentionsUpNextOnlyWhenTheMixWasReMixed() {
        assertEquals(Res.string.shell_taste_done_more, steerDone(ClusterSteer.MORE, upNext = false))
        assertEquals(Res.string.shell_taste_done_more_up_next, steerDone(ClusterSteer.MORE, upNext = true))
        assertEquals(Res.string.shell_taste_done_less, steerDone(ClusterSteer.LESS, upNext = false))
        assertEquals(Res.string.shell_taste_done_less_up_next, steerDone(ClusterSteer.LESS, upNext = true))
        assertEquals(Res.string.shell_taste_done_clear, steerDone(ClusterSteer.NONE, upNext = false))
        assertEquals(Res.string.shell_taste_done_clear_up_next, steerDone(ClusterSteer.NONE, upNext = true))
    }

    @Test
    fun thinHistoryIsSaidWithItsNumbers() {
        assertEquals(
            TasteNote(TasteNoteKind.FEW_PLAYS, 12, 50),
            tasteNote(TasteClustersState(TasteClustersStatus.FEW_PLAYS, finishedPlays = 12, playsNeeded = 50)),
        )
        assertEquals(
            TasteNote(TasteNoteKind.NO_LINKS),
            tasteNote(TasteClustersState(TasteClustersStatus.NO_LINKS, finishedPlays = 80, playsNeeded = 50)),
        )
        assertEquals(
            TasteNote(TasteNoteKind.LEARNING, 30, 50),
            tasteNote(TasteClustersState(TasteClustersStatus.READY, finishedPlays = 30, playsNeeded = 50)),
        )
        assertNull(tasteNote(TasteClustersState(TasteClustersStatus.READY, finishedPlays = 300, playsNeeded = 50)))
        assertNull(tasteNote(TasteClustersState(TasteClustersStatus.LOADING)))
        assertNull(tasteNote(TasteClustersState(TasteClustersStatus.UNAVAILABLE)))
    }

    @Test
    fun labelsFillTheirNumbersAndNames() {
        val labels =
            TasteLabels(
                title = "Your taste", listeningNote = "", more = "More of this", less = "Less of this", moreOn = "", lessOn = "",
                remixing = "", noLinks = "No links", failed = "", undo = "Undo", fallback = "A taste corner",
                share = "%1\$d% of your taste",
                moreDesc = "More of \u0001", lessDesc = "Less of \u0001",
                learning = "Still learning: \u0001 of \u0002", fewPlays = "Has \u0001 of the \u0002",
                done = mapOf(Res.string.shell_taste_done_less to "Less of \u0001. Made for you re-mixed."),
            )
        assertEquals("37% of your taste", labels.share(37))
        assertEquals("More of Radiohead, Portishead", labels.moreDesc("Radiohead, Portishead"))
        assertEquals("Has 12 of the 50", labels.note(TasteNote(TasteNoteKind.FEW_PLAYS, 12, 50)))
        assertEquals("No links", labels.note(TasteNote(TasteNoteKind.NO_LINKS)))
        assertEquals("Less of Massive Attack. Made for you re-mixed.", labels.done(Res.string.shell_taste_done_less, "Massive Attack"))
    }
}
