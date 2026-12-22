package app.turtleplayer.bridge

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Turtle installing its own updates on Windows, macOS and Linux, from Turtle's releases.
 *
 * Upstream's desktop updater only installs through Metrolist's Windows installer, which Turtle does
 * not ship, so this is Turtle's own and needs no upstream line. It works on the packages Turtle
 * releases: the portable Windows folder (`Turtle-windows-x64.zip`), the macOS app (`Turtle-macos-*.dmg`)
 * and the Linux AppImage (`Turtle-linux-x64.AppImage`).
 *
 * 1. [installation] finds what is running and whether Turtle may write there. When it can't (a
 *    development run, a folder Turtle can't write to), the caller offers the releases page instead.
 * 2. [download] fetches the file into a work folder beside the app, refusing it unless its size and
 *    SHA-256 match what GitHub reports for the upload.
 * 3. [stage] unpacks it next to the installed copy.
 * 4. [applyOnExit] starts a small script once Turtle has quit: it waits for Turtle's process to end,
 *    swaps in the new copy and, for [restartNow], opens Turtle again. Only what the new package
 *    ships is replaced, so anything else in the folder (portable mode's `.metrolist` and
 *    `portable.txt`) is left as it is. A swap that fails part way puts the old copy back.
 *
 * Every step runs off the main thread and throws on failure; the caller falls back to the releases
 * page.
 */
object TurtleSelfUpdate {
    enum class Kind { WINDOWS_FOLDER, LINUX_APPIMAGE, MAC_BUNDLE }

    /**
     * An installed Turtle that can update itself. [target] is what gets replaced: the Windows folder,
     * the AppImage file or the `.app` bundle. [launcher] is what opens Turtle again.
     */
    data class Installation(val kind: Kind, val target: File, val launcher: File) {
        /** Where downloads, the unpacked copy, the old copy and the log go. Always beside [target]. */
        val work: File
            get() = when (kind) {
                Kind.WINDOWS_FOLDER -> File(target, WORK_DIR)
                else -> File(target.absoluteFile.parentFile, "$WORK_DIR-${target.name}")
            }

        /** The unpacked new copy, waiting for Turtle to quit. */
        val staged: File
            get() = when (kind) {
                Kind.WINDOWS_FOLDER -> File(work, "new")
                Kind.LINUX_APPIMAGE -> File(work, "new.AppImage")
                Kind.MAC_BUNDLE -> File(work, "new.app")
            }

        internal val stagedVersionFile: File get() = File(work, "staged-version")
    }

    const val WORK_DIR = ".turtle-update"

    /** The end of this platform's file name in a release, or null where Turtle publishes none. */
    fun fileSuffix(
        osName: String = System.getProperty("os.name").orEmpty(),
        arch: String = System.getProperty("os.arch").orEmpty(),
    ): String? {
        val x64 = arch.lowercase() in setOf("amd64", "x86_64")
        val arm64 = arch.lowercase() in setOf("aarch64", "arm64")
        return when {
            osName.startsWith("Windows", ignoreCase = true) -> if (x64) "-windows-x64.zip" else null
            osName.startsWith("Mac", ignoreCase = true) -> when {
                arm64 -> "-macos-arm64.dmg"
                x64 -> "-macos-x64.dmg"
                else -> null
            }
            osName.startsWith("Linux", ignoreCase = true) -> if (x64) "-linux-x64.AppImage" else null
            else -> null
        }
    }

    /**
     * The running Turtle, when it is one of the released packages and Turtle may write where it
     * lives; otherwise null. [appPath] is jpackage's launcher (`jpackage.app-path`), [appImage]
     * the AppImage's own path (`APPIMAGE`).
     */
    fun installation(
        osName: String = System.getProperty("os.name").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
        appImage: String? = System.getenv("APPIMAGE"),
    ): Installation? {
        val found = when {
            osName.startsWith("Windows", ignoreCase = true) -> {
                val launcher = appPath?.takeIf(String::isNotBlank)?.let(::File) ?: return null
                val root = launcher.absoluteFile.parentFile ?: return null
                // The released zip's own layout: its manifest, the launcher and the app beside them.
                if (!File(root, MANIFEST).isFile || !File(root, "app").isDirectory || !launcher.isFile) return null
                Installation(Kind.WINDOWS_FOLDER, root, launcher)
            }
            osName.startsWith("Linux", ignoreCase = true) -> {
                val file = appImage?.takeIf(String::isNotBlank)?.let(::File)?.absoluteFile ?: return null
                if (!file.isFile) return null
                Installation(Kind.LINUX_APPIMAGE, file, file)
            }
            osName.startsWith("Mac", ignoreCase = true) -> {
                val launcher = appPath?.takeIf(String::isNotBlank)?.let(::File)?.absoluteFile ?: return null
                // <name>.app/Contents/MacOS/<launcher>
                val bundle = launcher.parentFile?.parentFile?.parentFile ?: return null
                if (!bundle.name.endsWith(".app") || launcher.parentFile?.name != "MacOS") return null
                Installation(Kind.MAC_BUNDLE, bundle, bundle)
            }
            else -> null
        } ?: return null
        val parent = if (found.kind == Kind.WINDOWS_FOLDER) found.target else found.target.parentFile
        return found.takeIf { parent != null && writable(parent) }
    }

    /**
     * Downloads [asset] into [Installation.work] and returns the file. Throws unless the size and
     * SHA-256 match GitHub's, which a release made by Turtle's workflow always has.
     */
    fun download(
        installation: Installation,
        asset: TurtleUpdateCheck.Asset,
        onProgress: (Float) -> Unit = {},
        open: (URI) -> java.io.InputStream = ::openStream,
    ): File {
        val expected = requireNotNull(asset.sha256) { "GitHub gave no SHA-256 for ${asset.name}" }
        val work = installation.work.apply { mkdirs() }
        val partial = File(work, "download.part")
        val done = File(work, "download-" + asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val digest = MessageDigest.getInstance("SHA-256")
        var read = 0L
        try {
            open(URI(asset.url)).use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > asset.size) throw IOException("${asset.name} is larger than GitHub says")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        onProgress(read.toFloat() / asset.size)
                    }
                }
            }
            if (read != asset.size) throw IOException("${asset.name} stopped at $read of ${asset.size} bytes")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw IOException("${asset.name} doesn't match GitHub's SHA-256")
        } catch (e: Throwable) {
            // A refused or broken download is never left where it could be mistaken for a good one.
            partial.delete()
            throw e
        }
        done.delete()
        if (!partial.renameTo(done)) throw IOException("Couldn't keep the download")
        return done
    }

    /** Unpacks [downloaded] to [Installation.staged] for [version], replacing an earlier staged copy. */
    fun stage(installation: Installation, downloaded: File, version: String, run: (List<String>) -> Unit = ::runChecked) {
        val staged = installation.staged
        staged.deleteRecursively()
        installation.stagedVersionFile.delete()
        when (installation.kind) {
            Kind.WINDOWS_FOLDER -> {
                try {
                    unzip(downloaded, staged)
                } catch (e: Exception) {
                    staged.deleteRecursively()
                    throw e
                }
                // Must be a whole Turtle folder whose launcher is the one being replaced.
                if (!File(staged, MANIFEST).isFile || !File(staged, "app").isDirectory ||
                    !File(staged, installation.launcher.name).isFile
                ) {
                    staged.deleteRecursively()
                    throw IOException("The download isn't a Turtle Windows folder")
                }
                // So the first start after the update is already a quick one.
                runCatching { TurtleStartCache.repair(staged) }
            }
            Kind.LINUX_APPIMAGE -> {
                downloaded.copyTo(staged, overwrite = true)
                if (!staged.setExecutable(true, false)) throw IOException("Couldn't make the AppImage executable")
            }
            Kind.MAC_BUNDLE -> {
                val mount = File(installation.work, "mount").apply { deleteRecursively(); mkdirs() }
                run(listOf("hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.path, downloaded.path))
                try {
                    val app = mount.listFiles { f -> f.isDirectory && f.name.endsWith(".app") }?.singleOrNull()
                        ?: throw IOException("The disk image holds no single app")
                    run(listOf("ditto", app.path, staged.path))
                } finally {
                    runCatching { run(listOf("hdiutil", "detach", mount.path, "-force")) }
                }
                if (!File(staged, "Contents/MacOS").isDirectory) {
                    staged.deleteRecursively()
                    throw IOException("The disk image's app is incomplete")
                }
            }
        }
        downloaded.delete()
        installation.stagedVersionFile.writeText(version)
    }

    private val started = AtomicBoolean(false)
    private val hooked = AtomicBoolean(false)

    /**
     * Installs the staged copy once this process ends: right now, then opening Turtle again, when
     * [restartNow]; otherwise from a shutdown hook, whenever Turtle quits. Starts at most once.
     */
    fun applyOnExit(installation: Installation, restartNow: Boolean, pid: Long = ProcessHandle.current().pid()) {
        if (restartNow) {
            if (started.compareAndSet(false, true)) launch(installation, pid, relaunch = true)
        } else if (hooked.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(
                Thread({ if (started.compareAndSet(false, true)) runCatching { launch(installation, pid, relaunch = false) } }, "TurtleUpdate"),
            )
        }
    }

    /** The version staged and not installed yet, if any. */
    fun stagedVersion(installation: Installation): String? =
        installation.stagedVersionFile.takeIf { it.isFile && installation.staged.exists() }?.readText()?.trim()?.takeIf(String::isNotBlank)

    /** Removes what an update left behind (the old copy, downloads), keeping a staged copy and the log. */
    fun cleanUp(installation: Installation) {
        val keep = setOf(installation.staged.name, installation.stagedVersionFile.name, LOG)
        installation.work.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
    }

    /** Forgets a staged copy, such as one that is no newer than what runs now. */
    fun discardStaged(installation: Installation) {
        installation.staged.deleteRecursively()
        installation.stagedVersionFile.delete()
    }

    private fun launch(installation: Installation, pid: Long, relaunch: Boolean) {
        val windows = installation.kind == Kind.WINDOWS_FOLDER
        val script = File(installation.work, if (windows) "apply.ps1" else "apply.sh")
        script.writeText(if (windows) windowsScript(installation, pid, relaunch) else unixScript(installation, pid, relaunch))
        val command = if (windows) {
            listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", script.path)
        } else {
            listOf("nohup", "/bin/sh", script.path)
        }
        ProcessBuilder(command)
            .directory(installation.work)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.appendTo(File(installation.work, LOG)))
            .start()
    }

    /** PowerShell that swaps the staged folder's top-level entries into the Turtle folder. */
    internal fun windowsScript(installation: Installation, pid: Long, relaunch: Boolean): String {
        fun q(f: File) = "'" + f.absolutePath.replace("'", "''") + "'"
        val root = installation.target
        return """
            |${'$'}ErrorActionPreference = 'Stop'
            |${'$'}root = ${q(root)}
            |${'$'}work = ${q(installation.work)}
            |${'$'}new = ${q(installation.staged)}
            |${'$'}old = Join-Path ${'$'}work 'old'
            |${'$'}log = Join-Path ${'$'}work '$LOG'
            |function Write-Log(${'$'}m) { Add-Content -LiteralPath ${'$'}log -Value ("{0:o} {1}" -f (Get-Date), ${'$'}m) }
            |try { Wait-Process -Id $pid -Timeout $WAIT_SECONDS -ErrorAction SilentlyContinue } catch {}
            |if (Get-Process -Id $pid -ErrorAction SilentlyContinue) { Write-Log 'Turtle is still running; update left for next time'; exit 1 }
            |Start-Sleep -Milliseconds 500
            |${'$'}moved = New-Object System.Collections.Generic.List[string]
            |${'$'}placed = New-Object System.Collections.Generic.List[string]
            |${'$'}ok = ${'$'}false
            |try {
            |  if (Test-Path -LiteralPath ${'$'}old) { Remove-Item -LiteralPath ${'$'}old -Recurse -Force }
            |  New-Item -ItemType Directory -Path ${'$'}old | Out-Null
            |  foreach (${'$'}item in @(Get-ChildItem -LiteralPath ${'$'}new -Force)) {
            |    ${'$'}dest = Join-Path ${'$'}root ${'$'}item.Name
            |    if (Test-Path -LiteralPath ${'$'}dest) {
            |      Move-Item -LiteralPath ${'$'}dest -Destination (Join-Path ${'$'}old ${'$'}item.Name)
            |      ${'$'}moved.Add(${'$'}item.Name)
            |    }
            |    Move-Item -LiteralPath ${'$'}item.FullName -Destination ${'$'}dest
            |    ${'$'}placed.Add(${'$'}item.Name)
            |  }
            |  Remove-Item -LiteralPath (Join-Path ${'$'}work '${installation.stagedVersionFile.name}') -Force -ErrorAction SilentlyContinue
            |  Remove-Item -LiteralPath ${'$'}new -Recurse -Force -ErrorAction SilentlyContinue
            |  ${'$'}ok = ${'$'}true
            |  Write-Log 'Updated'
            |} catch {
            |  Write-Log ("Update failed, putting the old copy back: " + ${'$'}_)
            |  foreach (${'$'}n in ${'$'}placed) { Remove-Item -LiteralPath (Join-Path ${'$'}root ${'$'}n) -Recurse -Force -ErrorAction SilentlyContinue }
            |  foreach (${'$'}n in ${'$'}moved) { Move-Item -LiteralPath (Join-Path ${'$'}old ${'$'}n) -Destination (Join-Path ${'$'}root ${'$'}n) -ErrorAction SilentlyContinue }
            |}
            |${if (relaunch) "Start-Process -FilePath ${q(installation.launcher)} -WorkingDirectory ${'$'}root" else ""}
            |""".trimMargin()
    }

    /** POSIX shell that swaps the staged AppImage or app bundle into place. */
    internal fun unixScript(installation: Installation, pid: Long, relaunch: Boolean): String {
        fun q(f: File) = "'" + f.absolutePath.replace("'", "'\\''") + "'"
        val old = File(installation.work, if (installation.kind == Kind.MAC_BUNDLE) "old.app" else "old.AppImage")
        val reopen = when (installation.kind) {
            Kind.MAC_BUNDLE -> "open -n \"${'$'}target\""
            else -> "nohup \"${'$'}target\" >/dev/null 2>&1 &"
        }
        return """
            |#!/bin/sh
            |target=${q(installation.target)}
            |new=${q(installation.staged)}
            |old=${q(old)}
            |log=${q(File(installation.work, LOG))}
            |i=0
            |while kill -0 $pid 2>/dev/null; do
            |  i=${'$'}((i + 1))
            |  if [ "${'$'}i" -gt ${WAIT_SECONDS * 5} ]; then echo "${'$'}(date) Turtle is still running; update left for next time" >> "${'$'}log"; exit 1; fi
            |  sleep 0.2
            |done
            |rm -rf "${'$'}old"
            |if mv "${'$'}target" "${'$'}old"; then
            |  if mv "${'$'}new" "${'$'}target"; then
            |    rm -f ${q(installation.stagedVersionFile)}
            |    echo "${'$'}(date) Updated" >> "${'$'}log"
            |  else
            |    echo "${'$'}(date) Update failed, putting the old copy back" >> "${'$'}log"
            |    rm -rf "${'$'}target"
            |    mv "${'$'}old" "${'$'}target"
            |  fi
            |else
            |  echo "${'$'}(date) Update failed: couldn't move the old copy" >> "${'$'}log"
            |fi
            |${if (relaunch) reopen else ":"}
            |""".trimMargin()
    }

    private const val MANIFEST = "install-manifest.json"
    private const val LOG = "update.log"
    private const val WAIT_SECONDS = 120
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 60_000

    private fun writable(dir: File): Boolean {
        val probe = File(dir, ".turtle-write-check-${ProcessHandle.current().pid()}")
        return runCatching { probe.writeText(""); probe.delete() }.getOrDefault(false)
    }

    /** Unpacks [zip] into [into], refusing entries that would land outside it. */
    internal fun unzip(zip: File, into: File) {
        into.mkdirs()
        val root = into.canonicalFile
        ZipFile(zip).use { file ->
            for (entry in file.entries()) {
                val out = File(root, entry.name).canonicalFile
                if (out != root && !out.path.startsWith(root.path + File.separator)) throw IOException("Unsafe path in zip: ${entry.name}")
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile.mkdirs()
                    file.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
            }
        }
    }

    /**
     * HttpURLConnection on purpose: the runtime packed into the released apps has no `java.net.http`
     * module, so its HttpClient is missing there and this whole object would fail to load. It
     * follows GitHub's redirect to the file's own host by itself.
     */
    private fun openStream(uri: URI): java.io.InputStream {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        // Per read, not for the whole file: a slow line may take as long as it needs, a dead one may not.
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept", "application/octet-stream")
        val status = try {
            connection.responseCode
        } catch (e: IOException) {
            connection.disconnect()
            throw e
        }
        if (status !in 200..299) {
            connection.disconnect()
            throw IOException("Download returned $status")
        }
        return connection.inputStream
    }

    private fun runChecked(command: List<String>) {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(5, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            throw IOException("${command.first()} took too long")
        }
        if (process.exitValue() != 0) throw IOException("${command.first()} failed: ${output.take(300)}")
    }
}
