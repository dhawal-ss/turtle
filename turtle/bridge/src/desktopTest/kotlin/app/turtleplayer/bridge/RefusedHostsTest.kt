package app.turtleplayer.bridge

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RefusedHostsTest {
    @Test
    fun `a refused host and its subdomains are refused, in any letter case`() {
        assertTrue(RefusedHosts.refuses("returnyoutubedislikeapi.com"))
        assertTrue(RefusedHosts.refuses("api.ReturnYouTubeDislikeAPI.com."))
    }

    @Test
    fun `other hosts are not refused, even ones that end alike`() {
        assertFalse(RefusedHosts.refuses("music.youtube.com"))
        assertFalse(RefusedHosts.refuses("notreturnyoutubedislikeapi.com"))
        assertFalse(RefusedHosts.refuses("returnyoutubedislikeapi.com.example.org"))
    }

    @Test
    fun `a request to a refused host fails before it is sent, as upstream's vote lookup makes it`() =
        runTest {
            val sent = mutableListOf<String>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        sent += request.url.host
                        respond("{}")
                    },
                )
            RefusedHosts.install(client)

            assertFailsWith<RefusedHostException> {
                client.get("https://returnyoutubedislikeapi.com/Votes") { parameter("videoId", "abc123") }
            }
            assertEquals(emptyList(), sent)
        }

    @Test
    fun `every other request still goes out`() =
        runTest {
            val sent = mutableListOf<String>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        sent += request.url.host
                        respond("{}")
                    },
                )
            RefusedHosts.install(client)

            client.get("https://music.youtube.com/youtubei/v1/browse")
            assertEquals(listOf("music.youtube.com"), sent)
        }
}
