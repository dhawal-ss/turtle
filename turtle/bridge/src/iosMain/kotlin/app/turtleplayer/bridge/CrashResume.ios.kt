package app.turtleplayer.bridge

// iOS does not say how the last process ended, and an app it suspended cannot start playing by itself.
internal actual fun previousExit(): CrashResume.Exit? = null

internal actual suspend fun resumeOwnPlayback(): Boolean = false
