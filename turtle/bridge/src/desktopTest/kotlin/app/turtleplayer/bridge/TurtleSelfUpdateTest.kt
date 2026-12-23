package app.turtleplayer.bridge

import app.turtleplayer.bridge.TurtleSelfUpdate.Installation
import app.turtleplayer.bridge.TurtleSelfUpdate.Kind
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurtleSelfUpdateTest {
    // An apostrophe in the path, as in a Windows user name, must survive both scripts' quoting.
    private val temp: File = Files.createTempDirectory("turtle update's test").toFile()
    private val windows = System.getProperty("os.name").startsWith("Windows")

    @AfterTest
    fun cleanUp() {
        temp.deleteRecursively()
    }

    @Test
    fun eachPlatformAsksForItsOwnFile() {
        assertEquals("-windows-x64.zip", TurtleSelfUpdate.fileSuffix("Windows 11", "amd64"))
        assertEquals("-macos-arm64.dmg", TurtleSelfUpdate.fileSuffix("Mac OS X", "aarch64"))
        assertEquals("-macos-x64.dmg", TurtleSelfUpdate.fileSuffix("Mac OS X", "x86_64"))
        assertEquals("-linux-x64.AppImage", TurtleSelfUpdate.fileSuffix("Linux", "amd64"))
        // No build for these, so they get the releases page.
        assertNull(TurtleSelfUpdate.fileSuffix("Windows 11", "aarch64"))
        assertNull(TurtleSelfUpdate.fileSuffix("Linux", "aarch64"))
        assertNull(TurtleSelfUpdate.fileSuffix("FreeBSD", "amd64"))
    }

    @Test
    fun aReleasedWindowsFolderCanUpdateItself() {
        val root = windowsFolder("old")
        val found = assertNotNull(TurtleSelfUpdate.installation("Windows 11", File(root, "Turtle.exe").path, null))
        assertEquals(Kind.WINDOWS_FOLDER, found.kind)
        assertEquals(root.absoluteFile, found.target)
        assertEquals(File(root, TurtleSelfUpdate.WORK_DIR), found.work)
    }

    @Test
    fun aDevelopmentRunOrAStrayLauncherCannot() {
        assertNull(TurtleSelfUpdate.installation("Windows 11", null, null))
        val bare = File(temp, "bare").apply { mkdirs() }
        File(bare, "Turtle.exe").writeText("x")
        assertNull(TurtleSelfUpdate.installation("Windows 11", File(bare, "Turtle.exe").path, null), "no manifest, no app folder")
        assertNull(TurtleSelfUpdate.installation("Linux", null, null), "not an AppImage")
        assertNull(TurtleSelfUpdate.installation("Linux", null, File(temp, "missing.AppImage").path))
        assertNull(TurtleSelfUpdate.installation("Mac OS X", File(temp, "bin/java").path, null), "not inside an app bundle")
    }

    @Test
    fun anAppImageAndAMacBundleAreFound() {
        val appImage = File(temp, "Turtle.AppImage").apply { writeText("x") }
        val linux = assertNotNull(TurtleSelfUpdate.installation("Linux", null, appImage.path))
        assertEquals(Kind.LINUX_APPIMAGE, linux.kind)
        assertEquals(File(temp, ".turtle-update-Turtle.AppImage").absoluteFile, linux.work.absoluteFile)

        val launcher = File(temp, "Turtle.app/Contents/MacOS/Turtle").apply { parentFile.mkdirs(); writeText("x") }
        val mac = assertNotNull(TurtleSelfUpdate.installation("Mac OS X", launcher.path, null))
        assertEquals(Kind.MAC_BUNDLE, mac.kind)
        assertEquals("Turtle.app", mac.target.name)
    }

    @Test
    fun aDownloadIsKeptOnlyWhenItMatchesGitHub() {
        val install = Installation(Kind.WINDOWS_FOLDER, windowsFolder("old"), File("Turtle.exe"))
        val bytes = "the new Turtle".toByteArray()
        val good = asset(bytes)
        val file = TurtleSelfUpdate.download(install, good, open = { ByteArrayInputStream(bytes) })
        assertEquals("the new Turtle", file.readText())

        assertFailsWith<IOException>("tampered") {
            TurtleSelfUpdate.download(install, good, open = { ByteArrayInputStream("the bad Turtle".toByteArray()) })
        }
        assertFailsWith<IOException>("cut short") {
            TurtleSelfUpdate.download(install, good, open = { ByteArrayInputStream(bytes.copyOf(5)) })
        }
        assertFailsWith<IOException>("longer than GitHub says") {
            TurtleSelfUpdate.download(install, good, open = { ByteArrayInputStream(bytes + bytes) })
        }
        assertFailsWith<IllegalArgumentException>("no digest") {
            TurtleSelfUpdate.download(install, good.copy(sha256 = null), open = { ByteArrayInputStream(bytes) })
        }
        assertFalse(File(install.work, "download.part").exists(), "a refused download is not left behind")
    }

    /** The download as an installed copy makes it: over HTTP, through a redirect like GitHub's to the file's host. */
    @Test
    fun aDownloadFollowsARedirectAndRefusesAFailedResponse() {
        val bytes = "the new Turtle, over the network".toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/download") { exchange ->
            exchange.responseHeaders.add("Location", "/file")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/file") { exchange ->
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/gone") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val install = Installation(Kind.WINDOWS_FOLDER, windowsFolder("old"), File("Turtle.exe"))
            val file = TurtleSelfUpdate.download(install, asset(bytes).copy(url = "$base/download"))
            assertEquals("the new Turtle, over the network", file.readText())
            assertFailsWith<IOException>("a 404 is not a download") {
                TurtleSelfUpdate.download(install, asset(bytes).copy(url = "$base/gone"))
            }
            assertFalse(File(install.work, "download.part").exists(), "a refused download is not left behind")
        } finally {
            server.stop(0)
        }
    }

    /**
     * The runtime packed into the released apps holds only the modules desktopApp's build lists.
     * `java.net.http` is not one of them, and using it once made every released desktop copy fail to
     * load its updater, while these tests passed on a full JDK.
     */
    @Test
    fun turtlesDesktopCodeUsesOnlyWhatThePackedRuntimeHas() {
        val absent = listOf("java.net.http.", "com.sun.net.httpserver.", "java.rmi.", "javax.script.")
        val sources = listOf("bridge/src/desktopMain", "bridge/src/jvmSharedMain", "ui/src/desktopMain").map { File("..", it) }
        val offenders = sources.filter(File::isDirectory).flatMap { dir ->
            dir.walkTopDown().filter { it.extension == "kt" }.filter { file ->
                file.useLines { lines -> lines.any { line -> absent.any { line.trimStart().startsWith("import $it") } } }
            }.map { it.name }.toList()
        }
        assertTrue(sources.any(File::isDirectory), "the desktop sources were not found from ${File(".").absolutePath}")
        assertEquals(emptyList(), offenders, "these files import a Java module the released apps do not ship")
    }

    @Test
    fun aWindowsZipIsStagedOnlyWhenItIsAWholeTurtleFolder() {
        val root = windowsFolder("old")
        val install = Installation(Kind.WINDOWS_FOLDER, root, File(root, "Turtle.exe"))
        TurtleSelfUpdate.stage(install, zip("good.zip", packageFiles("new")), "0.2.0")
        assertEquals("new exe", File(install.staged, "Turtle.exe").readText())
        assertEquals("0.2.0", TurtleSelfUpdate.stagedVersion(install))

        assertFailsWith<IOException> {
            TurtleSelfUpdate.stage(install, zip("no-launcher.zip", mapOf("install-manifest.json" to "{}", "app/a.jar" to "a")), "0.2.0")
        }
        assertNull(TurtleSelfUpdate.stagedVersion(install), "a refused zip leaves nothing staged")
        assertFailsWith<IOException> {
            TurtleSelfUpdate.stage(install, zip("slip.zip", packageFiles("new") + ("../../escaped.txt" to "x")), "0.2.0")
        }
        assertFalse(File(root, "escaped.txt").exists(), "nothing lands outside the staging folder")
        assertNull(TurtleSelfUpdate.stagedVersion(install))
        assertFalse(install.staged.exists(), "a half-unpacked zip is removed")
    }

    /** Java refuses the shipped start-up cache when a jar's time is off, and unpacking changes them all. */
    @Test
    fun aStagedWindowsFolderKeepsItsStartCacheUsable() {
        val install = Installation(Kind.WINDOWS_FOLDER, windowsFolder("old"), File(temp, "Turtle/Turtle.exe"))
        val cached = packageFiles("new") + mapOf("app/turtle.aot" to "cache", "app/a.jar" to "a", "runtime/lib/modules" to "m")
        TurtleSelfUpdate.stage(install, zip("cached.zip", cached), "0.3.0")
        for (name in listOf("app/a.jar", "runtime/lib/modules")) {
            assertEquals(TurtleStartCache.FILE_TIME_MS, File(install.staged, name).lastModified(), name)
        }
        assertEquals(0, TurtleStartCache.repair(install.staged), "nothing left to change")

        val zone = File(install.staged, "app/a.jar").apply { setLastModified(TurtleStartCache.FILE_TIME_MS + 6 * 3_600_000L) }
        assertEquals(1, TurtleStartCache.repair(install.staged))
        assertEquals(TurtleStartCache.FILE_TIME_MS, zone.lastModified())

        // A package without the cache is left alone.
        assertEquals(0, TurtleStartCache.repair(install.target))
    }

    /** The script and the app must agree on the time, and on where Turtle keeps its error logs. */
    @Test
    fun theWindowsPackagingScriptMatchesTheApp() {
        val script = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "turtle/scripts/name-windows-launcher.ps1") }.first { it.isFile }.readText()
        val time = Regex("""fileTime = \[DateTime]::new\((\d+), (\d+), (\d+)""").find(script)!!.groupValues.drop(1).map(String::toInt)
        assertEquals(TurtleStartCache.FILE_TIME_MS, java.time.LocalDate.of(time[0], time[1], time[2]).toEpochDay() * 86_400_000L)
        // A full path on every system: Linux takes C:\Local for a relative one, and the app ignores those.
        val local = File("/Local").absoluteFile
        val state = com.metrolist.shared.turtle.TurtleDesktopPaths.root("Windows 11", local.path, "/Users/a").resolve("state")
        assertTrue(
            "\$LOCALAPPDATA/" + state.relativeTo(local).path.replace('\\', '/') + "/metrolist/logs/hs_err_pid%p.log" in script,
            "an error log path the app does not expect makes it start twice",
        )
    }

    @Test
    fun theWindowsSwapReplacesThePackageAndKeepsPortableData() {
        if (!windows) return
        val root = windowsFolder("old")
        val install = Installation(Kind.WINDOWS_FOLDER, root, File(root, "Turtle.exe"))
        TurtleSelfUpdate.stage(install, zip("new.zip", packageFiles("new")), "0.2.0")

        runScript(install, TurtleSelfUpdate.windowsScript(install, finishedPid(), relaunch = false))

        assertEquals("new exe", File(root, "Turtle.exe").readText())
        assertTrue(File(root, "app/new.jar").isFile)
        assertFalse(File(root, "app/old.jar").exists(), "the old app folder is replaced whole")
        assertEquals("my library", File(root, ".metrolist/library.db").readText(), "portable data is kept")
        assertTrue(File(root, "portable.txt").isFile)
        assertNull(TurtleSelfUpdate.stagedVersion(install))
        assertTrue(File(install.work, "update.log").readText().contains("Updated"))
    }

    @Test
    fun aWindowsSwapThatFailsPutsTheOldCopyBack() {
        if (!windows) return
        val root = windowsFolder("old")
        val install = Installation(Kind.WINDOWS_FOLDER, root, File(root, "Turtle.exe"))
        TurtleSelfUpdate.stage(install, zip("new.zip", packageFiles("new")), "0.2.0")

        // An open file in the app folder (another copy running, an antivirus scan) stops the move.
        FileInputStream(File(root, "app/old.jar")).use {
            runScript(install, TurtleSelfUpdate.windowsScript(install, finishedPid(), relaunch = false))
        }

        assertEquals("old exe", File(root, "Turtle.exe").readText())
        assertTrue(File(root, "app/old.jar").isFile)
        assertEquals("my library", File(root, ".metrolist/library.db").readText())
        assertTrue(File(install.work, "update.log").readText().contains("Update failed"))
    }

    @Test
    fun theAppImageSwap() {
        if (windows) return
        val appImage = File(temp, "Turtle.AppImage").apply { writeText("old") }
        val install = Installation(Kind.LINUX_APPIMAGE, appImage, appImage)
        val download = File(temp, "download.AppImage").apply { writeText("new") }
        TurtleSelfUpdate.stage(install, download, "0.2.0")

        runScript(install, TurtleSelfUpdate.unixScript(install, finishedPid(), relaunch = false))

        assertEquals("new", appImage.readText())
        assertTrue(appImage.canExecute())
        assertNull(TurtleSelfUpdate.stagedVersion(install))
    }

    @Test
    fun cleaningUpKeepsAStagedUpdate() {
        val root = windowsFolder("old")
        val install = Installation(Kind.WINDOWS_FOLDER, root, File(root, "Turtle.exe"))
        TurtleSelfUpdate.stage(install, zip("new.zip", packageFiles("new")), "0.2.0")
        File(install.work, "old").mkdirs()
        TurtleSelfUpdate.cleanUp(install)
        assertFalse(File(install.work, "old").exists())
        assertEquals("0.2.0", TurtleSelfUpdate.stagedVersion(install))
        TurtleSelfUpdate.discardStaged(install)
        assertNull(TurtleSelfUpdate.stagedVersion(install))
    }

    /** A released Windows folder, with portable mode's data beside it. */
    private fun windowsFolder(which: String): File {
        val root = File(temp, "Turtle").apply { mkdirs() }
        for ((path, text) in packageFiles(which)) File(root, path).apply { parentFile.mkdirs(); writeText(text) }
        File(root, "portable.txt").writeText("")
        File(root, ".metrolist/library.db").apply { parentFile.mkdirs(); writeText("my library") }
        return root
    }

    private fun packageFiles(which: String) = mapOf(
        "Turtle.exe" to "$which exe",
        "install-manifest.json" to """{"version":"$which"}""",
        "app/$which.jar" to which,
        "runtime/release" to which,
    )

    private fun zip(name: String, files: Map<String, String>): File {
        val file = File(temp, name)
        ZipOutputStream(file.outputStream()).use { out ->
            for ((path, text) in files) {
                out.putNextEntry(ZipEntry(path))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }

    private fun asset(bytes: ByteArray) = TurtleUpdateCheck.Asset(
        name = "Turtle-windows-x64.zip",
        url = "${TurtleRelease.RELEASES_PAGE}/download/v0.2.0/Turtle-windows-x64.zip",
        size = bytes.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
    )

    /** The pid of a process that has already ended, standing in for Turtle after it quits. */
    private fun finishedPid(): Long {
        val process = ProcessBuilder(if (windows) listOf("cmd", "/c", "exit") else listOf("true")).start()
        process.waitFor(30, TimeUnit.SECONDS)
        return process.pid()
    }

    private fun runScript(install: Installation, script: String) {
        val file = File(install.work, if (windows) "apply.ps1" else "apply.sh").apply { parentFile.mkdirs(); writeText(script) }
        val command = if (windows) {
            listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", file.path)
        } else {
            listOf("/bin/sh", file.path)
        }
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(2, TimeUnit.MINUTES), "the script finishes: $output")
    }
}
