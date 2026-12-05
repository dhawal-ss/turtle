package app.turtleplayer.taste

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** More of this and Less of this on a taste cluster: they replace each other, and Less can be taken back. */
class ClusterSteerTest {
    private val corner = floatArrayOf(1f, 0f, 0f)

    // Close to [corner] (cosine about 0.995): the same cluster after a rebuild moved it a little.
    private val drifted = floatArrayOf(1f, 0.1f, 0f)
    private val elsewhere = floatArrayOf(0f, 1f, 0f)

    @Test
    fun moreThenLessLeavesOnlyLess() {
        val c = UserControls().steer(corner, ClusterSteer.MORE).steer(corner, ClusterSteer.LESS)
        assertEquals(listOf(ClusterAnchor.of(corner)), c.mutedClusters)
        assertEquals(emptyList(), c.boostedClusters)
        assertEquals(ClusterSteer.LESS, c.steerOf(corner))
        assertEquals(ClusterSteer.LESS, c.steerOf(drifted))
    }

    @Test
    fun lessThenMoreLeavesOnlyMore() {
        val c = UserControls().steer(corner, ClusterSteer.LESS).steer(drifted, ClusterSteer.MORE)
        assertEquals(emptyList(), c.mutedClusters, "the drifted cluster is the same corner")
        assertEquals(listOf(ClusterAnchor.of(drifted)), c.boostedClusters)
        assertEquals(ClusterSteer.MORE, c.steerOf(corner))
    }

    @Test
    fun noneClearsBothAndRepeatingASteerKeepsOneAnchor() {
        val twice = UserControls().steer(corner, ClusterSteer.MORE).steer(corner, ClusterSteer.MORE)
        assertEquals(1, twice.boostedClusters.size)
        val cleared = twice.steer(corner, ClusterSteer.NONE)
        assertEquals(UserControls(), cleared)
        assertEquals(ClusterSteer.NONE, cleared.steerOf(corner))
    }

    @Test
    fun anUnrelatedCornerKeepsItsSteer() {
        val c =
            UserControls()
                .steer(elsewhere, ClusterSteer.LESS)
                .steer(corner, ClusterSteer.MORE)
                .steer(corner, ClusterSteer.LESS)
                .steer(corner, ClusterSteer.NONE)
        assertEquals(listOf(ClusterAnchor.of(elsewhere)), c.mutedClusters)
        assertEquals(ClusterSteer.LESS, c.steerOf(elsewhere))
        assertEquals(ClusterSteer.NONE, c.steerOf(corner))
    }

    @Test
    fun lessIsListedAsHiddenAndUndoTakesItBack() {
        val t = TrackKey("yt:t")
        val c =
            UserControls(lessLikeThisTracks = setOf(t), mutedArtists = setOf(ArtistKey("m")), suppressedReasons = setOf("mix:x"))
                .steer(corner, ClusterSteer.LESS)
                .steer(elsewhere, ClusterSteer.LESS)
        val a = ClusterAnchor.of(corner)
        val b = ClusterAnchor.of(elsewhere)
        assertEquals(
            listOf(Hidden.Track(t, null), Hidden.Artist(ArtistKey("m")), Hidden.Shelf("mix:x"), Hidden.Cluster(a), Hidden.Cluster(b)),
            c.hidden(),
        )
        val undone = c.undo(Hidden.Cluster(a))
        assertEquals(listOf(b), undone.mutedClusters)
        assertEquals(ClusterSteer.NONE, undone.steerOf(corner))
        // A boost is not hidden, so it is never listed.
        assertTrue(UserControls().steer(corner, ClusterSteer.MORE).hidden().isEmpty())
    }

    @Test
    fun steersSurviveTheSavedState() {
        val controls = UserControls().steer(corner, ClusterSteer.LESS).steer(elsewhere, ClusterSteer.MORE)
        val back = TasteState.decode(TasteState(controls).encode())?.controls
        assertEquals(controls.mutedClusters, back?.mutedClusters)
        assertEquals(controls.boostedClusters, back?.boostedClusters)
        assertEquals(ClusterSteer.LESS, back?.steerOf(corner))
        assertEquals(ClusterSteer.MORE, back?.steerOf(elsewhere))
    }
}
