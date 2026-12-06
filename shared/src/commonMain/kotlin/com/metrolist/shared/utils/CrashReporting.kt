package com.metrolist.shared.utils

import com.metrolist.shared.BuildConfig

// Turtle: crash reporting is off in every build until Turtle has its own Sentry project (HOOKS.md #86).
@Suppress("UNUSED_PARAMETER")
fun isCrashReportingAvailable(appVersion: String = BuildConfig.APP_VERSION): Boolean = false
