package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.FeedbackReceipt
import app.turtleplayer.bridge.FeedbackResult
import app.turtleplayer.ui.shot.FakePlaybackController
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.ui.playback.PlaybackUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** "Less like this" and its Undo touch exactly the song and the queue entry that were tapped. */
class LessLikeThisTest {
    private fun song(id: String) =
        SongItem(id = id, title = "Song $id", thumbnail = null, artists = listOf(ArtistTiny(null, "Artist $id")), album = null, duration = 180)

    private fun songs(vararg ids: String) = ids.map(::song)

    /** Turtle's side: a song in [held] is not marked until its gate opens; [results] is what each mark comes to. */
    private class Marks : FeedbackMarks {
        val held = HashMap<String, CompletableDeferred<Unit>>()
        val undoHeld = HashMap<String, CompletableDeferred<Unit>>()
        val results = HashMap<String, FeedbackResult>()
        var undoResult = FeedbackResult.APPLIED
        val marked = mutableListOf<String>()
        val undone = mutableListOf<String>()

        override suspend fun mark(song: SongItem): FeedbackReceipt {
            marked += song.id
            held[song.id]?.await()
            return FeedbackReceipt(song, results[song.id] ?: FeedbackResult.APPLIED)
        }

        override suspend fun undo(receipt: FeedbackReceipt): FeedbackResult {
            undoHeld[receipt.song.id]?.await()
            undone += receipt.song.id
            return undoResult
        }
    }

    /** A player that takes a while to change songs, as desktop does while it resolves the next one. */
    private class SlowPlayer(private val inner: FakePlaybackController) : PlaybackController by inner {
        var skips = 0

        override fun skipToNext() {
            skips++
        }
    }

    private class Bench(val scope: CoroutineScope) {
        val marks = Marks()
        val notices = mutableListOf<LessNotice>()
        val less = LessLikeThis(scope, marks) { notices += it }

        /** Lets everything that can run do so, including anything on a short timer. */
        suspend fun settle() {
            delay(400)
            yield()
        }
    }

    private fun bench(block: suspend Bench.() -> Unit) =
        runBlocking {
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            try {
                Bench(scope).block()
            } finally {
                scope.cancel()
            }
        }

    private val FakePlaybackController.at get() = state.value.currentQueueIndex
    private val FakePlaybackController.skips get() = calls.count { it == "skipToNext" }

    @Test
    fun markingASecondSongWhileTheFirstIsPendingKeepsBoth() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            marks.held["a"] = CompletableDeferred()
            less.mark(player, song("a"))
            settle()
            player.skipToNext() // the listener moves on by hand
            less.mark(player, song("b"))
            settle()
            assertEquals(listOf("a", "b"), marks.marked)
            assertEquals(2, player.at, "b's own skip waited for a")
            marks.held.getValue("a").complete(Unit)
            settle()
            assertEquals(2, player.at, "a's late mark skipped another song")
        }

    @Test
    fun aDoubleTapIsOneAction() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            marks.held["a"] = CompletableDeferred()
            val first = less.mark(player, song("a"))
            assertSame(first, less.mark(player, song("a")))
            marks.held.getValue("a").complete(Unit)
            settle()
            assertEquals(listOf("a"), marks.marked)
            assertEquals(1, player.skips)
        }

    @Test
    fun theSkipIsForTheCopyThatWasPlaying() =
        bench {
            val player = FakePlaybackController(songs("a", "a", "b"))
            marks.held["a"] = CompletableDeferred()
            less.mark(player, song("a"))
            settle()
            player.skipToNext() // the listener's own Next, onto the second copy
            marks.held.getValue("a").complete(Unit)
            settle()
            assertEquals(1, player.at, "the second copy was skipped for a tap on the first")
        }

    @Test
    fun aQueueStartedMeanwhileIsNotSkipped() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            marks.held["a"] = CompletableDeferred()
            less.mark(player, song("a"))
            settle()
            player.play(song("a"), songs("a", "x", "y")) // the same song, from somewhere else
            marks.held.getValue("a").complete(Unit)
            settle()
            assertEquals(0, player.skips)
        }

    @Test
    fun songsAddedBehindDoNotStopTheSkip() =
        bench {
            val player = FakePlaybackController(songs("p", "a", "b"), index = 1)
            marks.held["a"] = CompletableDeferred()
            less.mark(player, song("a"))
            settle()
            player.addToQueue(songs("r1", "r2"))
            marks.held.getValue("a").complete(Unit)
            settle()
            assertEquals(2, player.at)
        }

    @Test
    fun aSongThatIsNotPlayingIsMarkedWithoutASkip() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            val action = less.mark(player, song("b"))
            settle()
            assertEquals(listOf("b"), marks.marked)
            assertEquals(0, player.skips)
            less.undo(action)
            settle()
            assertEquals(0, player.at)
        }

    @Test
    fun undoGoesBackToTheEntryItSkipped() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "a", "c"), index = 2)
            val action = less.mark(player, song("a"))
            settle()
            assertEquals(3, player.at)
            val before = player.calls.size
            less.undo(action)
            settle()
            assertEquals(listOf("a"), marks.undone)
            assertEquals("play:a", player.calls.drop(before).single())
        }

    @Test
    fun undoWaitsOnlyForItsOwnMark() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            val a = less.mark(player, song("a"))
            settle()
            marks.held["b"] = CompletableDeferred()
            less.mark(player, song("b"))
            less.undo(a)
            settle()
            assertEquals(listOf("a"), marks.undone, "a's Undo waited for b's mark")
        }

    @Test
    fun undoStaysPutOnceTheListenerHasMovedOn() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c", "d"))
            val action = less.mark(player, song("a"))
            settle()
            player.skipToNext()
            less.undo(action)
            settle()
            assertEquals(listOf("a"), marks.undone)
            assertEquals(2, player.at)
        }

    @Test
    fun undoInAnotherQueueRestoresTheMarkOnly() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            val action = less.mark(player, song("a"))
            settle()
            // Another queue that also holds the song, before the one now playing.
            val other = songs("a", "z", "y")
            player.play(other[1], other)
            val before = player.calls.size
            less.undo(action)
            settle()
            assertEquals(listOf("a"), marks.undone)
            assertEquals(emptyList(), player.calls.drop(before))
        }

    @Test
    fun undoDoesNotReplayASongTheListenerLeftByHand() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            marks.held["a"] = CompletableDeferred()
            val action = less.mark(player, song("a"))
            settle()
            player.skipToNext() // before the mark landed, so this action never skipped
            marks.held.getValue("a").complete(Unit)
            settle()
            less.undo(action)
            settle()
            assertEquals(1, player.at)
        }

    @Test
    fun undoDuringASlowSkipStillGoesBack() =
        bench {
            val inner = FakePlaybackController(songs("a", "b", "c"))
            val player = SlowPlayer(inner)
            val action = less.mark(player, song("a"))
            settle()
            assertEquals(1, player.skips)
            less.undo(action)
            settle()
            inner.skipToNext() // now the player gets there
            settle()
            assertTrue("play:a" in inner.calls, "the skip landed after Undo and stayed")
        }

    @Test
    fun goingBackDoesNotWaitForTheMixToLetGo() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            marks.undoHeld["a"] = CompletableDeferred()
            val action = less.mark(player, song("a"))
            settle()
            less.undo(action)
            settle()
            assertEquals(0, player.at)
        }

    @Test
    fun undoTwiceIsUndoOnce() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c"))
            val action = less.mark(player, song("a"))
            settle()
            less.undo(action)
            less.undo(action)
            settle()
            assertEquals(listOf("a"), marks.undone)
        }

    @Test
    fun aFailedMarkIsToldNotShownAsDone() =
        bench {
            val player = FakePlaybackController(songs("a", "b", "c", "d"))
            marks.results["a"] = FeedbackResult.FAILED
            less.mark(player, song("a"))
            settle()
            marks.results["b"] = FeedbackResult.UNAVAILABLE
            less.mark(player, song("b"))
            settle()
            assertEquals(listOf(LessNotice.MARK_FAILED, LessNotice.MARK_FAILED), notices)
            assertEquals(2, player.at, "the songs still play on")
        }

    /** "Never play this song" holds through upstream's block, with or without Turtle's softer mark. */
    @Test
    fun aBlockedSongIsNotReportedAsFailed() =
        bench {
            val player = FakePlaybackController(songs("a", "b"))
            marks.results["a"] = FeedbackResult.UNAVAILABLE
            less.mark(player, song("a"), blocked = true)
            settle()
            assertEquals(emptyList(), notices)
            assertEquals(1, player.at)
        }

    @Test
    fun aFailedUndoIsTold() =
        bench {
            val player = FakePlaybackController(songs("a", "b"))
            val action = less.mark(player, song("a"))
            settle()
            marks.undoResult = FeedbackResult.FAILED
            less.undo(action)
            settle()
            assertEquals(listOf(LessNotice.UNDO_FAILED), notices)
        }

    @Test
    fun aQueuePlaceIsTheSameOnlyWhileItsSurroundingsAre() {
        fun at(index: Int, vararg ids: String) = PlaybackUiState(currentSong = song(ids[index]), queue = songs(*ids), currentQueueIndex = index)
        val place = QueuePlace.of(at(1, "p", "a", "b"), "a")!!
        assertTrue(place.isCurrent(at(1, "p", "a", "b")))
        assertTrue(place.isCurrent(at(1, "p", "a", "r1", "r2")), "the songs behind may be replaced")
        assertTrue(!place.isCurrent(at(1, "q", "a", "b")), "another song in front")
        assertTrue(!place.isCurrent(at(0, "a", "b")), "moved")
        val first = QueuePlace.of(at(0, "a", "b", "c"), "a")!!
        assertTrue(first.isCurrent(at(0, "a", "b", "c", "d")))
        assertTrue(!first.isCurrent(at(0, "a", "x")), "nothing left to tell it from a new queue")
        assertEquals(null, QueuePlace.of(at(0, "a", "b"), "b"))
    }
}
