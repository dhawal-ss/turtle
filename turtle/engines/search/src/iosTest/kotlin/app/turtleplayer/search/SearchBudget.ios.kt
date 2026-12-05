package app.turtleplayer.search

import kotlin.experimental.ExperimentalNativeApi

// Test binaries are debug builds: unoptimised code on a shared simulator measures the build, not the
// index. The search still runs there and prints its times; the budget is held on an optimised binary.
@OptIn(ExperimentalNativeApi::class)
internal actual val worstQueryBudgetMs: Long? = if (Platform.isDebugBinary) null else 200
