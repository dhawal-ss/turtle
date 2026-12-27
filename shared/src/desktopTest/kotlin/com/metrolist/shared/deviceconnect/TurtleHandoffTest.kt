package com.metrolist.shared.deviceconnect

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.MusicQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Moving the music between two devices (turtle/HOOKS.md #102): a pause pressed on the way always counts,
 * a transfer that never got an answer leaves one device playing, and the song goes on where it stopped.
 * Two real remotes over a link with a delay, in virtual time; no audio hardware is involved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TurtleHandoffTest {
    private val queue = MusicQueue().apply {
        setQueue(List(3) { SongItem(id = "s$it", title = "Song $it", thumbnail = null, artists = emptyList(), album = null, duration = 200) }, 0)
    }.snapshot()

    private fun playing(positionMs: Long = 60_000) =
        DcLocalPlaybackState(queue = queue, positionMs = positionMs, durationMs = 200_000, playing = true, ready = true)

    /** A player whose song takes [loadMs] to open and then moves with the clock. */
    private inner class Player(private val test: TestScope, initial: DcLocalPlaybackState, var loadMs: Long = 0) : DeviceConnectPlaybackPort {
        var held = initial
        private var since = test.testScheduler.currentTime
        var output = true
        val audible get() = output && held.playing && held.ready && !controlled
        private var controlled = false

        /** Every time this device began to sound: when, and at which position. */
        val starts = mutableListOf<Pair<Long, Long>>()
        private var sounding = initial.playing

        fun now() = test.testScheduler.currentTime

        fun position() = held.positionMs + if (held.playing && held.ready) now() - since else 0L

        private fun set(next: DcLocalPlaybackState) {
            held = next
            since = now()
            note()
        }

        private fun note() {
            if (audible && !sounding) starts += now() to position()
            sounding = audible
        }

        override suspend fun snapshot(): DcLocalPlaybackState {
            val now = held.copy(positionMs = position())
            beforeOutput?.also { beforeOutput = null }?.invoke()
            return now
        }

        override suspend fun apply(snapshot: DcPlaybackSnapshot, positionMs: Long, shouldCommit: () -> Boolean) {
            delay(loadMs)
            if (shouldCommit()) set(snapshot.playback.copy(positionMs = positionMs, ready = true))
        }

        override suspend fun setControllerPlayback(playback: DcLocalPlaybackState?, provisional: Boolean) {
            if (playback != null) {
                controlled = true
                set(playback)
            } else if (controlled) {
                controlled = false
                set(held.copy(playing = false))
            }
        }

        override suspend fun setPlaying(playing: Boolean) = set(held.copy(playing = playing, positionMs = position()))

        override suspend fun seekTo(positionMs: Long) = set(held.copy(positionMs = positionMs))

        override suspend fun setSpeed(speed: Float) = set(held.copy(speed = speed, positionMs = position()))

        override suspend fun setVolume(volume: Float) = set(held.copy(volume = volume, positionMs = position()))

        /** Runs once, while the player is told that it is on its own again. */
        var beforeOwnSound: (() -> Unit)? = null

        /** Runs once, right after the player was asked what it plays. */
        var beforeOutput: (suspend () -> Unit)? = null

        override suspend fun setAudioOutputEnabled(enabled: Boolean) {
            if (enabled) beforeOwnSound?.also { beforeOwnSound = null }?.invoke()
            output = enabled
            note()
        }
    }

    /** Two devices, [A] playing and [B] idle, [oneWayMs] apart. [reaches] can hold messages back on the way. */
    private inner class Pair2(private val test: TestScope, oneWayMs: Long, loadMs: Long = 0, idle: DcLocalPlaybackState = DcLocalPlaybackState()) {
        val a = Player(test, playing(), loadMs)
        val b = Player(test, idle, loadMs)
        var hold: CompletableDeferred<Unit>? = null

        /** Holds back only what [B] says, so its answer comes late or never. */
        var holdAnswers: CompletableDeferred<Unit>? = null

        /** A message for the other device that gets lost although sending it seemed to work. */
        var loses: (DcSyncMessage) -> Boolean = { false }

        /** Neither side knows [DcSyncMessage.transferId], as before 0.1.4. */
        var older = false

        private fun DcSyncMessage.onTheWire() = if (older) copy(transferId = null) else this

        /** No link any more: sending fails at once. */
        var down = false
        val sentByA = mutableListOf<DcSyncMessage>()
        val sentToThird = mutableListOf<DcSyncMessage>()
        private val clock = { test.testScheduler.currentTime + 1 }
        val left: DeviceConnectRemote = DeviceConnectRemote(test.backgroundScope, { A }, { to, m ->
            if (to == C) sentToThird += m else if (!down) sentByA += m
            to == C || !down && (loses(m) || carry(oneWayMs) { right.onMessage(A, m.onTheWire()) })
        }, monotonicClockMs = clock)
        val right: DeviceConnectRemote = DeviceConnectRemote(test.backgroundScope, { B }, { to, m ->
            // The third device is only made up, so nothing reaches it.
            if (to == C) sentToThird += m
            to != A || (!down && (loses(m) || carryBack(oneWayMs) { left.onMessage(B, m.onTheWire()) }))
        }, monotonicClockMs = clock)
        private var tail: CompletableDeferred<Unit>? = null
        private var tailBack: CompletableDeferred<Unit>? = null

        /** In order each way, as the real link is one TCP connection. */
        private fun carry(oneWayMs: Long, deliver: () -> Unit) = carry(oneWayMs, tail, { hold }, { tail = it }, deliver)

        private fun carryBack(oneWayMs: Long, deliver: () -> Unit) = carry(oneWayMs, tailBack, { holdAnswers ?: hold }, { tailBack = it }, deliver)

        private fun carry(
            oneWayMs: Long,
            before: CompletableDeferred<Unit>?,
            held: () -> CompletableDeferred<Unit>?,
            last: (CompletableDeferred<Unit>) -> Unit,
            deliver: () -> Unit,
        ): Boolean {
            val done = CompletableDeferred<Unit>().also(last)
            test.backgroundScope.launch {
                delay(oneWayMs)
                held()?.await()
                before?.await()
                deliver()
                done.complete(Unit)
            }
            return true
        }

        fun connect() {
            left.attach(a)
            right.attach(b)
            left.onPeerConnected(B, supportsPlaybackClock = true)
            right.onPeerConnected(A, supportsPlaybackClock = true)
            pass(10)
        }

        /** Gives [B] a session of its own, as if a third device followed it already. */
        fun makeRightBusy() {
            right.onPeerConnected(C, supportsPlaybackClock = true)
            b.held = playing(5_000)
            right.onMessage(C, DcSyncMessage(DcSyncMessageType.ATTACH))
            pass(10)
            assertTrue(right.isActive)
        }

        fun press(action: DcPlaybackAction, positionMs: Long = 0, songs: List<SongItem> = emptyList(), index: Int = -1) =
            assertTrue(left.intercept(DcPlaybackCommand(action, positionMs = positionMs, songs = songs, index = index)))

        fun cutLink() {
            down = true
            left.onPeerDisconnected(B, intentional = false)
            right.onPeerDisconnected(A, intentional = false)
        }

        fun pass(ms: Long) {
            test.testScheduler.advanceTimeBy(ms)
            test.testScheduler.runCurrent()
        }

        fun close() {
            left.close()
            right.close()
        }
    }

    @Test
    fun aPausePressedDuringATransferThatFailsIsKept() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.hold = CompletableDeferred()
            pair.left.transferTo(B)
            pair.pass(500)
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE)))
            pair.pass(15_000)
            assertFalse(pair.left.isActive)
            assertFalse(pair.a.audible, "the music came back by itself after a pause")
            assertEquals(60, pair.a.position() / 1000, "the place in the song was lost")
            pair.close()
        }

    @Test
    fun aTransferThatFailsGoesOnHereWhenNobodyPaused() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.hold = CompletableDeferred()
            pair.left.transferTo(B)
            pair.pass(15_000)
            assertTrue(pair.a.audible)
            pair.close()
        }

    /** The other device answers after this one gave up and went on by itself: only one of them may play. */
    @Test
    fun aLateTransferDoesNotPlayOnBothDevices() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            val held = CompletableDeferred<Unit>().also { pair.hold = it }
            pair.left.transferTo(B)
            pair.pass(12_000)
            assertTrue(pair.a.audible)
            held.complete(Unit)
            pair.pass(3_000)
            assertTrue(pair.a.audible)
            assertFalse(pair.b.audible, "both devices are playing")
            pair.close()
        }

    /** The target already runs a session of its own, so a pause sent under the first session's name is not its. */
    @Test
    fun aPausePressedBeforeABusyDeviceAnswersReachesIt() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.makeRightBusy()
            pair.left.transferTo(B)
            pair.pass(50)
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE)))
            pair.pass(3_000)
            assertFalse(pair.b.audible, "the pause was lost on the way")
            assertFalse(pair.a.audible)
            pair.close()
        }

    @Test
    fun aPausePressedWhileTheMusicComesBackIsKept() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(2_000)
            assertTrue(pair.b.audible)
            pair.left.transferTo(A)
            pair.pass(50)
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE)))
            pair.pass(3_000)
            assertFalse(pair.left.isActive)
            assertFalse(pair.a.audible, "the music came back playing after a pause")
            assertFalse(pair.b.audible)
            pair.close()
        }

    @Test
    fun nextDuringATransferThatFailsPlaysTheNextSongHere() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.hold = CompletableDeferred()
            pair.left.transferTo(B)
            pair.pass(500)
            pair.press(DcPlaybackAction.NEXT)
            pair.pass(100)
            assertEquals(1, pair.a.held.queue.currentIndex, "the listener doesn't see that Next worked")
            pair.pass(15_000)
            assertFalse(pair.left.isActive)
            assertTrue(pair.a.audible)
            assertEquals(1, pair.a.held.queue.currentIndex)
            assertTrue(pair.a.position() < 6_000, "at ${pair.a.position()} ms")
            pair.close()
        }

    @Test
    fun seekDuringATransferThatFailsCountsHere() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.hold = CompletableDeferred()
            pair.left.transferTo(B)
            pair.pass(500)
            pair.press(DcPlaybackAction.SEEK, positionMs = 150_000)
            pair.press(DcPlaybackAction.SEEK, positionMs = 90_000)
            pair.pass(9_600)
            assertTrue(pair.a.audible)
            assertEquals(0, pair.a.held.queue.currentIndex)
            assertEquals(90, pair.a.position() / 1000)
            pair.close()
        }

    /** The song that a seek was meant for is gone after Next, on either device. */
    @Test
    fun aSeekFromBeforeNextNeverHitsTheNextSong() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(2_000)
            assertTrue(pair.b.audible)
            // Both pressed before the other device can say that the song changed.
            pair.press(DcPlaybackAction.NEXT)
            pair.press(DcPlaybackAction.SEEK, positionMs = 150_000)
            pair.pass(2_000)
            assertEquals(1, pair.b.held.queue.currentIndex)
            assertTrue(pair.b.position() < 3_000, "the next song was moved to ${pair.b.position()} ms")
            assertEquals(DcSyncError.STALE_QUEUE, pair.left.state.value.error, "nobody said that the seek was dropped")
            pair.close()
        }

    @Test
    fun nextDuringATransferArrivesOnce() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(50)
                pair.press(DcPlaybackAction.NEXT)
                pair.pass(3_000)
                assertEquals(1, pair.b.held.queue.currentIndex, "busy $busy")
                assertTrue(pair.b.audible)
                assertTrue(pair.b.position() < 3_000)
                assertFalse(pair.a.audible)
                assertEquals(1, pair.a.held.queue.currentIndex)
                pair.close()
            }
        }

    @Test
    fun seekDuringATransferArrivesOnce() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(50)
                pair.press(DcPlaybackAction.SEEK, positionMs = 120_000)
                pair.pass(2_000)
                assertEquals(0, pair.b.held.queue.currentIndex)
                assertTrue(pair.b.position() in 120_000..122_000, "busy $busy, at ${pair.b.position()} ms")
                assertEquals(1, pair.sentByA.count { it.command?.action == DcPlaybackAction.SEEK })
                assertEquals(null, pair.left.state.value.error)
                pair.close()
            }
        }

    /** Songs added on the way are there once, whichever device ends up playing. */
    @Test
    fun songsAddedDuringATransferAreThereOnce() =
        runTest {
            val more = listOf(SongItem(id = "added", title = "Added", thumbnail = null, artists = emptyList(), album = null, duration = 100))
            for (fails in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (fails) pair.hold = CompletableDeferred()
                pair.left.transferTo(B)
                pair.pass(50)
                pair.press(DcPlaybackAction.ADD, songs = more)
                pair.press(DcPlaybackAction.PLAY_NEXT, songs = more.map { it.copy(id = "soon") })
                pair.pass(15_000)
                val player = if (fails) pair.a else pair.b
                assertTrue(player.audible)
                assertEquals(listOf("s0", "soon", "s1", "s2", "added"), player.held.queue.displayedItems.map { it.id }, "fails $fails")
                // Here it stood still for the 10 s it took to give up.
                assertEquals(if (fails) 65 else 74, player.position() / 1000, "the song was moved, fails $fails")
                pair.close()
            }
        }

    /** Choosing a song after changing the queue: both reach a device that had its own session, in that order. */
    @Test
    fun aSongChosenInAChangedQueueIsTheOneThatPlays() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.makeRightBusy()
            pair.left.transferTo(B)
            pair.pass(50)
            pair.press(DcPlaybackAction.PLAY_NEXT, songs = listOf(SongItem(id = "soon", title = "Soon", thumbnail = null, artists = emptyList(), album = null, duration = 100)))
            pair.pass(5)
            pair.press(DcPlaybackAction.SELECT, index = 3)
            pair.pass(3_000)
            assertEquals("s2", pair.b.held.queue.displayedItems[pair.b.held.queue.currentIndex].id)
            assertEquals(4, pair.b.held.queue.displayedItems.size)
            assertTrue(pair.b.audible)
            assertEquals(null, pair.left.state.value.error)
            pair.close()
        }

    /** Someone else changed the queue over there before the answer came: a place in the old queue means nothing then. */
    @Test
    fun aPlaceInAQueueThatChangedOverThereIsReported() {
        val sent = DcPlaybackSnapshot("s", 1, 1, 1, playing())
        val commands = TurtleHeldCommands(sent)
        assertEquals(null, commands.add(DcPlaybackCommand(DcPlaybackAction.NEXT), 1))
        assertEquals(null, commands.add(DcPlaybackCommand(DcPlaybackAction.VOLUME, volume = 0.5f), 1))
        val shorter = MusicQueue().apply { setQueue(queue.displayedItems.drop(1), 0) }.snapshot()
        val (messages, error) = commands.messagesFor(DcPlaybackSnapshot("other", 7, 4, 3, playing().copy(queue = shorter)))
        assertEquals(DcSyncError.STALE_QUEUE, error)
        assertEquals(listOf(DcPlaybackAction.VOLUME), messages.map { it.command?.action })
        // A seek is for the song it was made in, and that one is over there.
        val seek = TurtleHeldCommands(sent)
        seek.add(DcPlaybackCommand(DcPlaybackAction.SEEK, positionMs = 90_000), 1)
        val moved = playing().copy(queue = queue.copy(currentIndex = 1))
        assertEquals(emptyList<DcSyncMessage>() to DcSyncError.STALE_QUEUE, seek.messagesFor(DcPlaybackSnapshot("s", 2, 1, 2, moved)))
        assertEquals(moved to DcSyncError.STALE_QUEUE, seek.appliedTo(moved))
    }

    /** The order of a shuffle is made up once, so every device ends up with the same one. */
    @Test
    fun aShuffleDuringATransferIsTheSameThere() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(50)
            pair.press(DcPlaybackAction.SHUFFLE)
            pair.pass(5)
            val seen = pair.a.held.queue
            pair.pass(3_000)
            if (seen.isShuffled) {
                assertTrue(pair.b.held.queue.isShuffled)
                assertEquals(seen.displayedItems.map { it.id }, pair.b.held.queue.displayedItems.map { it.id })
            }
            assertTrue(pair.b.position() in 60_000..64_000, "at ${pair.b.position()} ms")
            pair.close()
        }

    /** Its answer comes after this device gave up. It was busy, so it plays under a name that only the answer tells. */
    @Test
    fun aBusyDeviceThatAnswersTooLateIsStopped() =
        runTest {
            for (older in listOf(false, true)) for (paused in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 20)
                pair.older = older
                pair.connect()
                pair.makeRightBusy()
                val held = CompletableDeferred<Unit>().also { pair.holdAnswers = it }
                pair.left.transferTo(B)
                pair.pass(5_000)
                if (paused) pair.press(DcPlaybackAction.PAUSE)
                pair.pass(7_000)
                assertEquals(!paused, pair.a.audible)
                // Only an older Turtle has to hear its own name first; until then both play.
                assertEquals(older, pair.b.audible, "older $older")
                held.complete(Unit)
                pair.pass(3_000)
                assertFalse(pair.b.audible, "both devices are playing, or the other one after a pause; paused $paused")
                assertEquals(!paused, pair.a.audible)
                assertFalse(pair.left.isActive, "a late answer took the music away again")
                pair.close()
            }
        }

    /** The other device took the music, its answer got lost and so did the message to stop. */
    @Test
    fun theLinkBreaksBeforeTheAnswer() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.loses = { it.type != DcSyncMessageType.TRANSFER }
            pair.left.transferTo(B)
            pair.pass(3_000)
            assertTrue(pair.b.audible)
            pair.cutLink()
            pair.pass(20_000)
            assertTrue(pair.b.audible)
            assertFalse(pair.a.audible, "both devices are playing")
            assertFalse(pair.left.isActive)
            assertEquals(DcSyncError.UNAVAILABLE, pair.left.state.value.error)
            assertEquals(60, pair.a.position() / 1000, "the place in the song was lost")
            pair.a.setPlaying(true)
            assertTrue(pair.a.audible)
            pair.close()
        }

    /** Sending already failed, so the other device can't have the music. */
    @Test
    fun aTransferThatNeverLeftGoesOnHere() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.down = true
            pair.left.transferTo(B)
            pair.pass(100)
            assertTrue(pair.a.audible)
            assertFalse(pair.left.isActive)
            pair.close()
        }

    /** Choosing this device again before the other one answers is a cancel, and doesn't wait for anybody. */
    @Test
    fun cancellingATransferPlaysHereAtOnce() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 300)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(100)
                pair.left.transferTo(A)
                pair.pass(50)
                assertTrue(pair.a.audible, "still waiting for the other device, busy $busy")
                assertEquals(null, pair.left.state.value.error)
                pair.pass(5_000)
                assertTrue(pair.a.audible)
                assertFalse(pair.b.audible, "both devices are playing, busy $busy")
                pair.close()
            }
        }

    /** The same upload arriving twice starts nothing again. */
    @Test
    fun aSecondCopyOfATransferChangesNothing() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(5_000)
            val upload = pair.sentByA.single { it.type == DcSyncMessageType.TRANSFER }
            val before = pair.b.position()
            pair.right.onMessage(A, upload)
            pair.pass(1_000)
            assertTrue(pair.b.position() - before in 900..1_100, "the song started over")
            assertEquals(1, pair.b.starts.size)
            pair.close()
        }

    @Test
    fun nextAndSeekPressedWhileTheMusicComesBackCountHere() =
        runTest {
            for (action in listOf(DcPlaybackAction.NEXT, DcPlaybackAction.SEEK)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                pair.left.transferTo(B)
                pair.pass(2_000)
                pair.left.transferTo(A)
                pair.pass(50)
                pair.press(action, positionMs = if (action == DcPlaybackAction.SEEK) 150_000 else 0)
                pair.pass(3_000)
                assertFalse(pair.left.isActive)
                assertTrue(pair.a.audible)
                assertFalse(pair.b.audible)
                assertEquals(if (action == DcPlaybackAction.NEXT) 1 else 0, pair.a.held.queue.currentIndex)
                assertEquals(if (action == DcPlaybackAction.NEXT) 0 else 50, pair.a.position() / 3_000, "$action, at ${pair.a.position()} ms")
                pair.close()
            }
        }

    /** The other device can't give the music back, so it keeps it and gets what was pressed meanwhile. */
    @Test
    fun aPausePressedWhileTheMusicFailsToComeBackReachesTheOtherDevice() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(2_000)
            pair.loses = { it.type == DcSyncMessageType.PULL }
            pair.left.transferTo(A)
            pair.pass(500)
            pair.press(DcPlaybackAction.PAUSE)
            pair.pass(12_000)
            assertFalse(pair.b.audible, "the pause was lost")
            assertFalse(pair.a.audible)
            assertTrue(pair.left.isFollowing)
            pair.press(DcPlaybackAction.PLAY)
            pair.pass(500)
            assertTrue(pair.b.audible)
            pair.close()
        }

    /** How far from where it stopped the song goes on, and for how long nothing sounds, over links and players of different speed. */
    @Test
    fun theSongGoesOnWhereItStopped() =
        runTest {
            val lines = mutableListOf<String>()
            for (oneWayMs in listOf(5L, 50L, 250L)) for (loadMs in listOf(0L, 400L, 2_000L)) {
                val pair = Pair2(this, oneWayMs, loadMs)
                pair.connect()
                pair.pass(3_000)
                val stoppedAt = pair.a.position()
                val asked = testScheduler.currentTime
                pair.left.transferTo(B)
                pair.pass(6_000)
                val (at, position) = pair.b.starts.single()
                val back = testScheduler.currentTime
                val stoppedThere = pair.b.position()
                pair.left.transferTo(A)
                pair.pass(6_000)
                val (backAt, backPosition) = pair.a.starts.single()
                lines += "link $oneWayMs ms, load $loadMs ms: there ${position - stoppedAt} ms off, silent ${at - asked} ms; back ${backPosition - stoppedThere} ms off, silent ${backAt - back} ms"
                assertTrue(abs(position - stoppedAt) < 500, lines.last())
                assertTrue(abs(backPosition - stoppedThere) < 500 + oneWayMs, lines.last())
                assertFalse(pair.b.audible)
                pair.close()
            }
            println(lines.joinToString("\n", "HANDOFF\n"))
        }

    /** The other device took the music, and from then on nothing arrives either way, but nobody has noticed yet. */
    @Test
    fun aLinkThatDiesUnnoticedLeavesOneDevicePlaying() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.loses = { it.type != DcSyncMessageType.TRANSFER }
            pair.left.transferTo(B)
            pair.pass(12_000)
            assertTrue(pair.a.audible)
            assertFalse(pair.b.audible, "both devices are playing")
            pair.cutLink()
            pair.pass(20_000)
            assertFalse(pair.b.audible)
            pair.close()
        }

    /** A move that worked is not taken back because nobody touched it. */
    @Test
    fun aTransferThatWorkedKeepsPlaying() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(60_000)
                assertTrue(pair.b.audible, "busy $busy")
                assertFalse(pair.a.audible)
                pair.close()
            }
        }

    /** It gives the music back, but so late that this device had stopped waiting. What was pressed since still counts. */
    @Test
    fun whatWasPressedCountsWhenTheMusicComesBackLate() =
        runTest {
            for (action in listOf(DcPlaybackAction.PAUSE, DcPlaybackAction.NEXT)) for (afterwards in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 20)
                pair.connect()
                pair.left.transferTo(B)
                pair.pass(2_000)
                val held = CompletableDeferred<Unit>().also { pair.holdAnswers = it }
                pair.left.transferTo(A)
                pair.pass(500)
                if (!afterwards) pair.press(action)
                pair.pass(11_000)
                if (afterwards) pair.press(action)
                pair.pass(500)
                held.complete(Unit)
                pair.pass(2_000)
                val case = "$action, pressed after giving up $afterwards"
                assertFalse(pair.a.audible && pair.b.audible, "both devices are playing; $case")
                assertEquals(action == DcPlaybackAction.NEXT, pair.a.audible, case)
                assertEquals(if (action == DcPlaybackAction.NEXT) 1 else 0, pair.a.held.queue.currentIndex, case)
                pair.close()
            }
        }

    /** The other device is still opening the song when the move is cancelled. */
    @Test
    fun cancellingWhileTheOtherDeviceStillLoadsStopsIt() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 20)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.b.loadMs = 2_000
                val held = CompletableDeferred<Unit>().also { pair.holdAnswers = it }
                pair.left.transferTo(B)
                pair.pass(100)
                pair.left.transferTo(A)
                pair.pass(100)
                held.complete(Unit)
                pair.pass(6_000)
                assertTrue(pair.a.audible)
                assertFalse(pair.b.audible, "it started after all, busy $busy")
                pair.close()
            }
        }

    /** The song is here again but not open yet: a press now is for this device and must not be undone when it opens. */
    @Test
    fun whatIsPressedWhileTheReturnedSongOpensCounts() =
        runTest {
            for (cancelled in listOf(false, true)) for (action in listOf(DcPlaybackAction.PAUSE, DcPlaybackAction.NEXT, DcPlaybackAction.SEEK)) {
                val pair = Pair2(this, oneWayMs = 20)
                pair.connect()
                pair.a.loadMs = 2_000
                pair.left.transferTo(B)
                if (!cancelled) pair.pass(3_000)
                pair.left.transferTo(A)
                pair.pass(500)
                assertFalse(pair.left.isActive)
                val case = "$action, cancelled $cancelled"
                // What the app does with a press that this doesn't take.
                if (!pair.left.intercept(DcPlaybackCommand(action, positionMs = if (action == DcPlaybackAction.SEEK) 150_000 else 0))) {
                    if (action == DcPlaybackAction.PAUSE) pair.a.setPlaying(false)
                }
                pair.pass(5_000)
                assertEquals(action != DcPlaybackAction.PAUSE, pair.a.audible, case)
                assertEquals(if (action == DcPlaybackAction.NEXT) 1 else 0, pair.a.held.queue.currentIndex, case)
                if (action == DcPlaybackAction.SEEK) assertTrue(pair.a.position() in 150_000..156_000, "$case at ${pair.a.position()} ms")
                assertFalse(pair.b.audible, case)
                pair.close()
            }
        }

    /** Someone chooses another song while the old one is still opening: the old one stays away. */
    @Test
    fun aSongChosenWhileTheReturnedOneOpensIsNotReplaced() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.a.loadMs = 2_000
            pair.left.transferTo(B)
            pair.pass(3_000)
            pair.left.transferTo(A)
            pair.pass(500)
            assertFalse(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.REPLACE_QUEUE, songs = queue.displayedItems.drop(2))))
            val chosen = playing(0).copy(queue = queue.copy(currentIndex = 2))
            pair.a.held = chosen
            pair.pass(5_000)
            assertEquals(2, pair.a.held.queue.currentIndex, "the old song came back over the chosen one")
            pair.close()
        }

    @Test
    fun choosingThisDeviceTwiceKeepsThePause() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.left.transferTo(B)
            pair.pass(2_000)
            pair.left.transferTo(A)
            pair.pass(50)
            pair.press(DcPlaybackAction.PAUSE)
            pair.pass(50)
            pair.left.transferTo(A)
            pair.pass(3_000)
            assertFalse(pair.a.audible, "the pause was lost")
            assertFalse(pair.b.audible)
            pair.close()
        }

    /** The music was on its way back when a third device was chosen: it goes there and nowhere else. */
    @Test
    fun aThirdDeviceChosenWhileTheMusicComesBackKeepsIt() =
        runTest {
            val pair = Pair2(this, oneWayMs = 200)
            pair.connect()
            pair.left.onPeerConnected(C, supportsPlaybackClock = true)
            pair.left.transferTo(B)
            pair.pass(2_000)
            pair.left.transferTo(A)
            pair.pass(50)
            pair.left.transferTo(C)
            pair.pass(2_000)
            assertFalse(pair.a.audible, "it plays here although the third device was chosen")
            assertFalse(pair.b.audible)
            assertEquals(C, pair.left.state.value.targetId)
            assertEquals(emptyList(), pair.sentToThird.filter { it.type == DcSyncMessageType.RELEASE })
            pair.close()
        }

    /** While idle and paused the app looks for playing devices now and then; that must not forget what was given up. */
    @Test
    fun lookingForMusicDoesNotForgetWhatWasCancelled() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.makeRightBusy()
            val held = CompletableDeferred<Unit>().also { pair.holdAnswers = it }
            pair.left.transferTo(B)
            pair.pass(500)
            pair.press(DcPlaybackAction.PAUSE)
            pair.pass(10_000)
            assertFalse(pair.a.audible)
            pair.left.discoverPlayback()
            pair.pass(100)
            held.complete(Unit)
            pair.pass(3_000)
            assertFalse(pair.b.audible, "the pause was lost")
            pair.close()
        }

    /** Moved, cancelled and moved again: the answer to the first move says nothing about the second. */
    @Test
    fun anOldAnswerDoesNotConfirmANewTransfer() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(100)
                pair.left.transferTo(A)
                pair.pass(100)
                pair.left.transferTo(B)
                pair.pass(100)
                pair.press(DcPlaybackAction.PAUSE)
                pair.pass(5_000)
                assertFalse(pair.b.audible, "the pause was lost, busy $busy")
                assertFalse(pair.a.audible)
                assertEquals(B, pair.left.state.value.targetId, "busy $busy")
                pair.press(DcPlaybackAction.PLAY)
                pair.pass(1_000)
                assertTrue(pair.b.audible, "busy $busy")
                pair.close()
            }
        }

    /** Both devices send their music to each other at the same moment. */
    @Test
    fun movesInBothDirectionsAtOnceEndWithOneDevicePlaying() =
        runTest {
            for (pausedOn in listOf(null, A, B)) {
                val pair = Pair2(this, oneWayMs = 200, idle = playing(5_000))
                pair.connect()
                pair.left.transferTo(B)
                pair.right.transferTo(A)
                pair.pass(50)
                if (pausedOn != null) (if (pausedOn == A) pair.left else pair.right).intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE))
                pair.pass(2_000)
                val playing = listOf(pair.a, pair.b).count { it.audible }
                assertEquals(if (pausedOn == null) 1 else 0, playing, "after two seconds, paused on $pausedOn")
                pair.pass(20_000)
                assertEquals(if (pausedOn == null) 1 else 0, listOf(pair.a, pair.b).count { it.audible }, "later, paused on $pausedOn")
                assertTrue(pair.a.starts.size + pair.b.starts.size <= 1, "it started more than once, paused on $pausedOn")
                pair.close()
            }
        }

    /** The device that gets the music was itself sending its own to a third one, which may have started by now. */
    @Test
    fun aDeviceThatWasMovingItsOwnMusicStopsTheThirdOne() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20, idle = playing(5_000))
            pair.connect()
            pair.right.onPeerConnected(C, supportsPlaybackClock = true)
            pair.right.transferTo(C)
            pair.pass(100)
            pair.left.transferTo(B)
            pair.pass(1_000)
            assertTrue(pair.b.audible)
            pair.sentToThird.clear()
            // The third device was busy and answers only now, under a name of its own.
            pair.right.onMessage(C, DcSyncMessage(DcSyncMessageType.STATE, sessionId = "own", snapshot = DcPlaybackSnapshot("own", 5, 2, 2, playing(5_000))))
            pair.pass(500)
            assertEquals(listOf("own" to true), pair.sentToThird.filter { it.type == DcSyncMessageType.RELEASE }.map { it.sessionId to it.pause })
            assertTrue(pair.b.audible)
            pair.close()
        }

    /** The song ends over there just as Next is pressed here: that is one song further, not two. */
    @Test
    fun nextAtTheEndOfASongSkipsOne() =
        runTest {
            for (presses in 1..2) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                pair.left.transferTo(B)
                pair.pass(2_000)
                pair.right.playbackEnded()
                repeat(presses) { pair.press(DcPlaybackAction.NEXT) }
                pair.pass(2_000)
                assertEquals(presses, pair.b.held.queue.currentIndex, "$presses presses")
                assertEquals(presses, pair.a.held.queue.currentIndex)
                pair.close()
            }
        }

    /** Pressed in the instant in which the move begins, or in which the answer gives the session another name. */
    @Test
    fun aPauseInTheInstantOfAChangeCounts() =
        runTest {
            for (busy in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.connect()
                if (busy) pair.makeRightBusy()
                pair.left.transferTo(B)
                pair.pass(200)
                pair.pass(199)
                // The answer is handled in the same instant, just before the pause.
                testScheduler.advanceTimeBy(1)
                val session = pair.left.state.value.sessionId
                pair.press(DcPlaybackAction.PAUSE)
                pair.pass(2_000)
                assertFalse(pair.b.audible, "busy $busy, the pause was lost; session $session")
                assertFalse(pair.a.audible)
                pair.close()
            }
        }

    /** The player stops here between the look at what plays and the move of it. */
    @Test
    fun aPauseWhileTheMoveIsPreparedCounts() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.a.beforeOutput = { pair.a.setPlaying(false) }
            pair.left.transferTo(B)
            pair.pass(2_000)
            assertFalse(pair.b.audible, "the pause was lost")
            assertFalse(pair.a.audible)
            pair.close()
        }

    /** Cancelled, but the other device goes on for a third one: looking for music later must not stop it. */
    @Test
    fun lookingForMusicAfterCancellingLeavesTheOtherDeviceAlone() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.makeRightBusy()
            pair.left.transferTo(B)
            // It has the music, but its answer isn't here yet.
            pair.pass(30)
            pair.left.transferTo(A)
            pair.pass(1_000)
            assertFalse(pair.left.isActive)
            pair.a.setPlaying(false)
            // The third device plays on over there.
            pair.right.onMessage(C, DcSyncMessage(DcSyncMessageType.COMMAND, sessionId = pair.right.state.value.sessionId, command = DcPlaybackCommand(DcPlaybackAction.PLAY)))
            pair.pass(500)
            assertTrue(pair.b.audible)
            pair.left.discoverPlayback()
            pair.pass(1_000)
            assertTrue(pair.b.audible, "looking for music paused the other device")
            pair.close()
        }

    /** Next is only skipped for a song that made way for the one after it. */
    @Test
    fun nextAfterTheQueueEndedOrTheSongStartedAgainCounts() =
        runTest {
            for (repeats in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 200)
                pair.a.held = playing().let { if (repeats) it.copy(repeatMode = DcRepeatMode.ONE) else it.copy(queue = queue.copy(currentIndex = 2), finite = true) }
                pair.connect()
                pair.left.transferTo(B)
                pair.pass(2_000)
                pair.right.playbackEnded()
                if (!repeats) {
                    pair.pass(1_000)
                    pair.press(DcPlaybackAction.ADD, songs = listOf(SongItem(id = "new", title = "New", thumbnail = null, artists = emptyList(), album = null, duration = 200)))
                    pair.pass(1_000)
                }
                pair.press(DcPlaybackAction.NEXT)
                pair.pass(2_000)
                assertEquals(if (repeats) 1 else 3, pair.b.held.queue.currentIndex, if (repeats) "repeating one song" else "at the end of the queue")
                pair.close()
            }
        }

    /** The session is over and the song isn't opening yet. */
    @Test
    fun aPauseJustAsTheMusicComesBackCounts() =
        runTest {
            for (cancelled in listOf(false, true)) {
                val pair = Pair2(this, oneWayMs = 20)
                pair.connect()
                pair.a.loadMs = 1_000
                pair.left.transferTo(B)
                if (!cancelled) pair.pass(3_000)
                var taken: Boolean? = null
                pair.a.beforeOwnSound = { taken = pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE)) }
                pair.left.transferTo(A)
                pair.pass(5_000)
                assertEquals(true, taken, "cancelled $cancelled")
                assertFalse(pair.a.audible, "the pause was lost, cancelled $cancelled")
                pair.close()
            }
        }

    /** Songs added and a speed chosen while the returned song opens are still there after the next press. */
    @Test
    fun whatIsChangedWhileTheReturnedSongOpensStays() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.a.loadMs = 2_000
            pair.left.transferTo(B)
            pair.pass(3_000)
            pair.left.transferTo(A)
            pair.pass(500)
            val added = SongItem(id = "new", title = "New", thumbnail = null, artists = emptyList(), album = null, duration = 200)
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PLAY_NEXT, songs = listOf(added))))
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.SPEED, speed = 1.5f)))
            assertEquals(true, pair.left.opening.value?.playback?.playing)
            assertTrue(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.PAUSE)))
            assertEquals(false, pair.left.opening.value?.playback?.playing)
            pair.pass(5_000)
            assertFalse(pair.a.audible)
            assertEquals("new", pair.a.held.queue.displayedItems[1].id)
            assertEquals(1.5f, pair.a.held.speed)
            assertEquals(null, pair.left.opening.value)
            pair.close()
        }

    /** Stop in the notification clears the queue; the song that was opening must not start after it. */
    @Test
    fun clearingTheQueueWhileTheReturnedSongOpensStopsIt() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            pair.a.loadMs = 2_000
            pair.left.transferTo(B)
            pair.pass(3_000)
            pair.left.transferTo(A)
            pair.pass(500)
            assertFalse(pair.left.intercept(DcPlaybackCommand(DcPlaybackAction.CLEAR)), "the player clears its own queue")
            pair.pass(5_000)
            assertFalse(pair.a.audible)
            pair.close()
        }

    /** An older Turtle doesn't know the newer fields: its answers still count, and it keeps the music it was given. */
    @Test
    fun anOlderTurtleStillWorks() =
        runTest {
            val pair = Pair2(this, oneWayMs = 20)
            pair.connect()
            val upload = DcPlaybackSnapshot("old", 1, 1, 1, playing(), queueStateId = "old-upload")
            pair.a.setPlaying(false)
            pair.right.onMessage(A, DcSyncMessage(DcSyncMessageType.TRANSFER, sessionId = "old", snapshot = upload))
            pair.pass(60_000)
            assertTrue(pair.b.audible, "it stopped although an older device can't confirm")
            pair.close()
        }

    private companion object {
        const val A = "left"
        const val B = "right"
        const val C = "third"
    }
}
