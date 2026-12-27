package com.metrolist.shared.deviceconnect

/** Ends the name of a transfer that changes the music of a session it names, instead of starting one. */
internal const val HANDOVER = "+"

/**
 * Turtle: what the listener does while the music is on its way to another device, or back from it (behavior patch #102
 * in `turtle/HOOKS.md`).
 *
 * Nobody knows yet which device will play, so nothing is sent. Every command changes [playback], which is what the
 * listener sees. Once it is clear who plays, that device gets the result one time: the other device through
 * [messagesFor], this one through [appliedTo] or [playback] itself.
 */
internal class TurtleHeldCommands(
    private val sent: DcPlaybackSnapshot?,
    private val legacyShuffle: Boolean = false,
) {
    /** What was sent with the held commands applied. Null when nothing was sent, so there is nothing to apply them to. */
    var view: DcPlaybackSnapshot? = sent
        private set
    val isEmpty: Boolean get() = held.isEmpty() && !newTrack

    private val held = mutableListOf<DcPlaybackCommand>()
    private var newTrack = false
    private var newQueue = false

    /** Null when [command] is held; otherwise why it can't be. */
    fun add(
        command: DcPlaybackCommand,
        expectedQueue: Long,
    ): DcSyncError? {
        val current = view ?: return addBlindly(command)
        val expectedTrack = command.expectedTrackRevision
        if ((command.isQueueIndexed() && expectedQueue != current.queueRevision) ||
            (expectedTrack != null && expectedTrack != current.trackRevision)
        ) {
            return DcSyncError.STALE_QUEUE
        }
        val change = reduceDcPlayback(current.playback, command, legacyShuffle) ?: return DcSyncError.INVALID_MESSAGE
        val next = change.playback.forWire()
        if (!validDcPlayback(next)) return DcSyncError.INVALID_MESSAGE
        if (!next.isShareableDeviceConnectState()) return DcSyncError.UNSHAREABLE_QUEUE
        val queueChanged = !sameDcQueue(current.playback.queue, next.queue)
        view =
            current.copy(
                queueRevision = current.queueRevision + if (queueChanged) 1 else 0,
                trackRevision = current.trackRevision + if (change.trackChanged) 1 else 0,
                playback = next,
            )
        if (command.action == DcPlaybackAction.REPLACE_QUEUE) newQueue = true
        if (change.trackChanged || newQueue) newTrack = true
        // The result of the command instead of the command, where a second look at it could end differently.
        hold(
            when (command.action) {
                DcPlaybackAction.NEXT -> DcPlaybackCommand(DcPlaybackAction.PAUSE).takeUnless { change.trackChanged }
                DcPlaybackAction.PREVIOUS -> DcPlaybackCommand(DcPlaybackAction.SEEK).takeUnless { change.trackChanged }
                DcPlaybackAction.REPEAT -> command.copy(repeatMode = next.repeatMode)
                DcPlaybackAction.SHUFFLE -> DcPlaybackCommand(DcPlaybackAction.RESTORE_QUEUE, queue = next.queue).takeIf { queueChanged }
                else -> command.takeIf { queueChanged || !command.isQueueIndexed() }
            },
        )
        return null
    }

    private fun addBlindly(command: DcPlaybackCommand): DcSyncError? {
        if (command.action !in NEEDS_NO_QUEUE) return DcSyncError.UNAVAILABLE
        hold(command)
        return null
    }

    private fun hold(command: DcPlaybackCommand?) {
        command ?: return
        val same = LAST_ONE_COUNTS.firstOrNull { command.action in it }
        if (same != null) held.removeAll { it.action in same }
        held += command
    }

    /** What to send to the device that now plays [accepted], and why something had to be left out, if it had to. */
    fun messagesFor(accepted: DcPlaybackSnapshot): Pair<List<DcSyncMessage>, DcSyncError?> {
        val (usable, error) = usableOn(accepted.playback)
        val result = view
        val messages = mutableListOf<DcSyncMessage>()
        if (newTrack && result != null && usable) {
            // One message for everything, so the other device never plays a song in between.
            val handover = result.copy(sessionId = accepted.sessionId, queueStateId = result.queueStateId + HANDOVER)
            messages += DcSyncMessage(DcSyncMessageType.TRANSFER, sessionId = accepted.sessionId, snapshot = handover)
        }
        var queueRevision = accepted.queueRevision
        for (command in remaining(accepted.playback, usable)) {
            messages +=
                DcSyncMessage(
                    DcSyncMessageType.COMMAND,
                    sessionId = accepted.sessionId,
                    command = command.copy(expectedTrackRevision = accepted.trackRevision.takeIf { command.action == DcPlaybackAction.SEEK }),
                    queueRevision = queueRevision,
                )
            if (command.isQueueIndexed() || command.action in ADDS_SONGS) queueRevision++
        }
        return messages to error
    }

    /** [received], as it comes back to this device, with the held commands applied; and why something had to be left out. */
    fun appliedTo(received: DcLocalPlaybackState): Pair<DcLocalPlaybackState, DcSyncError?> {
        val (usable, error) = usableOn(received)
        val result = view
        val start =
            if (newTrack && result != null && usable) {
                result.playback.copy(volume = received.volume, scrobbleSession = received.scrobbleSession)
            } else {
                received
            }
        return remaining(received, usable).fold(start) { state, command -> reduceDcPlayback(state, command, legacyShuffle)?.playback ?: state } to error
    }

    /** A place in the queue or in the song only means something in the queue and the song it was chosen in. */
    private fun usableOn(playing: DcLocalPlaybackState): Pair<Boolean, DcSyncError?> {
        val before = sent?.playback ?: return true to null
        val sameQueue = sameDcQueue(before.queue, playing.queue)
        val usable =
            when {
                newQueue -> true
                newTrack || held.any { it.isQueueIndexed() } -> sameQueue
                held.any { it.action == DcPlaybackAction.SEEK } -> sameSong(before, playing)
                else -> true
            }
        return usable to DcSyncError.STALE_QUEUE.takeUnless { usable }
    }

    private fun sameSong(
        before: DcLocalPlaybackState,
        now: DcLocalPlaybackState,
    ) = before.queue.currentIndex == now.queue.currentIndex &&
        before.queue.displayedItems.getOrNull(before.queue.currentIndex)?.id == now.queue.displayedItems.getOrNull(now.queue.currentIndex)?.id

    private fun remaining(
        playing: DcLocalPlaybackState,
        usable: Boolean,
    ): List<DcPlaybackCommand> =
        held.filter { command ->
            when (command.action) {
                DcPlaybackAction.VOLUME -> true
                DcPlaybackAction.PLAY -> !(newTrack && usable) && !playing.playing
                DcPlaybackAction.PAUSE -> !(newTrack && usable) && playing.playing
                DcPlaybackAction.REPEAT, DcPlaybackAction.SPEED, DcPlaybackAction.PITCH -> !(newTrack && usable)
                DcPlaybackAction.ADD, DcPlaybackAction.PLAY_NEXT -> !(newTrack && usable)
                DcPlaybackAction.SEEK -> !newTrack && (sent == null || sameSong(sent.playback, playing))
                else -> !newTrack && usable
            }
        }

    private companion object {
        val ADDS_SONGS = setOf(DcPlaybackAction.ADD, DcPlaybackAction.PLAY_NEXT)

        val LAST_ONE_COUNTS =
            listOf(
                setOf(DcPlaybackAction.PLAY, DcPlaybackAction.PAUSE),
                setOf(DcPlaybackAction.SEEK),
                setOf(DcPlaybackAction.VOLUME),
                setOf(DcPlaybackAction.SPEED),
                setOf(DcPlaybackAction.PITCH),
                setOf(DcPlaybackAction.REPEAT),
            )

        /** The device whose music is being picked up is the only one that knows its queue, so these are all that can wait for it. */
        val NEEDS_NO_QUEUE =
            ADDS_SONGS + setOf(DcPlaybackAction.PLAY, DcPlaybackAction.PAUSE, DcPlaybackAction.VOLUME, DcPlaybackAction.REPLACE_QUEUE)
    }
}
