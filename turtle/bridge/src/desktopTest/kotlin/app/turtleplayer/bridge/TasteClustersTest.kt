package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.taste.ClusterAnchor
import app.turtleplayer.taste.ClusterSteer
import app.turtleplayer.taste.SkipStats
import app.turtleplayer.taste.TasteCluster
import app.turtleplayer.taste.TasteProfile
import app.turtleplayer.taste.TrackStats
import app.turtleplayer.taste.UserControls
import app.turtleplayer.taste.steer
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Your taste page's mapping from the engine's profile: what it shows, and what it says with thin history. */
class TasteClustersTest {
    private fun axis(i: Int) = FloatArray(8).also { it[i] = 1f }

    private fun track(id: String) =
        TrackStats(
            meta = TrackMeta(TrackKey.youtube(id), "Song $id", listOf("Artist $id"), youtubeId = id),
            affinity = 1.0, plays = 3, finishes = 3, quickSkips = 0, likes = 0, replays = 0, lessLikeThis = false,
            firstPlayedMs = 0, lastPlayedMs = 0,
        )

    private fun cluster(
        id: Int,
        weight: Double,
        members: List<String>,
        artists: List<String> = listOf("a$id", "b$id", "c$id", "d$id"),
    ) = TasteCluster(id, axis(id % 8), weight, members.map { TrackKey.youtube(it) }, artists.map { ArtistKey(it) }, SkipStats())

    private fun profile(
        clusters: List<TasteCluster>,
        finishedPlays: Int,
        tracks: List<String> = emptyList(),
    ) = TasteProfile(0, tracks.associate { TrackKey.youtube(it) to track(it) }, emptyMap(), emptyMap(), emptyList(), clusters, null, null, finishedPlays)

    private suspend fun shown(
        p: TasteProfile,
        controls: UserControls = UserControls(),
        playsNeeded: Int = 50,
    ) = tasteClustersOf(
        p,
        controls,
        playsNeeded,
        artistName = { it.value.uppercase() },
        sample = { key -> p.track(key)?.meta?.let { TasteSample(it.youtubeId, it.title, it.primaryArtist, null) } },
    )

    @Test
    fun coldStartPseudoClustersAreNotShownAndTheListIsCappedAtSix() =
        runTest {
            val real = (0 until 7).map { cluster(it, 0.1, listOf("t$it")) }
            // Cold start's pseudo-clusters: the onboarding picks, with no members.
            val pseudo = listOf(cluster(7, 0.5, emptyList()))
            val (state, byKey) = shown(profile(pseudo + real, finishedPlays = 300))
            assertEquals(TasteClustersStatus.READY, state.status)
            assertEquals(MAX_CLUSTERS, state.clusters.size)
            assertEquals(listOf("A0", "B0", "C0"), state.clusters.first().artists, "the top three artists, by display name")
            assertTrue(state.clusters.none { it.artists.first() == "A7" })
            assertEquals(state.clusters.map { it.key }, byKey.keys.toList())
            assertEquals(real[0], byKey[state.clusters.first().key])
        }

    @Test
    fun sharesRoundAndStayOffZeroAndAHundred() =
        runTest {
            val clusters =
                listOf(
                    cluster(0, 0.996, listOf("x")),
                    cluster(1, 0.004, listOf("y")),
                    cluster(2, 0.374, listOf("z")),
                    cluster(3, 1.0, listOf("w")),
                )
            val (state, _) = shown(profile(clusters, finishedPlays = 300))
            assertEquals(listOf(99, 1, 37, 100), state.clusters.map { it.sharePercent })
            assertEquals(0, sharePercent(0.0))
        }

    @Test
    fun samplesAreTheFirstThreeKnownMembersAndTheSteerFollowsTheControls() =
        runTest {
            val c0 = cluster(0, 0.6, listOf("s1", "s2", "missing", "s4"))
            val c1 = cluster(1, 0.4, listOf("s5"))
            val controls = UserControls().steer(c0.centroid, ClusterSteer.LESS).steer(c1.centroid, ClusterSteer.MORE)
            val (state, _) = shown(profile(listOf(c0, c1), finishedPlays = 300, tracks = listOf("s1", "s2", "s4", "s5")), controls)
            // The third member is unknown to the profile, so it is left out rather than replaced.
            assertEquals(listOf("Song s1", "Song s2"), state.clusters[0].samples.map { it.title })
            assertEquals("s1", state.clusters[0].samples[0].id)
            assertEquals(listOf(ClusterSteer.LESS, ClusterSteer.MORE), state.clusters.map { it.steer })
            assertEquals(ClusterSteer.NONE, shown(profile(listOf(c0), finishedPlays = 300)).first.clusters.single().steer)
        }

    @Test
    fun thinHistoryIsNamedWithItsNumbers() =
        runTest {
            val few = shown(profile(emptyList(), finishedPlays = 12)).first
            assertEquals(TasteClustersStatus.FEW_PLAYS, few.status)
            assertEquals(12, few.finishedPlays)
            assertEquals(50, few.playsNeeded)
            assertTrue(few.learning)

            // Enough plays, but nothing linked them: only pseudo-clusters.
            val noLinks = shown(profile(listOf(cluster(0, 1.0, emptyList())), finishedPlays = 80)).first
            assertEquals(TasteClustersStatus.NO_LINKS, noLinks.status)
            assertTrue(noLinks.clusters.isEmpty())
            assertFalse(noLinks.learning)

            val early = shown(profile(listOf(cluster(0, 1.0, listOf("t"))), finishedPlays = 30)).first
            assertEquals(TasteClustersStatus.READY, early.status)
            assertTrue(early.learning)
            assertFalse(shown(profile(listOf(cluster(0, 1.0, listOf("t"))), finishedPlays = 50)).first.learning)
        }

    @Test
    fun anAnchorKeyReadsBackExactly() {
        val r = Random(42)
        val anchor = ClusterAnchor.of(FloatArray(64) { r.nextFloat() * 2 - 1 })
        assertEquals(anchor, clusterAnchorOf(anchor.hiddenKey()))
        assertNull(clusterAnchorOf(""))
        assertNull(clusterAnchorOf("0.5,abc"))
        assertNull(clusterAnchorOf("0.5,NaN"))
        assertNull(clusterAnchorOf("0.5,,0.2"))
    }
}
