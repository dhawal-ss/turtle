package app.turtleplayer.bridge

import androidx.sqlite.execSQL
import app.turtleplayer.bridge.DesktopDataMigration.Homes
import app.turtleplayer.bridge.DesktopDataMigration.Outcome
import com.metrolist.shared.db.JdbcSQLiteDriver
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopDataMigrationTest {
    private val root: File = Files.createTempDirectory("turtle-migration").toFile()
    private val old = homes("old")
    private val new = homes("new")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun homes(name: String) = Homes(File(root, "$name/data"), File(root, "$name/config"), File(root, "$name/state"))

    private fun File.write(
        relative: String,
        text: String,
    ): File = File(this, relative).apply { parentFile.mkdirs() }.also { it.writeText(text) }

    /** Every file under [dir] with its bytes, so a tree can be compared before and after. */
    private fun snapshot(dir: File): Map<String, String> =
        dir
            .walkTopDown()
            .filter(File::isFile)
            .associate { it.relativeTo(dir).invariantSeparatorsPath to it.readText() }

    private fun seedOldInstall() {
        old.data.write("metrolist/metrolist.db", "library")
        old.data.write("metrolist/metrolist.db-wal", "wal")
        old.data.write("metrolist/metrolist.db.lck", "held by a running app")
        old.data.write("metrolist/downloads/song1.m4a", "audio")
        old.data.write("turtleplayer/turtle.db", "turtle history")
        old.config.write(
            "metrolist/settings.properties",
            "a=1\nupdateCacheSource=desktop-github-releases-metrolist-v1\nsentryEnabled=true\ndesktopPendingOnboardingSentryConsent=true\n",
        )
        old.state.write("metrolist/secrets.properties", "innerTubeCookie=encrypted")
        old.state.write("metrolist/metrolist.lock", "")
        val song = File(old.data, "metrolist/downloads/song1.m4a").absolutePath
        old.state.write("metrolist/downloads.json", """[{"songId":"abc","audioFilePath":${jsonString(song)},"size":5}]""")
    }

    private fun jsonString(value: String) = "\"" + value.replace("\\", "\\\\") + "\""

    @Test
    fun copiesEveryOldTreeIntoTurtlesOwnFolderAndLeavesTheSourceUntouched() {
        seedOldInstall()
        val before = snapshot(File(root, "old"))

        val steps = DesktopDataMigration.migrate(old, new)

        assertEquals(List(4) { Outcome.COPIED }, steps.map { it.outcome })
        assertEquals(before, snapshot(File(root, "old")), "the old install is never changed")
        assertEquals("library", File(new.data, "metrolist/metrolist.db").readText())
        assertEquals("wal", File(new.data, "metrolist/metrolist.db-wal").readText(), "the WAL travels with its database")
        assertEquals("audio", File(new.data, "metrolist/downloads/song1.m4a").readText())
        assertEquals("turtle history", File(new.data, "turtleplayer/turtle.db").readText())
        assertEquals("innerTubeCookie=encrypted", File(new.state, "metrolist/secrets.properties").readText(), "sign-in carries over")
    }

    @Test
    fun lockFilesOfARunningAppAreNotCopied() {
        seedOldInstall()
        DesktopDataMigration.migrate(old, new)
        assertFalse(File(new.data, "metrolist/metrolist.db.lck").exists())
        assertFalse(File(new.state, "metrolist/metrolist.lock").exists())
    }

    @Test
    fun upstreamOnlySettingsAreDroppedSoNeitherUpdatesNorCrashReportConsentCarryOver() {
        seedOldInstall()
        DesktopDataMigration.migrate(old, new)
        val settings = File(new.config, "metrolist/settings.properties").readText()
        assertEquals("a=1\n", settings, "updateCacheSource and both Sentry consent keys are dropped; other settings stay byte for byte")
        val oldSettings = File(old.config, "metrolist/settings.properties").readText()
        assertTrue("sentryEnabled=true" in oldSettings, "the old install is never changed")
    }

    @Test
    fun upstreamsLeftoverPendingSettingsAreCleanedToo() {
        // Upstream loads this file before settings.properties when a save left it behind.
        val pending =
            old.config.write(
                "metrolist/.settings.properties.pending",
                "a=1\nupdateCacheSource=desktop-github-releases-metrolist-v1\nsentryEnabled=true\ndesktopPendingOnboardingSentryConsent=true\n",
            )
        val before = pending.readText()

        DesktopDataMigration.migrate(old, new)

        assertEquals("a=1\n", File(new.config, "metrolist/.settings.properties.pending").readText())
        assertEquals(before, pending.readText(), "the old install is never changed")
    }

    @Test
    fun droppingSettingsKeepsWindowsLineEndings() {
        old.config.write("metrolist/settings.properties", "a=1\r\nsentryEnabled=true\r\nb=2\r\n")
        DesktopDataMigration.migrate(old, new)
        assertEquals("a=1\r\nb=2\r\n", File(new.config, "metrolist/settings.properties").readText())
    }

    @Test
    fun downloadPathsPointAtTheCopiedFiles() {
        seedOldInstall()
        DesktopDataMigration.migrate(old, new)
        val catalog = File(new.state, "metrolist/downloads.json").readText()
        val copied = File(new.data, "metrolist/downloads/song1.m4a").absolutePath
        assertTrue(jsonString(copied) in catalog, catalog)
        assertFalse(jsonString(File(old.data, "metrolist").absolutePath) in catalog, catalog)
        assertTrue("\"size\":5" in catalog, "other values are kept")
    }

    @Test
    fun aSecondRunDoesNothing() {
        seedOldInstall()
        DesktopDataMigration.migrate(old, new)
        // Turtle has run since: its own data must win over the old install's.
        File(new.data, "metrolist/metrolist.db").writeText("newer library")
        old.data.write("metrolist/added-later.txt", "x")
        val afterFirst = snapshot(File(root, "new"))

        val steps = DesktopDataMigration.migrate(old, new)

        assertEquals(List(4) { Outcome.ALREADY_MIGRATED }, steps.map { it.outcome })
        assertEquals(afterFirst, snapshot(File(root, "new")))
    }

    @Test
    fun aMissingOldTreeIsSkippedAndTheOthersStillCopy() {
        old.data.write("turtleplayer/turtle.db", "turtle history")
        val steps = DesktopDataMigration.migrate(old, new)
        assertEquals(
            listOf(Outcome.NOTHING_TO_COPY, Outcome.COPIED, Outcome.NOTHING_TO_COPY, Outcome.NOTHING_TO_COPY),
            steps.map { it.outcome },
        )
        assertFalse(File(new.data, "metrolist").exists(), "nothing is created for a tree that was never there")
    }

    @Test
    fun noStagingFoldersAreLeftBehind() {
        seedOldInstall()
        DesktopDataMigration.migrate(old, new)
        val leftovers = listOf(new.data, new.config, new.state).flatMap { it.listFiles().orEmpty().filter { f -> f.name.startsWith(".") } }
        assertEquals(emptyList(), leftovers)
    }

    @Test
    fun aStagingFolderFromACrashedRunIsReplacedByACompleteCopy() {
        seedOldInstall()
        val crashed = File(new.data, ".metrolist.turtle-migrating-1-1").apply { mkdirs() }
        File(crashed, "metrolist.db").writeText("half")
        crashed.setLastModified(0)

        val steps = DesktopDataMigration.migrate(old, new, nowMs = 10 * 60 * 60 * 1000L)

        assertEquals(Outcome.COPIED, steps.first().outcome)
        assertFalse(crashed.exists())
        assertEquals("library", File(new.data, "metrolist/metrolist.db").readText())
    }

    @Test
    fun homesSharedWithUpstreamThroughXdgVariablesAreLeftAlone() {
        seedOldInstall()
        val steps = DesktopDataMigration.migrate(old, old)
        assertEquals(emptyList(), steps)
    }

    @Test
    fun upstreamHomesFollowXdgVariablesAndOtherwiseItsFallbacks() {
        val absolute = File(root, "xdg-data").absolutePath
        val env = mapOf("XDG_DATA_HOME" to absolute, "XDG_CONFIG_HOME" to "relative/ignored")
        val homes = DesktopDataMigration.upstreamHomes(env::get, "/home/listener")
        assertEquals(File(absolute), homes.data)
        assertEquals(File("/home/listener", ".config"), homes.config, "a relative XDG value is ignored, as upstream does")
        assertEquals(File("/home/listener", ".local/state"), homes.state)
    }

    @Test
    fun aDatabaseStillOpenInARunningAppCopiesWithTheRowsInItsWal() {
        val database = File(old.data, "metrolist/metrolist.db").apply { parentFile.mkdirs() }
        // Metrolist (or an older Turtle) is still running: its connection holds the WAL and -shm open.
        JdbcSQLiteDriver().open(database.absolutePath).use { running ->
            running.execSQL("PRAGMA journal_mode = WAL")
            running.execSQL("PRAGMA wal_autocheckpoint = 0")
            running.execSQL("CREATE TABLE song (id TEXT PRIMARY KEY)")
            running.execSQL("INSERT INTO song VALUES ('a'), ('b')")
            assertTrue(File(database.path + "-wal").length() > 0, "the rows are only in the WAL")

            val steps = DesktopDataMigration.migrate(old, new)

            assertEquals(Outcome.COPIED, steps.first().outcome)
        }
        val copy = File(new.data, "metrolist/metrolist.db")
        val count =
            JdbcSQLiteDriver().open(copy.absolutePath).use { connection ->
                connection.prepare("SELECT COUNT(*) FROM song").use { if (it.step()) it.getLong(0) else -1L }
            }
        assertEquals(2L, count)
    }

    @Test
    fun aDatabaseThatFailsItsCheckIsNeverRenamedIntoPlace() {
        val database = File(old.data, "metrolist/metrolist.db").apply { parentFile.mkdirs() }
        // A torn copy: a SQLite header followed by pages that are not a database.
        database.writeBytes("SQLite format 3\u0000".toByteArray() + ByteArray(8192) { 0x5A })
        val before = snapshot(File(root, "old"))

        val steps = DesktopDataMigration.migrate(old, new)

        assertEquals(Outcome.FAILED, steps.first().outcome)
        assertFalse(File(new.data, "metrolist").exists(), "Turtle starts fresh rather than on a broken library")
        val leftovers =
            new.data
                .listFiles()
                .orEmpty()
                .filter { it.name.startsWith(".") }
        assertEquals(emptyList(), leftovers, "no staging is left behind")
        assertEquals(before, snapshot(File(root, "old")), "the old install is never changed")
    }

    @Test
    fun seedFirstLaunchWindowWritesTheWidthOnAFreshInstall() {
        DesktopDataMigration.seedFirstLaunchWindow(new.config) { null }

        val properties = Properties()
        File(new.config, "metrolist/settings.properties").inputStream().use { properties.load(it) }
        assertEquals("1280", properties.getProperty("savedWidth"), "wide enough for Shell to dock Now Playing")
        assertNull(properties.getProperty("savedHeight"), "the height stays upstream's, which fits 768-pixel screens")
    }

    private fun seededWidth(usableWidthDp: Int?): String? {
        DesktopDataMigration.seedFirstLaunchWindow(new.config) { usableWidthDp }
        val settings = File(new.config, "metrolist/settings.properties")
        if (!settings.exists()) return null
        return Properties().also { p -> settings.inputStream().use { p.load(it) } }.getProperty("savedWidth")
    }

    @Test
    fun aWideScreenGetsTheFullFirstWidth() {
        assertEquals("1280", seededWidth(1600))
    }

    @Test
    fun aMidWidthScreenGetsAFirstWindowNoWiderThanItself() {
        assertEquals("1150", seededWidth(1150))
    }

    @Test
    fun aNarrowScreenKeepsUpstreamsWidth() {
        // 1920x1080 at 175% or 1366x768 at 125%: a 1280dp window would hang off both edges.
        assertNull(seededWidth(1093))
        assertFalse(File(new.config, "metrolist").exists(), "nothing is written")
    }

    @Test
    fun seedFirstLaunchWindowLeavesAnExistingSettingsFileUntouched() {
        val settings = new.config.write("metrolist/settings.properties", "savedWidth=1080\nappLayout=2\n")
        val before = settings.readBytes()

        DesktopDataMigration.seedFirstLaunchWindow(new.config) { null }

        assertContentEquals(before, settings.readBytes())
    }

    @Test
    fun seedFirstLaunchWindowSkipsWhenAPendingFileExists() {
        new.config.write("metrolist/.settings.properties.pending", "savedWidth=1080\n")

        DesktopDataMigration.seedFirstLaunchWindow(new.config) { null }

        assertFalse(File(new.config, "metrolist/settings.properties").exists(), "upstream loads the pending file first")
    }

    @Test
    fun theScreenIsOnlyReadOnAFreshInstall() {
        var reads = 0
        new.config.write("metrolist/settings.properties", "savedWidth=1080\n")
        DesktopDataMigration.seedFirstLaunchWindow(new.config) {
            reads++
            1600
        }
        File(new.config, "metrolist/settings.properties").delete()
        new.config.write("metrolist/.settings.properties.pending", "savedWidth=1080\n")
        DesktopDataMigration.seedFirstLaunchWindow(new.config) {
            reads++
            1600
        }

        assertEquals(0, reads, "every later launch starts without touching the screen")
    }

    @Test
    fun windowsPixelsBecomeDp() {
        assertEquals(1280, DesktopDataMigration.pixelsToDp(1920, 144), "1920 pixels at 150%")
        assertEquals(1097, DesktopDataMigration.pixelsToDp(1920, 168), "1920 pixels at 175%, rounded down")
        assertEquals(1366, DesktopDataMigration.pixelsToDp(1366, 96))
        assertNull(DesktopDataMigration.pixelsToDp(1920, 0), "no DPI is unknown, not 1x")
        assertNull(DesktopDataMigration.pixelsToDp(0, 96))
    }

    @Test
    fun theStartupHookNeverStartsAwt() {
        // It runs before upstream's display, scale, toolkit and app identity setup, which AWT reads once.
        val source = File("src/desktopMain/kotlin/app/turtleplayer/bridge/DesktopDataMigration.kt").readText()
        assertFalse(Regex("""\bjava\.awt\b|\bjavax\.swing\b""").containsMatchIn(source), "no AWT or Swing in DesktopDataMigration")
    }

    @Test
    fun aMigratedInstallKeepsItsOwnWindowSize() {
        seedOldInstall()

        val steps = DesktopDataMigration.migrate(old, new)
        DesktopDataMigration.seedFirstLaunchWindow(new.config) { null }

        val config = steps.single { it.to == File(new.config, "metrolist") }
        assertEquals(Outcome.COPIED, config.outcome, "the seed runs after the copy and never blocks it")
        // The copy drops Metrolist's crash consent; the seed leaves a migrated settings file alone.
        assertEquals("a=1\n", File(new.config, "metrolist/settings.properties").readText())
    }
}
