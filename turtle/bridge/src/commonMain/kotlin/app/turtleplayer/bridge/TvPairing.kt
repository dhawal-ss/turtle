package app.turtleplayer.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * Signing a TV in from a phone, without typing a Google password on a remote.
 *
 * The TV shows a QR code. It holds an address on the home network and a secret made for this one
 * showing:  http://192.168.1.20:41873/#<secret>
 *
 *   1. The phone's camera opens the link. The TV serves a small page; the part after # never
 *      leaves the phone, so the secret is not sent across the network.
 *   2. The page's button opens Turtle on the phone (a turtle-tv: link carrying address and secret).
 *   3. Turtle on the phone asks its owner, showing the four digits both sides derive from the
 *      secret, then sends its YouTube session to the TV, sealed with a key derived from the secret
 *      (AES-256-GCM).
 *   4. The TV opens it, has YouTube confirm the session, saves it as upstream's own sign-in would,
 *      and answers, sealed with the same key.
 *
 * Only someone who saw the code can seal a session the TV accepts or read one sent to it. The page
 * itself travels in the clear, so someone already on the home network who can alter traffic could
 * change it; the four digits and the confirm step on the phone are there for that and for links
 * that did not come from the TV. The listener exists while the code is on screen, for ten minutes
 * at most, and stops at the first sign-in.
 */

/** A YouTube session as upstream keeps it. Never logged; it goes from upstream's settings to the wire and back. */
class TvSession(val cookie: String, val visitorData: String, val dataSyncId: String, val authUser: String)

/** What a scanned code carries: where the TV listens and the secret it showed. */
class TvPairingLink(val host: String, val port: Int, val secret: ByteArray) {
    /** The four digits the TV shows beside its code. */
    val code: String get() = TvPairing.code(secret)
}

internal class TvPairingRequest(val method: String, val path: String, val body: ByteArray)

/** [then] runs once the reply has been written out, or has failed to be (the phone hung up). */
internal class TvPairingReply(val status: Int, val type: String = "text/plain; charset=utf-8", val body: ByteArray = ByteArray(0), val then: () -> Unit = {})

internal class TvPairingPosted(val status: Int, val body: ByteArray)

internal expect fun tvPairingRandom(count: Int): ByteArray

internal expect fun tvPairingSha256(bytes: ByteArray): ByteArray

/** AES-256-GCM under [key] with a fresh nonce: the nonce (12 bytes), then ciphertext and tag. [aad] is bound, not sent. */
internal expect fun tvPairingSeal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray

/** The plain text of [sealed], or null when it was not sealed with [key] and [aad] or was altered. */
internal expect fun tvPairingOpen(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray?

/** This device's IPv4 addresses on a private network, the likeliest first (Wi-Fi and Ethernet before the rest). */
internal expect fun tvPairingAddresses(): List<String>

/**
 * Listens on [address] at a port the system picks, reports it through [onPort], and answers each
 * request with [handle] until cancelled.
 */
internal expect suspend fun tvPairingServe(address: String, onPort: (Int) -> Unit, handle: suspend (TvPairingRequest) -> TvPairingReply)

/** Sends [body] to http://[host]:[port][path]; null when the device cannot be reached. */
internal expect suspend fun tvPairingPost(host: String, port: Int, path: String, body: ByteArray): TvPairingPosted?

object TvPairing {
    const val SCHEME = "turtle-tv"
    internal const val SECRET_BYTES = 16
    internal const val SESSION_PATH = "/session"
    internal val sessionAad = "turtle-tv-signin/1/session".encodeToByteArray()
    internal val resultAad = "turtle-tv-signin/1/result".encodeToByteArray()

    /** What the TV's code holds. The secret is the fragment, which a browser keeps to itself. */
    internal fun pageUrl(host: String, port: Int, secret: ByteArray): String = "http://$host:$port/#${hex(secret)}"

    /** The link the TV's page opens Turtle with; [parse] reads it back. */
    internal fun appLink(host: String, port: Int, secret: ByteArray): String = "$SCHEME://signin?h=$host&p=$port&k=${hex(secret)}"

    /**
     * Reads a `turtle-tv://signin?h=..&p=..&k=..` link. Null unless the address is a literal IPv4
     * address on a private network: a session is never sent to a name or out to the internet.
     */
    fun parse(link: String): TvPairingLink? {
        val prefix = "$SCHEME://signin?"
        if (!link.startsWith(prefix)) return null
        val query = link.substring(prefix.length).substringBefore('#').split('&').mapNotNull {
            val at = it.indexOf('=')
            if (at <= 0) null else it.substring(0, at) to it.substring(at + 1)
        }.toMap()
        val host = query["h"]?.takeIf(::privateAddress) ?: return null
        val port = query["p"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
        val secret = query["k"]?.let(::unhex)?.takeIf { it.size == SECRET_BYTES } ?: return null
        return TvPairingLink(host, port, secret)
    }

    /** True for a dotted IPv4 address in 10/8, 172.16/12, 192.168/16 or 169.254/16. */
    fun privateAddress(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) }) return false
        val n = parts.map { it.toInt() }
        if (n.any { it > 255 }) return false
        return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) || (n[0] == 169 && n[1] == 254)
    }

    internal fun key(secret: ByteArray): ByteArray = tvPairingSha256("turtle-tv-signin key".encodeToByteArray() + secret)

    /** Four digits both sides can show, so the owner can see the phone is talking to the TV in front of them. */
    internal fun code(secret: ByteArray): String {
        val h = tvPairingSha256("turtle-tv-signin code".encodeToByteArray() + secret)
        val n = ((h[0].toInt() and 0x7F) shl 24) or ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
        return (n % 10000).toString().padStart(4, '0')
    }

    internal fun encodeSession(session: TvSession): ByteArray =
        buildJsonObject {
            put("v", 1)
            put("cookie", session.cookie)
            put("visitorData", session.visitorData)
            put("dataSyncId", session.dataSyncId)
            put("authUser", session.authUser)
        }.toString().encodeToByteArray()

    internal fun decodeSession(bytes: ByteArray): TvSession? =
        runCatching {
            val o = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            fun text(name: String) = o[name]?.jsonPrimitive?.content.orEmpty()
            TvSession(text("cookie"), text("visitorData"), text("dataSyncId"), text("authUser")).takeIf { it.cookie.isNotBlank() }
        }.getOrNull()

    internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    internal fun unhex(text: String): ByteArray? {
        if (text.length % 2 != 0 || !text.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /**
     * The page the TV serves to the phone's browser. It holds no secret: its script takes the one
     * in the address and puts it in the link that opens Turtle.
     */
    internal val page: String =
        """
        <!doctype html>
        <html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="no-referrer">
        <title>Turtle: sign in your TV</title>
        <style>
        body{margin:0;background:#0B0B0C;color:#F2F2F2;font:17px/1.45 system-ui,-apple-system,Roboto,sans-serif}
        main{max-width:26rem;margin:0 auto;padding:3rem 1.5rem}
        .i{font:12px/1 ui-monospace,monospace;letter-spacing:.12em;color:#8E8E93}
        h1{font-size:2.1rem;line-height:1.1;margin:.8rem 0 1rem;letter-spacing:-.02em}
        p{color:#A1A1A6;margin:0 0 1.5rem}
        a{display:block;background:#D4F55A;color:#0B0B0C;text-align:center;text-decoration:none;font-weight:600;padding:1rem;border-radius:999px}
        .s{font-size:14px;margin-top:1.5rem}
        </style></head><body><main>
        <div class="i">TURTLE / TV SIGN-IN</div>
        <h1>Sign in your TV</h1>
        <p>Open Turtle on this phone to sign the TV in with the account you use here. There is nothing to type.</p>
        <a id="go">Open Turtle</a>
        <p class="s">Turtle has to be installed and signed in on this phone. The code on the TV works once, for ten minutes.</p>
        </main><script>
        var k=location.hash.slice(1),a=document.getElementById('go');
        if(/^[0-9a-f]{${SECRET_BYTES * 2}}$/.test(k)){a.href='$SCHEME://signin?h='+location.hostname+'&p='+location.port+'&k='+k}
        else{a.textContent='Scan the code on the TV again'}
        </script></body></html>
        """.trimIndent()
}

/** What the TV's sign-in screen shows. */
sealed interface TvSignInState {
    data object Starting : TvSignInState

    /** No address on a home network to show a code for. */
    data object NoNetwork : TvSignInState

    /** The code is up. [refused] once a phone sent a session YouTube did not accept. */
    class Waiting(val url: String, val address: String, val code: String, val qr: QrCode, val refused: Boolean = false) : TvSignInState

    /** A phone sent a session; YouTube is confirming it. */
    data object Checking : TvSignInState

    class Done(val account: String) : TvSignInState

    /** Ten minutes passed, or too many requests came that were not from a phone that saw the code. */
    data object Expired : TvSignInState
}

/**
 * The TV's side: [run] shows a code and listens until a phone signs the TV in, the code runs out,
 * or the caller cancels. [save] is handed the session and returns the account's name once YouTube
 * accepts it.
 */
class TvSignInHost internal constructor(
    private val addresses: () -> List<String>,
    private val save: suspend (TvSession) -> String?,
    private val lifetimeMs: Long = LIFETIME_MS,
    private val secret: ByteArray = tvPairingRandom(TvPairing.SECRET_BYTES),
    /** How long [save] may take: under the phone's wait for an answer, so the two never disagree. */
    private val saveTimeoutMs: Long = SAVE_TIMEOUT_MS,
) {
    private val shown = MutableStateFlow<TvSignInState>(TvSignInState.Starting)
    val state: StateFlow<TvSignInState> get() = shown

    suspend fun run() {
        val address = addresses().firstOrNull()
        if (address == null) {
            shown.value = TvSignInState.NoNetwork
            return
        }
        val key = TvPairing.key(secret)
        val finished = CompletableDeferred<Unit>()
        val oneAtATime = Mutex()
        var waiting: TvSignInState.Waiting? = null
        var failures = 0

        suspend fun session(request: TvPairingRequest): TvPairingReply =
            oneAtATime.withLock {
                val code = waiting
                if (code == null || finished.isCompleted || shown.value is TvSignInState.Done) return TvPairingReply(410)
                val plain = tvPairingOpen(key, request.body, TvPairing.sessionAad)
                if (plain == null) {
                    // Not from a phone that saw this code. A few of those and the code is withdrawn.
                    if (++failures >= MAX_FAILURES) finished.complete(Unit)
                    return TvPairingReply(403)
                }
                val session = TvPairing.decodeSession(plain) ?: return TvPairingReply(400)
                shown.value = TvSignInState.Checking
                val account =
                    try {
                        // Past the deadline the phone would have stopped waiting and said the TV was
                        // unreachable: a save that slow counts as refused, and the code stays up.
                        withTimeoutOrNull(saveTimeoutMs) { save(session) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                if (account == null) {
                    shown.value = TvSignInState.Waiting(code.url, code.address, code.code, code.qr, refused = true)
                    return TvPairingReply(200, BINARY, tvPairingSeal(key, REFUSED, TvPairing.resultAad))
                }
                shown.value = TvSignInState.Done(account)
                TvPairingReply(200, BINARY, tvPairingSeal(key, ACCEPTED, TvPairing.resultAad)) { finished.complete(Unit) }
            }

        try {
            withTimeoutOrNull(lifetimeMs) {
                coroutineScope {
                    val server =
                        launch {
                            tvPairingServe(
                                address,
                                onPort = { port ->
                                    val url = TvPairing.pageUrl(address, port, secret)
                                    val qr = QrCode.encode(url) ?: error("the link does not fit a code")
                                    waiting = TvSignInState.Waiting(url, "$address:$port", TvPairing.code(secret), qr)
                                    shown.value = waiting!!
                                },
                            ) { request ->
                                when {
                                    request.method == "GET" && request.path == "/" -> TvPairingReply(200, "text/html; charset=utf-8", TvPairing.page.encodeToByteArray())
                                    request.method == "POST" && request.path == TvPairing.SESSION_PATH -> session(request)
                                    else -> TvPairingReply(404)
                                }
                            }
                        }
                    finished.await()
                    server.cancelAndJoin()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The address could not be listened on.
            shown.value = TvSignInState.NoNetwork
            return
        }
        if (shown.value !is TvSignInState.Done) shown.value = TvSignInState.Expired
    }

    internal companion object {
        const val LIFETIME_MS = 10 * 60_000L
        const val MAX_FAILURES = 5

        /** The phone waits 45 s for the TV's answer (TvPairing.jvm.kt, TvPairing.ios.kt); this leaves room to send it. */
        const val SAVE_TIMEOUT_MS = 35_000L
        const val BINARY = "application/octet-stream"
        val ACCEPTED = "ok".encodeToByteArray()
        val REFUSED = "no".encodeToByteArray()
    }
}

/** How sending a phone's session to a TV ended. */
enum class TvSendResult {
    /** The TV is signed in. */
    Sent,

    /** The TV got the session but YouTube did not accept it there. */
    Rejected,

    /** The TV answered, but its code is no longer the one that was scanned. */
    Stale,

    /** Nothing answered at the address: another network, or the TV left its sign-in screen. */
    Unreachable,
}

/** The phone's side: seals [session] for the TV behind [link], sends it and reads the TV's answer. */
internal suspend fun tvSendSession(link: TvPairingLink, session: TvSession): TvSendResult {
    val key = TvPairing.key(link.secret)
    val sealed = tvPairingSeal(key, TvPairing.encodeSession(session), TvPairing.sessionAad)
    val posted = tvPairingPost(link.host, link.port, TvPairing.SESSION_PATH, sealed) ?: return TvSendResult.Unreachable
    if (posted.status != 200) return TvSendResult.Stale
    val answer = tvPairingOpen(key, posted.body, TvPairing.resultAad) ?: return TvSendResult.Stale
    return if (answer.contentEquals(TvSignInHost.ACCEPTED)) TvSendResult.Sent else TvSendResult.Rejected
}
