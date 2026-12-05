package app.turtleplayer.bridge

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeVideosTest {
    private fun video(id: String, title: String, length: String?, owner: String = "Greatest AudioBooks") =
        """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},""" +
            (length?.let { """"lengthText":{"simpleText":"$it"},""" } ?: "") +
            """"ownerText":{"runs":[{"text":"$owner","navigationEndpoint":{"browseEndpoint":{"browseId":"UC-$id"}}}]},""" +
            """"thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/$id/small.jpg"},{"url":"https://i.ytimg.com/vi/$id/large.jpg"}]}}}"""

    private fun response(vararg items: String) =
        Json.parseToJsonElement(
            """{"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[""" +
                """{"itemSectionRenderer":{"contents":[{"adSlotRenderer":{}},${items.joinToString(",")}]}},{"continuationItemRenderer":{}}]}}}}}""",
        )

    @Test
    fun resultsKeepYouTubesOrderAndCarryWhatABookNeeds() {
        val found = YouTubeVideos.parse(
            response(
                video("aaa", "Pride & Prejudice by Jane Austen - Full AudioBook", "10:23:47"),
                video("bbb", "Dracula - Bram Stoker (Full Audiobook)", "18:31:33", owner = "Miniature Mythos"),
                video("ccc", "The Great Gatsby - Full Audiobook", "58:22"),
            ),
        )
        assertEquals(listOf("aaa", "bbb", "ccc"), found.map { it.id })
        val first = found.first()
        assertEquals("Pride & Prejudice by Jane Austen - Full AudioBook", first.title)
        assertEquals(10 * 3600L + 23 * 60 + 47, first.duration)
        assertEquals("Greatest AudioBooks", first.artists.single().name)
        assertEquals("UC-aaa", first.artists.single().id)
        assertEquals("https://i.ytimg.com/vi/aaa/large.jpg", first.thumbnail)
        assertEquals(58 * 60L + 22, found.last().duration)
    }

    @Test
    fun aLiveStreamOrARepeatedResultIsLeftOut() {
        val found = YouTubeVideos.parse(
            response(
                video("live", "Audiobook radio 24/7", null),
                video("aaa", "Emma by Jane Austen | Full Audiobook", "14:02:10"),
                video("aaa", "Emma by Jane Austen | Full Audiobook", "14:02:10"),
            ),
        )
        assertEquals(listOf("aaa"), found.map { it.id })
    }

    @Test
    fun aLengthIsReadInHoursMinutesAndSeconds() {
        assertEquals(49 * 3600L + 36 * 60 + 5, YouTubeVideos.seconds("49:36:05"))
        assertEquals(125L, YouTubeVideos.seconds("2:05"))
        assertNull(YouTubeVideos.seconds("LIVE"))
        assertNull(YouTubeVideos.seconds("1:75:00"))
        assertNull(YouTubeVideos.seconds(null))
    }
}
