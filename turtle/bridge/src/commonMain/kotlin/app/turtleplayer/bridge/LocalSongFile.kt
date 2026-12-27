package app.turtleplayer.bridge

/**
 * Whether the file behind a song from the listener's own files (an imported playlist keeps its address
 * in `endpointParams`) can be read now: files get moved and deleted, and memory cards come out.
 */
internal expect fun localSongFileReadable(address: String?): Boolean
