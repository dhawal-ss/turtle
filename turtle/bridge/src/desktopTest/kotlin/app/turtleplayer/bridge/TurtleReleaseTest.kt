package app.turtleplayer.bridge

import com.metrolist.shared.turtle.TurtleDesktopPaths
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Release identity stays consistent across the updaters, branding.properties, the changelog and the README. */
class TurtleReleaseTest {
    // Gradle runs these tests from turtle/bridge.
    private val turtleDir = File("..").canonicalFile
    private val repoDir = turtleDir.parentFile

    private fun branding(): Properties = Properties().apply { File(turtleDir, "branding.properties").reader().use(::load) }

    @Test
    fun updaterEndpointsAreBuiltFromTheRepository() {
        assertEquals("https://api.github.com/repos/" + TurtleRelease.REPOSITORY, TurtleRelease.RELEASES_API)
        assertEquals("https://github.com/" + TurtleRelease.REPOSITORY + "/releases", TurtleRelease.RELEASES_PAGE)
    }

    @Test
    fun theRepositoryIsAnOwnerSlashRepoNameAndNotUpstreams() {
        assertTrue(Regex("[A-Za-z0-9-]+/[A-Za-z0-9._-]+").matches(TurtleRelease.REPOSITORY), TurtleRelease.REPOSITORY)
        for (value in listOf(TurtleRelease.REPOSITORY, TurtleRelease.RELEASES_API, TurtleRelease.RELEASES_PAGE, TurtleRelease.PRIVACY_POLICY)) {
            assertFalse("MetrolistGroup" in value, value)
        }
    }

    @Test
    fun brandingHoldsAPermanentAppIdAPositiveVersionCodeAndASemanticVersion() {
        val branding = branding()
        val applicationId = branding.getProperty("androidApplicationId")
        assertEquals("app.turtleplayer", applicationId, "the Android application id is permanent once shipped")
        val versionCode = branding.getProperty("androidVersionCode").toInt()
        assertTrue(versionCode >= 1)
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(branding.getProperty("version")), branding.getProperty("version"))
    }

    /** Upstream restarts the app when Java's crash log isn't set to the app's own folder (HOOKS.md #92). */
    @Test
    fun theLinuxLauncherLogsWhereTheAppExpectsIt() {
        val launcher = File(repoDir, "desktopApp/packaging-launchers.gradle.kts").readText()
        val state = TurtleDesktopPaths.root("Linux", localAppData = null, userHome = "/home/me").resolve("state")
        val expected = state.invariantSeparatorsPath.substringAfter("/home/me/") + "/metrolist/logs"
        assertTrue("*) METROLIST_LOG_DIR=\"\$HOME/$expected\" ;;" in launcher, "the Linux launcher must use ~/$expected")
    }

    /** The names of files Turtle hands to people, and of its Linux window: an upstream merge can bring the old ones back (HOOKS.md #108). */
    @Test
    fun theFilesAndWindowsPeopleSeeSayTurtle() {
        val old = Regex(
            "metrolist[-_](backup|crash|logs|playback|statistics|wrapped|diagnostics)[-_\"$.]" +
                "|\"Metrolist/(Downloads|Cache)\"|/Metrolist/Automatic Backups|MediaPlayer2\\.metrolist|\"User-Agent\", \"Metrolist",
        )
        // Where a file only passes through on its way, or is cleaned up after an older version.
        val internal = listOf("File(context.cacheDir, \"metrolist-backup-", "createTempDirectory(\"metrolist-wrapped-", "startsWith(\"metrolist-\")")
        val found = listOf("androidApp/src/main/kotlin", "desktopApp/src/jvmMain/kotlin", "shared/src")
            .flatMap { File(repoDir, it).walkTopDown().toList() }
            .filter { it.extension == "kt" && "Test" !in it.invariantSeparatorsPath.substringAfter("/src/") }
            .flatMap { file -> file.readLines().filter { line -> old.containsMatchIn(line) && internal.none { it in line } }.map { file.name + ": " + it.trim() } }
        assertEquals(emptyList(), found)

        val launcher = File(repoDir, "desktopApp/packaging-launchers.gradle.kts").readText()
        val main = File(repoDir, "desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt").readText()
        // The menu entry finds its window by this name, so both change or neither does.
        assertTrue("StartupWMClass=Turtle" in launcher && "\"awt.app.id\", \"Turtle\"" in main, "the Linux window and its menu entry must both be Turtle")
    }

    @Test
    fun theChangelogHasASectionForTheCurrentVersion() {
        val version = branding().getProperty("version")
        val changelog = File(turtleDir, "docs/changelog.md").readLines()
        val heading = Regex("^## ${Regex.escape(version)}(\\s.*)?$")
        assertTrue(changelog.any(heading::matches), "turtle/docs/changelog.md needs a '## $version' section")
    }

    @Test
    fun thePrivacyPolicyLinkPointsAtTurtlesOwnPage() {
        assertEquals("https://dhawal.org/turtle/privacy/", TurtleRelease.PRIVACY_POLICY)
        // The page that address serves is built from this file; the Markdown copy is the same policy.
        val page = File(repoDir, "turtle/site/privacy/index.html")
        val policy = File(repoDir, "turtle/docs/privacy.md")
        assertTrue(page.isFile, "turtle/site/privacy/index.html must exist: the app links to the page built from it")
        assertTrue(policy.isFile, "turtle/docs/privacy.md must exist")
        // Both name what the updater calls and where crash reports go.
        for (file in listOf(page, policy)) {
            val text = file.readText()
            assertTrue("api.github.com/repos/${TurtleRelease.REPOSITORY}" in text, "${file.name} must name the update check's endpoint")
            assertTrue("Sentry" in text, "${file.name} must name the crash-report receiver")
        }
    }

    @Test
    fun firstRunOpensTurtlesPrivacyPolicyOnEveryPlatform() {
        // Upstream's first-run screens carry the link themselves (HOOKS.md #80, #81).
        val screens = listOf(
            "shared/src/commonMain/kotlin/com/metrolist/shared/ui/onboarding/OnboardingContent.kt",
            "desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/DesktopOnboarding.kt",
        )
        for (path in screens) {
            val text = File(repoDir, path).readText()
            assertFalse("metrolist.cc/privacy" in text, "$path still opens upstream's privacy policy")
            assertTrue("TurtleLinks.PRIVACY_POLICY" in text, "$path must open Turtle's privacy policy")
        }
    }

    @Test
    fun theReadmeDownloadLinksPointAtTurtlesReleases() {
        val readme = File(repoDir, "README.md").readText()
        assertTrue("github.com/${TurtleRelease.REPOSITORY}/releases" in readme)
        assertFalse("MetrolistGroup/Metrolist/releases" in readme)
    }
}
