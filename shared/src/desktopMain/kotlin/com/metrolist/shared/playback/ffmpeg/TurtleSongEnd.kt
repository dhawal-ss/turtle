package com.metrolist.shared.playback.ffmpeg

/**
 * Turtle (HOOKS.md #99): tells when the last of a song has played out, once nothing more is being written.
 *
 * Windows' sound line counts down to nothing queued, then says its whole buffer is queued again for up to
 * 200 ms, because it measures round a ring and the player has passed the end. Waiting for it to say "empty"
 * put about 0.2 s of silence between songs. With no writes left the queue can only shrink, so a jump up means
 * done. It has to be a big one: a sound system whose count wavers a little must not lose the end of a song.
 */
internal class TurtleSongEnd {
    private var lowest = Int.MAX_VALUE / 2

    fun stillPlaying(
        queuedBytes: Int,
        bufferBytes: Int,
    ): Boolean {
        if (queuedBytes <= 0 || queuedBytes - lowest > bufferBytes / 4) return false
        lowest = minOf(lowest, queuedBytes)
        return true
    }
}
