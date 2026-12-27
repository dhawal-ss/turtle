package com.metrolist.desktop.storage

import com.metrolist.shared.turtle.TurtleBrokenFiles
import java.io.File

private fun File.stamp() = "${length()}:${lastModified()}"

/** Turtle: this file didn't play and hasn't changed since (TurtleBrokenFiles, turtle/HOOKS.md #105). */
internal fun isKnownBroken(file: File): Boolean = TurtleBrokenFiles.isBroken(file.absolutePath) { file.stamp() }

internal fun markBroken(file: File) = TurtleBrokenFiles.mark(file.absolutePath, file.stamp())
