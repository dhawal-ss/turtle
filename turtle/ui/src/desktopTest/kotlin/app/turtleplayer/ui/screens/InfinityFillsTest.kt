package app.turtleplayer.ui.screens

import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QueueRemoval
import com.metrolist.shared.turtle.TurtleUiSlots
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A re-steer never costs the listener a song: old picks go only for new ones that are in the queue. */
class InfinityFillsTest {
    private var extras: com.metrolist.shared.turtle.DesktopPlayerExtras? = null

    /** Removal goes through the controller, as on iOS, so a test can refuse it. */
    @BeforeTest
    fun throughTheController() {
        extras = TurtleUiSlots.desktopExtras
        TurtleUiSlots.desktopExtras = null
    }

    @AfterTest
    fun putBack() {
        TurtleUiSlots.desktopExtras = extras
    }

    private fun song(id: String) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    private class Player(ids: List<SongItem>) : PlaybackController by FakePlaybackController(ids) {
        val fake = FakePlaybackController(ids)
        var takesSongs = true
        var letsGo = true
        override val state get() = fake.state

        override fun addToQueue(songs: List<SongItem>) {
            if (takesSongs) fake.update { it.copy(queue = it.queue + songs) }
        }

        override fun removeQueueItems(indices: Set<Int>): QueueRemoval? {
            if (letsGo) fake.update { s -> s.copy(queue = s.queue.filterIndexed { i, _ -> i !in indices }) }
            return QueueRemoval(emptyList(), emptyList(), 0, 0, false)
        }

        fun queue() = state.value.queue.map { it.id }

        fun setQueue(vararg songs: SongItem) = fake.update { it.copy(queue = songs.toList(), currentSong = songs[0], currentQueueIndex = 0) }
    }

    private val retracted = ArrayList<String>()

    private fun batch(vararg ids: String) =
        object : InfinityBatch {
            override val songs = ids.map(::song)

            override suspend fun commit() = songs

            override suspend fun retract(ids: Set<String>) {
                retracted += ids.sorted()
            }
        }

    /** The bridge's rule: after the current song, every mix song but the next two ("m…" ids are the mix's). */
    private fun bridgeRule(ids: List<String>, index: Int): Set<Int> =
        ids.indices.filter { it > index && ids[it].startsWith("m") }.drop(2).toSet()

    private fun fills(active: () -> Boolean = { true }, next: suspend (Int) -> InfinityBatch?) =
        InfinityFills({ active() }, { count, _ -> next(count) }, ::bridgeRule, landMs = 50, trimMs = 50)
            .also { it.reset(listOf("m0", "m1", "m2", "m3", "m4")) }

    private val opening = listOf("m0", "m1", "m2", "m3", "m4")

    private fun player(vararg ids: String = opening.toTypedArray()) = Player(ids.map(::song))

    @Test
    fun oldPicksGoOnceTheNewOnesAreQueued() = runBlocking {
        val p = player()
        assertEquals(InfinitySteer.REMIXED, fills { batch("n0", "n1") }.resteer(p, 2))
        assertEquals(listOf("m0", "m1", "m2", "n0", "n1"), p.queue())
    }

    @Test
    fun soonerSwapsOnlyMixSlotsAndLeavesThePreparedSongAndManualAddsInPlace() = runBlocking {
        val p = player("m0", "m1", "hand", "m2", "m3", "m4")
        val f = fills { batch("n0", "n1") }
        assertEquals(InfinitySteer.REMIXED, f.resteer(p, 2))
        val change = checkNotNull(f.change)
        assertEquals(4, change.first)
        assertTrue(change.matches(p.state.value.queue, 0))
        val order = checkNotNull(change.sooner(0))
        val moved = order.map(p.queue()::get)
        assertEquals(listOf("m0", "m1", "hand", "n0", "m2", "n1"), moved)
        assertEquals(p.queue(), order.map(moved::get))
        assertEquals(null, change.sooner(2))
        assertTrue(!change.matches(p.state.value.queue.reversed(), 0))
        f.seen(moved)
        assertEquals(null, f.change)
    }

    @Test
    fun duplicateQueuesAndUnknownOwnersDoNotOfferASwap() = runBlocking {
        for (unknown in listOf(false, true)) {
            val p = if (unknown) player() else player("m0", "m1", "m2", "m2", "m3")
            val f = fills { batch("n0", "n1") }
            if (unknown) f.reset()
            f.resteer(p, 2)
            assertEquals(null, checkNotNull(f.change).sooner(0))
        }
    }

    @Test
    fun nothingFoundLeavesTheQueueAlone() = runBlocking {
        for (empty in listOf(batch(), null)) {
            val p = player()
            assertEquals(InfinitySteer.KEPT, fills { empty }.resteer(p, 6))
            assertEquals(opening, p.queue())
        }
    }

    @Test
    fun fewerSongsReplaceOnlyAsMany() = runBlocking {
        val p = player("m0", "m1", "m2", "m3", "m4", "m5", "m6")
        val f = fills { batch("n0") }.also { it.reset(p.queue()) }
        assertEquals(InfinitySteer.REMIXED, f.resteer(p, 6))
        assertEquals(listOf("m0", "m1", "m2", "m4", "m5", "m6", "n0"), p.queue())
        assertEquals(6, f.change?.first)
    }

    @Test
    fun aRefusedAppendLosesNothingAndOwnsNothing() = runBlocking {
        val p = player().apply { takesSongs = false }
        assertEquals(InfinitySteer.KEPT, fills { batch("n0", "n1") }.resteer(p, 2))
        assertEquals(opening, p.queue())
        assertEquals(listOf("n0", "n1"), retracted)
    }

    @Test
    fun aRefusedRemovalIsNotReportedAsAMix() = runBlocking {
        val p = player().apply { letsGo = false }
        assertEquals(InfinitySteer.ADDED, fills { batch("n0", "n1") }.resteer(p, 2))
        assertEquals(opening + listOf("n0", "n1"), p.queue())
    }

    @Test
    fun aSecondCopyTheListenerAddedStaysAndSoDoesTheFirst() = runBlocking {
        val p = player("m0", "m1", "m2", "m3", "m4", "m3")
        fills { batch("n0", "n1", "n2") }.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m3", "m3", "n0", "n1", "n2"), p.queue())
    }

    @Test
    fun aPickTakenOutAndAddedBackIsTheListeners() = runBlocking {
        val p = player("m0", "m1", "m2", "m4", "m3")
        val f = fills { batch("n0", "n1") }
        f.seen(listOf("m0", "m1", "m2", "m4"))
        f.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m3", "n0", "n1"), p.queue())
    }

    @Test
    fun twoChangesInARowGatherOnlyForTheLast() = runBlocking {
        val p = player()
        val slow = CompletableDeferred<Unit>()
        var asked = 0
        val f = fills {
            if (asked++ == 0) {
                slow.await()
                batch("late0", "late1")
            } else {
                batch("n0", "n1")
            }
        }
        val first = async { f.resteer(p, 2) }
        while (asked == 0) yield()
        // The first source never answers: the second change must not wait for it.
        val second = async { f.resteer(p, 2) }
        assertEquals(InfinitySteer.REMIXED, second.await())
        assertEquals(InfinitySteer.SUPERSEDED, first.await())
        assertEquals(listOf("m0", "m1", "m2", "n0", "n1"), p.queue())
    }

    @Test
    fun aReSteerTakesOverTheFillItInterrupts() = runBlocking {
        val p = player("m0", "m1")
        val slow = CompletableDeferred<Unit>()
        val asked = ArrayList<Int>()
        val f = fills { count ->
            asked += count
            if (asked.size == 1) slow.await()
            batch("n0", "n1")
        }
        val fill = async { f.fill(p, 10, setOf("m0", "m1")) }
        while (asked.isEmpty()) yield()
        f.resteer(p, 6)
        fill.await()
        assertEquals(listOf(10, 10), asked, "the rest of the first batch was forgotten")
        assertEquals(listOf("m0", "m1", "n0", "n1"), p.queue())
    }

    @Test
    fun anAlbumStartedMeanwhileIsLeftAlone() = runBlocking {
        val p = player()
        var active = true
        val f = fills({ active }) {
            active = false
            p.setQueue(song("a0"), song("a1"), song("m4"))
            batch("n0", "n1")
        }
        assertEquals(InfinitySteer.SUPERSEDED, f.resteer(p, 2))
        assertEquals(listOf("a0", "a1", "m4"), p.queue())
    }

    @Test
    fun aNewMixIsNotGivenTheOldOnesSongs() = runBlocking {
        val p = player()
        lateinit var f: InfinityFills
        f = fills {
            p.setQueue(song("x0"), song("x1"))
            f.reset(listOf("x0", "x1"))
            batch("n0", "n1")
        }
        assertEquals(InfinitySteer.SUPERSEDED, f.resteer(p, 2))
        assertEquals(listOf("x0", "x1"), p.queue())
    }

    @Test
    fun aSkipWhileGatheringStillKeepsTheNextTwo() = runBlocking {
        val p = player()
        val f = fills {
            p.fake.update { it.copy(currentQueueIndex = 1, currentSong = it.queue[1]) }
            batch("n0", "n1")
        }
        assertEquals(InfinitySteer.REMIXED, f.resteer(p, 2))
        assertEquals(listOf("m0", "m1", "m2", "m3", "n0", "n1"), p.queue())
        assertTrue(p.calls().none { it == "skipToNext" || it.startsWith("play") })
    }

    @Test
    fun partialBatchCannotRemoveMoreThanLandedEvenWhenMinimumWasMet() = runBlocking {
        val p = player("m0", "m1", "m2", "m3", "m4", "m5", "m6")
        val f = fills { batch("n0", "n1") }.also { it.reset(p.queue()) }
        f.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m5", "m6", "n0", "n1"), p.queue())
    }

    @Test
    fun entriesOfUnknownOriginAreNeverAssumedToBelongToTheMix() = runBlocking {
        val p = player()
        val f = fills { batch("n0") }.also { it.reset() }
        f.resteer(p, 1)
        assertEquals(opening + "n0", p.queue())
    }

    @Test
    fun aRelaunchedMixStillReplacesItsOwnPicksAndOnlyThose() = runBlocking {
        var saved = emptySet<String>()
        fun session(next: suspend (Int) -> InfinityBatch?) =
            InfinityFills({ true }, { count, _ -> next(count) }, ::bridgeRule, landMs = 50, trimMs = 50, onOwned = { saved = it })
        val before = session { null }
        before.reset(opening)
        // By hand: one new song, and a second copy of m3.
        before.seen(listOf("m0", "m1", "m2", "mine", "m3", "m3", "m4"))
        assertEquals(setOf("m0", "m1", "m2", "m4"), saved)

        val p = player("m0", "m1", "m2", "mine", "m3", "m4")
        val after = session { batch("n0", "n1") }
        after.reset(ownedIn(p.queue(), saved))
        assertEquals(InfinitySteer.REMIXED, after.resteer(p, 2))
        assertEquals(listOf("m0", "m1", "m2", "mine", "m3", "n0", "n1"), p.queue())
        after.seen(p.queue())
        assertEquals(setOf("m0", "m1", "m2", "n0", "n1"), saved)
    }

    /** A mix saved by an older version has no record of its picks: nothing goes, so it must not say it re-mixed. */
    @Test
    fun aMixThatReplacedNothingSaysItOnlyAddedSongs() = runBlocking {
        val p = player("m0", "m1", "m2", "m3", "m4")
        val f = fills { batch("n0", "n1") }
        f.reset(emptySet())
        assertEquals(InfinitySteer.ADDED, f.resteer(p, 2))
        assertEquals(listOf("m0", "m1", "m2", "m3", "m4", "n0", "n1"), p.queue())
        // With only its next two left there is nothing in front to be wrong about.
        val short = player("m0", "m1", "m2")
        val g = fills { batch("n0", "n1") }
        g.reset(emptySet())
        assertEquals(InfinitySteer.REMIXED, g.resteer(short, 2))
    }

    @Test
    fun aPickTheListenerMovedStaysThroughTuning() = runBlocking {
        val p = player("m0", "m1", "m2", "m4", "m3")
        val f = fills { batch("n0", "n1") }
        f.placed("m4")
        f.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m4", "n0", "n1"), p.queue())
    }

    @Test
    fun survivingDuplicateIsProtectedAfterTheOtherCopyDisappears() = runBlocking {
        val p = player()
        val f = fills { batch("n0", "n1") }
        f.seen(opening + "m3")
        f.seen(opening)
        f.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m3", "n0", "n1"), p.queue())
    }

    @Test
    fun songAddedByHandDuringLookupDoesNotCountAsAReplacement() = runBlocking {
        val p = player()
        val f = fills {
            p.addToQueue(listOf(song("n0")))
            batch("n0", "n1", "n1")
        }
        f.resteer(p, 2)
        assertEquals(listOf("m0", "m1", "m2", "m4", "n0", "n1"), p.queue())
        assertEquals(listOf("n0"), retracted)
        assertEquals(5, f.change?.first)
    }

    @Test
    fun artistSkipCoversInFlightPicksAndUndoExpiresWithTheMix() = runBlocking {
        val p = player()
        lateinit var f: InfinityFills
        f = fills {
            f.skipArtist("guest")
            object : InfinityBatch {
                override val songs = listOf(song("n0").copy(artists = listOf(ArtistTiny("guest", "Guest"))), song("n1"))
                override suspend fun commit() = songs
                override suspend fun retract(ids: Set<String>) { retracted += ids }
            }
        }
        f.resteer(p, 2)
        assertEquals(listOf("n0"), retracted)
        assertEquals(listOf("m0", "m1", "m2", "m4", "n1"), p.queue())
        f.skipArtist("other").invoke()
        assertTrue(!f.skipping("other"))
        val undo = f.skipArtist("another")
        f.reset()
        assertTrue(!f.skipping("guest"))
        f.skipArtist("another")
        undo()
        assertTrue(f.skipping("another"))
    }

    private fun Player.calls() = fake.calls
}
