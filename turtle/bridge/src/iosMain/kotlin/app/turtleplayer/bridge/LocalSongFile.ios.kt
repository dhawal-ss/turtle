package app.turtleplayer.bridge

/** iOS has no check of stored files to ask (TurtleRuntime.playsOffline answers null first), so this never says yes. */
internal actual fun localSongFileReadable(address: String?): Boolean = false
