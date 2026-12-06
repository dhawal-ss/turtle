package app.turtleplayer.ui

/**
 * Starts Turtle's part in keeping the app up to date, once per launch ([TurtleUi.install]).
 *
 * - Desktop: Turtle downloads and installs its own updates (`TurtleDesktopUpdates`).
 * - Android: upstream's updater downloads and installs them; Turtle turns its automatic install on.
 * - iOS: nothing here. `TurtleIos` asks for a newer release and offers the releases page.
 */
internal expect fun startPlatformUpdates()
