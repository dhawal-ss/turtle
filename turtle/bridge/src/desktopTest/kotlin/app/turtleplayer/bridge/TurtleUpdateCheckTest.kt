package app.turtleplayer.bridge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurtleUpdateCheckTest {
    private fun release(tag: String, vararg files: String, page: String = "${TurtleRelease.RELEASES_PAGE}/tag/$tag") =
        """{"tag_name":"$tag","html_url":"$page","body":"notes","assets":[${files.joinToString(",") { """{"name":"$it","size":1}""" }}]}"""

    private fun newer(body: String, installed: String = "1.2.0", announced: String = "") =
        TurtleUpdateCheck.newer(body, installed, announced, ".ipa")

    @Test
    fun aNewerReleaseWithAnIosFileIsOffered() {
        val found = newer(release("v1.3.0", "Turtle.apk", "Turtle.ipa"))
        assertEquals(TurtleUpdateCheck.Newer("1.3.0", "${TurtleRelease.RELEASES_PAGE}/tag/v1.3.0"), found)
    }

    @Test
    fun aReleaseWithoutAnIosFileIsNotOfferedToAnIphone() {
        assertNull(newer(release("v1.3.0", "Turtle.apk", "Turtle-windows.zip")))
        assertNull(newer(release("v1.3.0")))
        assertNull(newer("""{"tag_name":"v1.3.0","html_url":"x"}"""))
    }

    @Test
    fun theSameOrAnOlderReleaseIsNotOffered() {
        assertNull(newer(release("v1.2.0", "Turtle.ipa")))
        assertNull(newer(release("v1.1.9", "Turtle.ipa")))
        assertNull(newer(release("v1.3.0", "Turtle.ipa"), installed = "1.3.0"))
    }

    @Test
    fun aVersionIsOfferedOnce() {
        assertNull(newer(release("v1.3.0", "Turtle.ipa"), announced = "1.3.0"))
        assertEquals("1.4.0", newer(release("v1.4.0", "Turtle.ipa"), announced = "1.3.0")?.version)
    }

    @Test
    fun onlyTurtlesOwnReleasesPageIsEverOpened() {
        val elsewhere = newer(release("v1.3.0", "Turtle.ipa", page = "https://example.com/turtle"))
        assertEquals(TurtleRelease.RELEASES_PAGE, elsewhere?.page)
        val lookalike = newer(release("v1.3.0", "Turtle.ipa", page = "${TurtleRelease.RELEASES_PAGE}.evil.example/tag/v1.3.0"))
        assertEquals(TurtleRelease.RELEASES_PAGE, lookalike?.page)
    }

    @Test
    fun anAnswerThatIsNotAReleaseOffersNothing() {
        assertNull(newer(""))
        assertNull(newer("not json"))
        assertNull(newer("[]"))
        assertNull(newer("""{"message":"Not Found"}"""))
        assertNull(newer("""{"tag_name":7,"assets":"none"}"""))
        assertNull(newer(release("nightly", "Turtle.ipa")))
        assertNull(newer(release("v1.3.0", "Turtle.ipa"), installed = "unknown"))
    }

    @Test
    fun theOfferCarriesThisPlatformsFileWithGitHubsDigest() {
        val digest = "ab".repeat(32)
        val download = "${TurtleRelease.RELEASES_PAGE}/download/v1.3.0/Turtle-windows-x64.zip"
        val body = """{"tag_name":"v1.3.0","html_url":"${TurtleRelease.RELEASES_PAGE}/tag/v1.3.0","assets":[
            {"name":"Turtle-ios.ipa","size":5,"browser_download_url":"${TurtleRelease.RELEASES_PAGE}/download/v1.3.0/Turtle-ios.ipa"},
            {"name":"Turtle-windows-x64.zip","size":42,"digest":"sha256:${digest.uppercase()}","browser_download_url":"$download"}]}"""
        val asset = TurtleUpdateCheck.newer(body, "1.2.0", "", "-windows-x64.zip")?.asset
        assertEquals(TurtleUpdateCheck.Asset("Turtle-windows-x64.zip", download, 42, digest), asset)
    }

    @Test
    fun aFileFromAnywhereButTurtlesReleasesIsNeverDownloaded() {
        fun assetAt(url: String, extra: String = "") = TurtleUpdateCheck.newer(
            """{"tag_name":"v1.3.0","assets":[{"name":"Turtle-linux-x64.AppImage","size":9,"browser_download_url":"$url"$extra}]}""",
            "1.2.0", "", "-linux-x64.AppImage",
        )?.asset
        assertNull(assetAt("https://example.com/Turtle-linux-x64.AppImage"))
        assertNull(assetAt("${TurtleRelease.RELEASES_PAGE}.evil.example/download/x"))
        // Without GitHub's digest the file is still named, so desktop can fall back to the releases page.
        assertNull(assetAt("${TurtleRelease.RELEASES_PAGE}/download/v1.3.0/Turtle-linux-x64.AppImage")?.sha256)
        assertNull(assetAt("${TurtleRelease.RELEASES_PAGE}/download/v1.3.0/x", extra = ""","digest":"md5:abc"""")?.sha256)
    }

    @Test
    fun itAsksAtMostOnceAnHour() {
        val hour = 60 * 60 * 1_000L
        assertTrue(TurtleUpdateCheck.due(nowMs = 10 * hour, lastAttemptMs = 0))
        assertFalse(TurtleUpdateCheck.due(nowMs = 10 * hour, lastAttemptMs = 10 * hour - 1))
        assertFalse(TurtleUpdateCheck.due(nowMs = 10 * hour, lastAttemptMs = 9 * hour + 1))
        assertTrue(TurtleUpdateCheck.due(nowMs = 10 * hour, lastAttemptMs = 9 * hour))
        // A clock set back must not silence the check for good.
        assertTrue(TurtleUpdateCheck.due(nowMs = 10 * hour, lastAttemptMs = 11 * hour))
    }

    @Test
    fun theAddressIsTurtlesOwnRepository() {
        assertEquals("https://api.github.com/repos/${TurtleRelease.REPOSITORY}/releases/latest", TurtleUpdateCheck.LATEST)
    }
}
