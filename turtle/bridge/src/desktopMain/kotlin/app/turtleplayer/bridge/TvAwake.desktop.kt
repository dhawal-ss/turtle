package app.turtleplayer.bridge

/** Desktop screens have no screensaver that pauses music. */
internal actual fun tvScreenLock(): ScreenLock? = null
