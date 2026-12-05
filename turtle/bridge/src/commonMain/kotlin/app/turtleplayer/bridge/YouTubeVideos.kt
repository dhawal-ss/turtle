package app.turtleplayer.bridge

import com.metrolist.innertubex.bodyAsJsonObjectLimited
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.GlobalInnerTube
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * YouTube's own search, for long spoken uploads. Everything else in the app searches YouTube Music,
 * which holds songs and their videos: of 24 well-known classics its video search had a full
 * reading of two, where YouTube had all 24 (checked 4 Dec 2026). The ids play like any other.
 *
 * The search is sent signed out: it is a catalogue lookup, and it should not land in the listener's
 * YouTube search history.
 */
internal object YouTubeVideos {
    /** YouTube's search filter for "Type: video" and "Duration: over 20 minutes". */
    private const val LONG_VIDEOS = "EgQQARgC"
    private const val RESPONSE_LIMIT = 8 * 1024 * 1024

    /** Long videos for [query] in YouTube's order; null when the search could not be made. */
    suspend fun long(query: String): List<SongItem>? =
        try {
            val response = GlobalInnerTube.instance.search(YouTubeClient.WEB, query = query, params = LONG_VIDEOS, setLogin = false)
            if (response.status.value in 200..299) parse(response.bodyAsJsonObjectLimited(RESPONSE_LIMIT)) else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    /** Every `videoRenderer` in a search response, in order. Live streams and premieres (no length) are left out. */
    internal fun parse(root: JsonElement): List<SongItem> {
        val found = ArrayList<SongItem>()
        val pending = ArrayDeque<JsonElement>().apply { add(root) }
        while (pending.isNotEmpty()) {
            when (val node = pending.removeFirst()) {
                is JsonObject -> {
                    (node["videoRenderer"] as? JsonObject)?.let { video(it)?.let(found::add) }
                    // Children go to the front, in order, so results keep YouTube's ranking.
                    node.entries.filter { it.key != "videoRenderer" }.map { it.value }.asReversed().forEach(pending::addFirst)
                }
                is JsonArray -> node.asReversed().forEach(pending::addFirst)
                else -> Unit
            }
        }
        return found.distinctBy { it.id }
    }

    private fun video(v: JsonObject): SongItem? {
        val id = v.text("videoId") ?: return null
        val title = v.obj("title")?.firstRun()?.text("text") ?: v.obj("title")?.text("simpleText") ?: return null
        val seconds = seconds(v.obj("lengthText")?.text("simpleText")) ?: return null
        val owner = v.obj("ownerText")?.firstRun() ?: v.obj("longBylineText")?.firstRun()
        val channel = owner?.obj("navigationEndpoint")?.obj("browseEndpoint")?.text("browseId")
        val thumbnail = (v.obj("thumbnail")?.get("thumbnails") as? JsonArray)?.lastOrNull()?.let { (it as? JsonObject)?.text("url") }
        return SongItem(
            id = id,
            title = title,
            thumbnail = thumbnail,
            artists = listOfNotNull(owner?.text("text")?.let { ArtistTiny(channel, it) }),
            album = null,
            duration = seconds,
        )
    }

    /** "10:23:47" or "45:10" in seconds; null for anything else. */
    internal fun seconds(length: String?): Long? {
        val parts = length?.trim()?.split(':')?.map { it.toLongOrNull() ?: return null } ?: return null
        if (parts.size !in 2..3 || parts.drop(1).any { it !in 0..59 }) return null
        return parts.fold(0L) { total, part -> total * 60 + part }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.firstRun(): JsonObject? = (this["runs"] as? JsonArray)?.firstOrNull() as? JsonObject
}
