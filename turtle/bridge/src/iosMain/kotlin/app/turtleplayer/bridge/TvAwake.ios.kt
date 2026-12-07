package app.turtleplayer.bridge

/** iOS keeps playing when the screen locks. */
internal actual fun tvScreenLock(): ScreenLock? = null
