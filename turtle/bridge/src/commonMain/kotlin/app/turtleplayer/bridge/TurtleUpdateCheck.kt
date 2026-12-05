package app.turtleplayer.bridge

import com.metrolist.shared.network.bodyAsTextLimited
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.update.ReleaseVersion
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Clock

/**
 * Whether a newer Turtle is out, for an app that cannot update itself: on an iPhone or iPad Turtle
 * is a file installed with a sideloading tool. (Android and desktop have upstream's updaters,
 * pointed at Turtle's releases by HOOKS.md #64 and #65.)
 *
 * It asks GitHub for Turtle's latest release, at most once an hour and only at start. A release
 * counts only when it is newer than the installed app and carries a file for this platform, so a
 * release published without an iOS build is not offered to an iPhone. Each version is offered
 * once. The request is the one `turtle/docs/privacy.md` lists as "GitHub (update check)".
 */
object TurtleUpdateCheck {
    /** A newer release: its version, and the page to get it from (always under [TurtleRelease.RELEASES_PAGE]). */
    data class Newer(val version: String, val page: String)

    /** GitHub leaves drafts and prereleases out of `releases/latest`. */
    const val LATEST = "${TurtleRelease.RELEASES_API}/releases/latest"

    private const val CHECK_INTERVAL_MS = 60 * 60 * 1_000L

    /** One release's answer is a few kilobytes plus its notes. */
    private const val ANSWER_LIMIT = 1024 * 1024

    internal var http: suspend (url: String) -> String? = ::get

    private val client by lazy { createHttpClient() }

    /**
     * The newer release in [body], GitHub's answer for the latest one, or null: when it is not newer
     * than [installed], has no file ending in [fileSuffix], was already offered ([announced]), or
     * the answer is not a release at all.
     */
    fun newer(body: String, installed: String, announced: String, fileSuffix: String): Newer? {
        val release = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val tag = release.text("tag_name") ?: return null
        val latest = ReleaseVersion.parse(tag) ?: return null
        val mine = ReleaseVersion.parse(installed) ?: return null
        if (latest <= mine) return null
        val files = (release["assets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("name") }
        if (files.none { it.endsWith(fileSuffix, ignoreCase = true) }) return null
        val version = tag.removePrefix("v")
        if (version == announced) return null
        // Only Turtle's own releases are ever opened, whatever the answer says.
        val page = release.text("html_url")?.takeIf { it.startsWith("${TurtleRelease.RELEASES_PAGE}/") } ?: TurtleRelease.RELEASES_PAGE
        return Newer(version, page)
    }

    /** Whether to ask now. A last try in the future (a clock set back) does not hold the next one off. */
    fun due(nowMs: Long, lastAttemptMs: Long): Boolean = lastAttemptMs !in 1..nowMs || nowMs - lastAttemptMs >= CHECK_INTERVAL_MS

    /** Asks GitHub when a check is due, and returns the release to offer, if any. Never throws for a failed request. */
    suspend fun check(installed: String, fileSuffix: String): Newer? {
        val settings = Settings.shared
        if (!settings.updateNotifications) return null
        val now = Clock.System.now().toEpochMilliseconds()
        if (!due(now, settings.lastUpdateCheckAttemptTimestamp)) return null
        settings.lastUpdateCheckAttemptTimestamp = now
        val body = http(LATEST) ?: return null
        return newer(body, installed, settings.lastNotifiedUpdateVersion, fileSuffix)
    }

    /** The person has seen the offer for [version]; it is not made again. */
    fun offered(version: String) {
        Settings.shared.lastNotifiedUpdateVersion = version
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private suspend fun get(url: String): String? =
        try {
            client.prepareGet(url) { header(HttpHeaders.Accept, "application/vnd.github+json") }.execute { response ->
                if (response.status.isSuccess()) response.bodyAsTextLimited(ANSWER_LIMIT) else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
