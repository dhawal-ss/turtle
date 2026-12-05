package app.turtleplayer.bridge

import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

/** Settings > Accessibility > Motion > Reduce Motion. */
internal actual fun systemReducesMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
