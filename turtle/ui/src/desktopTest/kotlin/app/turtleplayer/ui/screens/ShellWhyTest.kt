package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.SongWhy
import app.turtleplayer.bridge.SongWhyMap
import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.taste.PlayPlace
import app.turtleplayer.taste.Reason
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The reason line says only what Turtle knows, and "Not for this reason" takes only what it added for that reason. */
class ShellWhyTest {
    private val t = TrackKey.youtube("t1")

    private fun shuffle(subject: String?) = SongWhy(PlayPlace.SMART_SHUFFLE, subject?.let { Reason.UpstreamRadio(t) }, subject, canDismiss = subject != null)

    private fun radio(subject: String?, newToYou: Boolean?) = SongWhy(PlayPlace.RADIO, Reason.UpstreamRadio(t), subject, newToYou = newToYou, canDismiss = false)

    private fun home(reason: Reason, subject: String? = "Song", days: Int? = null) = SongWhy(PlayPlace.HOME_TURTLE, reason, subject, sinceDays = days, canDismiss = true)

    @Test
    fun smartShuffleNamesItsSeedWhenItKnowsIt() {
        assertEquals(WhyLine(WhyText.ADDED_LIKE, "Seed"), whyLine(shuffle("Seed")))
        assertEquals(WhyLine(WhyText.ADDED), whyLine(shuffle(null)))
    }

    @Test
    fun radioCallsASongNewOnlyWhenTheProfileSaysSo() {
        assertEquals(WhyLine(WhyText.NEW_RADIO_FROM, "Seed"), whyLine(radio("Seed", true)))
        assertEquals(WhyLine(WhyText.RADIO_FROM, "Seed"), whyLine(radio("Seed", false)))
        assertEquals(WhyLine(WhyText.RADIO_FROM, "Seed"), whyLine(radio("Seed", null)))
        assertEquals(WhyLine(WhyText.NEW_RADIO), whyLine(radio(null, true)))
        assertEquals(WhyLine(WhyText.RADIO), whyLine(radio(null, null)))
    }

    @Test
    fun homeSaysLikedOnlyForALike() {
        assertEquals(WhyText.LIKED, whyLine(home(Reason.BecauseYouLiked(t)))?.text)
        assertEquals(WhyText.REPLAYED, whyLine(home(Reason.BecauseYouReplayed(t)))?.text)
        assertEquals(WhyText.PLAYED, whyLine(home(Reason.BecauseYouListened(t)))?.text)
        assertEquals(WhyText.SIMILAR, whyLine(home(Reason.SimilarTo(ArtistKey("a"))))?.text)
        assertEquals(WhyText.FANS_OF, whyLine(home(Reason.ListenersAlsoPlay(ArtistKey("a"))))?.text)
        assertEquals(WhyText.PICKED, whyLine(home(Reason.BecauseYouPicked(ArtistKey("a"))))?.text)
        assertEquals(WhyText.FRESH_FROM, whyLine(home(Reason.FreshFrom(ArtistKey("a"))))?.text)
        assertEquals(WhyText.TASTE_WITH, whyLine(home(Reason.FromYourTaste(0, listOf(ArtistKey("a")))))?.text)
        assertEquals(WhyText.TASTE, whyLine(home(Reason.FromYourTaste(0, emptyList()), subject = null))?.text)
    }

    @Test
    fun nothingIsSaidWithoutTheNameOrForAWholeMix() {
        assertNull(whyLine(home(Reason.BecauseYouReplayed(t), subject = null)))
        assertNull(whyLine(home(Reason.BecauseYouLiked(t), subject = " ")))
        assertNull(whyLine(home(Reason.OnRepeat)))
        assertNull(whyLine(home(Reason.DailyMix(0, listOf(ArtistKey("a"))))))
        assertNull(whyLine(home(Reason.NewForYou)))
    }

    @Test
    fun rediscoverCarriesItsDays() {
        assertEquals(WhyLine(WhyText.REDISCOVER, "Song", 40), whyLine(home(Reason.Rediscover(t, 0L), days = 40)))
        assertNull(whyLine(home(Reason.Rediscover(t, 0L), days = null)))
    }

    private fun song(id: String) = SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    @Test
    fun notForThisReasonTakesOnlyUpcomingSongsAddedForIt() {
        val mine = Reason.UpstreamRadio(t)
        val other = Reason.UpstreamRadio(TrackKey.youtube("t2"))
        // a, b (playing), c, d, e, f
        val queue = listOf("a", "b", "c", "d", "e", "f").map(::song)
        val whys =
            SongWhyMap(
                byId =
                    mapOf(
                        "a" to SongWhy(PlayPlace.SMART_SHUFFLE, mine, "X", canDismiss = true),
                        "b" to SongWhy(PlayPlace.SMART_SHUFFLE, mine, "X", canDismiss = true),
                        "c" to SongWhy(PlayPlace.SMART_SHUFFLE, mine, "X", canDismiss = true),
                        "d" to SongWhy(PlayPlace.SMART_SHUFFLE, other, "Y", canDismiss = true),
                        "e" to SongWhy(PlayPlace.RADIO, mine, "X", canDismiss = false),
                        "f" to SongWhy(PlayPlace.HOME_TURTLE, mine, "X", canDismiss = true),
                    ),
            )
        assertEquals(setOf(2, 5), upcomingForReason(queue, 1, whys, mine.key))
        assertEquals(setOf(3), upcomingForReason(queue, 1, whys, other.key))
        assertEquals(emptySet(), upcomingForReason(queue, 5, whys, mine.key))
    }
}
