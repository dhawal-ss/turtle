package app.turtleplayer.bridge

import kotlinx.coroutines.CoroutineScope

// The drive log exists for Android's power rules (Doze, app standby, makers' task killers). None apply here.
internal actual fun driveLogSink(): DriveLogSink? = null

internal actual fun startPlatformSignals(scope: CoroutineScope) = Unit

internal actual val supportsPlaybackDiagnostics: Boolean = false
