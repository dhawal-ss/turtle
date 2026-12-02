package app.turtleplayer.taste

import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta

/**
 * One song, whichever upload it comes from. YouTube often has the same recording as an official
 * video and as an audio-only upload with different ids; the identity (primary artist, canonical
 * title and version markers such as live or remix, see [TrackKey.fromMeta]) is the same for both,
 * so recommendations never offer both and a heard twin counts as heard.
 *
 * The identity is [TrackMeta.songIdentity], memoized per instance; this cache only saves
 * recomputing it across instances of the same track ([capacity] most recent). Not thread-safe:
 * each engine uses its own, under its lock. Code that may run on any thread reads
 * [TrackMeta.songIdentity] instead.
 */
class SongKeys(private val capacity: Int = 20_000) {
    private val cache = LinkedHashMap<TrackKey, TrackKey>()

    fun of(track: TrackMeta): TrackKey {
        cache[track.key]?.let { return it }
        val identity = track.songIdentity
        if (cache.size >= capacity) cache.remove(cache.keys.first())
        cache[track.key] = identity
        return identity
    }
}
