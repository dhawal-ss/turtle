package app.turtleplayer.bridge

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin

/**
 * Third-party services upstream's code asks with no setting to turn them off. Turtle sends nothing
 * off the device that the listener did not turn on (turtle/docs/privacy.md), so requests to these
 * hosts are stopped before they leave, on upstream's own HTTP client and with no hook line.
 * Upstream's callers already treat a failed request as "no answer".
 */
internal object RefusedHosts {
    /**
     * `returnyoutubedislikeapi.com`: since upstream's merge of 5 Dec 2026 its song Details sheet
     * sends this service the id of the song being looked at, for like and dislike counts.
     */
    val hosts: Set<String> = setOf("returnyoutubedislikeapi.com")

    /** Whether [host] is one of [hosts] or a subdomain of one. */
    fun refuses(host: String): Boolean {
        val name = host.lowercase().trimEnd('.')
        return hosts.any { name == it || name.endsWith(".$it") }
    }

    /** From now on [client] fails any request to a refused host without sending it. */
    fun install(client: HttpClient) {
        client.plugin(HttpSend).intercept { request ->
            if (refuses(request.url.host)) throw RefusedHostException(request.url.host)
            execute(request)
        }
    }
}

internal class RefusedHostException(host: String) : Exception("Turtle does not contact $host (turtle/docs/privacy.md)")
