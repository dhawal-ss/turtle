package app.turtleplayer.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signing a TV in from a phone (TvPairing.kt), both sides on this machine's loopback address with a
 * made-up session: what the code holds, what gets through, and what is turned away.
 */
class TvPairingTest {
    private val session = TvSession("SAPISID=made-up; other=\"quoted\" ünï", "visitor", "sync||", "0")

    private class Tv(val host: TvSignInHost, val waiting: TvSignInState.Waiting) {
        val port = waiting.address.substringAfter(':').toInt()

        fun link(secret: ByteArray) = TvPairingLink("127.0.0.1", port, secret)
    }

    /** Runs [body] against a TV showing its code, and returns the state it ended in. */
    private fun withTv(
        secret: ByteArray = ByteArray(16) { (it + 1).toByte() },
        lifetimeMs: Long = 20_000,
        save: suspend (TvSession) -> String? = { "Ada" },
        saveTimeoutMs: Long = TvSignInHost.SAVE_TIMEOUT_MS,
        body: suspend (Tv) -> Unit,
    ): TvSignInState =
        runBlocking {
            withTimeout(30_000) {
                val host = TvSignInHost({ listOf("127.0.0.1") }, save, lifetimeMs, secret, saveTimeoutMs)
                val running = async(Dispatchers.Default) { host.run() }
                val waiting = host.state.first { it is TvSignInState.Waiting } as TvSignInState.Waiting
                body(Tv(host, waiting))
                if (host.state.value is TvSignInState.Done || host.state.value is TvSignInState.Expired) running.await() else running.cancelAndJoin()
                host.state.value
            }
        }

    @Test
    fun aPhoneThatSawTheCodeSignsTheTvIn() {
        val secret = ByteArray(16) { (it * 7 + 3).toByte() }
        var saved: TvSession? = null
        var port = 0
        val end =
            withTv(secret, save = { saved = it; "Ada" }) { tv ->
                port = tv.port
                assertEquals("http://127.0.0.1:${tv.port}/#${TvPairing.hex(secret)}", tv.waiting.url)
                assertEquals(tv.waiting.url, readQr(tv.waiting.qr).decodeToString(), "the code on screen is the link")
                assertEquals(TvPairing.code(secret), tv.waiting.code)
                assertEquals(TvSendResult.Sent, tvSendSession(tv.link(secret), session))
            }
        assertEquals("Ada", assertIs<TvSignInState.Done>(end).account)
        val got = assertNotNull(saved)
        assertEquals(session.cookie, got.cookie)
        assertEquals(session.visitorData, got.visitorData)
        assertEquals(session.dataSyncId, got.dataSyncId)
        assertEquals(session.authUser, got.authUser)
        // The TV stopped listening once it was signed in.
        assertEquals(TvSendResult.Unreachable, runBlocking { tvSendSession(TvPairingLink("127.0.0.1", port, secret), session) })
    }

    @Test
    fun aBrowserGetsThePageAndThePageHoldsNoSecret() {
        val secret = ByteArray(16) { (it * 5 + 9).toByte() }
        withTv(secret) { tv ->
            // Another HTTP client entirely, so the reply is known to be HTTP a browser will take.
            OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:${tv.port}/").build()).execute().use { response ->
                assertEquals(200, response.code)
                assertTrue(response.header("Content-Type").orEmpty().startsWith("text/html"))
                assertEquals("no-store", response.header("Cache-Control"))
                val page = response.body.string()
                assertTrue("Open Turtle" in page)
                assertTrue("turtle-tv://signin?h=" in page)
                assertFalse(TvPairing.hex(secret) in page)
            }
            OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:${tv.port}/favicon.ico").build()).execute().use { assertEquals(404, it.code) }
            assertIs<TvSignInState.Waiting>(tv.host.state.value)
        }
    }

    @Test
    fun aPhoneThatDidNotSeeTheCodeIsTurnedAway() {
        var saves = 0
        val end =
            withTv(save = { saves++; "Ada" }) { tv ->
                val guess = ByteArray(16) { 0x55 }
                repeat(TvSignInHost.MAX_FAILURES - 1) { assertEquals(TvSendResult.Stale, tvSendSession(tv.link(guess), session)) }
                assertIs<TvSignInState.Waiting>(tv.host.state.value)
                assertEquals(TvSendResult.Stale, tvSendSession(tv.link(guess), session))
                tv.host.state.first { it is TvSignInState.Expired }
            }
        assertIs<TvSignInState.Expired>(end, "after ${TvSignInHost.MAX_FAILURES} wrong tries the code is withdrawn")
        assertEquals(0, saves)
    }

    @Test
    fun aSessionYouTubeRefusesLeavesTheCodeUp() {
        val secret = ByteArray(16) { (it + 40).toByte() }
        var accept = false
        val end =
            withTv(secret, save = { if (accept) "Ada" else null }) { tv ->
                assertEquals(TvSendResult.Rejected, tvSendSession(tv.link(secret), session))
                assertTrue(assertIs<TvSignInState.Waiting>(tv.host.state.value).refused)
                accept = true
                assertEquals(TvSendResult.Sent, tvSendSession(tv.link(secret), session))
            }
        assertIs<TvSignInState.Done>(end)
    }

    @Test
    fun aSaveThatThrowsCountsAsRefused() {
        val secret = ByteArray(16) { (it + 90).toByte() }
        withTv(secret, save = { error("no network") }) { tv ->
            assertEquals(TvSendResult.Rejected, tvSendSession(tv.link(secret), session))
            assertTrue(assertIs<TvSignInState.Waiting>(tv.host.state.value).refused)
        }
    }

    @Test
    fun theCodeRunsOut() {
        val end = withTv(lifetimeMs = 300) { tv -> tv.host.state.first { it is TvSignInState.Expired } }
        assertIs<TvSignInState.Expired>(end)
    }

    @Test
    fun noHomeNetworkIsSaidSo() {
        runBlocking {
            val host = TvSignInHost({ emptyList() }, { "Ada" })
            host.run()
            assertIs<TvSignInState.NoNetwork>(host.state.value)
        }
    }

    @Test
    fun anAddressThatCannotBeListenedOnIsSaidSo() {
        runBlocking {
            // A private address this machine does not have.
            val host = TvSignInHost({ listOf("10.255.255.254") }, { "Ada" })
            withTimeout(15_000) { host.run() }
            assertIs<TvSignInState.NoNetwork>(host.state.value)
        }
    }

    @Test
    fun sealedBytesOpenOnlyWithTheSameKeyAndPurpose() {
        val key = TvPairing.key(ByteArray(16) { 1 })
        val other = TvPairing.key(ByteArray(16) { 2 })
        val plain = "a session".encodeToByteArray()
        val sealed = tvPairingSeal(key, plain, TvPairing.sessionAad)
        assertContentEquals(plain, tvPairingOpen(key, sealed, TvPairing.sessionAad))
        assertNull(tvPairingOpen(other, sealed, TvPairing.sessionAad))
        // A sealed session cannot be passed off as the TV's answer.
        assertNull(tvPairingOpen(key, sealed, TvPairing.resultAad))
        assertNull(tvPairingOpen(key, sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }, TvPairing.sessionAad))
        assertNull(tvPairingOpen(key, ByteArray(10), TvPairing.sessionAad))
        assertFalse(sealed.contentEquals(tvPairingSeal(key, plain, TvPairing.sessionAad)), "a fresh nonce each time")
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("a session"))
    }

    @Test
    fun linksAreReadBackAndOnlyHomeAddressesPass() {
        val secret = ByteArray(16) { (it * 3).toByte() }
        val link = assertNotNull(TvPairing.parse(TvPairing.appLink("192.168.1.20", 41873, secret)))
        assertEquals("192.168.1.20", link.host)
        assertEquals(41873, link.port)
        assertContentEquals(secret, link.secret)
        assertEquals(TvPairing.code(secret), link.code)

        val key = TvPairing.hex(secret)
        assertNotNull(TvPairing.parse("turtle-tv://signin?h=10.0.0.5&p=5000&k=$key"))
        assertNotNull(TvPairing.parse("turtle-tv://signin?h=172.20.1.1&p=5000&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=8.8.8.8&p=5000&k=$key"), "never out to the internet")
        assertNull(TvPairing.parse("turtle-tv://signin?h=172.32.0.1&p=5000&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=127.0.0.1&p=5000&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=tv.example.com&p=5000&k=$key"), "never to a name")
        assertNull(TvPairing.parse("turtle-tv://signin?h=192.168.1.300&p=5000&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=192.168.1.20&p=80&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=192.168.1.20&p=5000&k=${key.dropLast(2)}"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=192.168.1.20&p=5000&k=${key.uppercase()}"))
        assertNull(TvPairing.parse("https://signin?h=192.168.1.20&p=5000&k=$key"))
        assertNull(TvPairing.parse("turtle-tv://signin?h=192.168.1.20&p=5000"))
    }

    @Test
    fun theFourDigitsFollowTheSecret() {
        val a = TvPairing.code(ByteArray(16) { 1 })
        assertEquals(4, a.length)
        assertTrue(a.all(Char::isDigit))
        assertEquals(a, TvPairing.code(ByteArray(16) { 1 }))
        assertNotEquals(a, TvPairing.code(ByteArray(16) { 2 }))
    }

    @Test
    fun aSessionSurvivesTheWireFormat() {
        val back = assertNotNull(TvPairing.decodeSession(TvPairing.encodeSession(session)))
        assertEquals(session.cookie, back.cookie)
        assertEquals(session.dataSyncId, back.dataSyncId)
        assertNull(TvPairing.decodeSession("not json".encodeToByteArray()))
        assertNull(TvPairing.decodeSession("""{"cookie":""}""".encodeToByteArray()))
    }

    @Test
    fun aSaveSlowerThanThePhoneWaitsCountsAsRefused() {
        val secret = ByteArray(16) { (it + 120).toByte() }
        withTv(secret, save = { kotlinx.coroutines.delay(5_000); "Ada" }, saveTimeoutMs = 200) { tv ->
            assertEquals(TvSendResult.Rejected, tvSendSession(tv.link(secret), session))
            assertTrue(assertIs<TvSignInState.Waiting>(tv.host.state.value).refused, "the code stays up for another try")
        }
    }

    @Test
    fun aSignInEndsTheListenerEvenWhenThePhoneHungUp() {
        val secret = ByteArray(16) { (it + 60).toByte() }
        val started = System.nanoTime()
        val saving = kotlinx.coroutines.CompletableDeferred<Unit>()
        val hungUp = kotlinx.coroutines.CompletableDeferred<Unit>()
        val end =
            withTv(secret, lifetimeMs = 20_000, save = { saving.complete(Unit); hungUp.await(); kotlinx.coroutines.delay(200); "Ada" }) { tv ->
                // A phone that sends its session and goes away while the TV saves it: reset, not a polite
                // close, so the TV's answer cannot be written.
                val sealed = tvPairingSeal(TvPairing.key(secret), TvPairing.encodeSession(session), TvPairing.sessionAad)
                java.net.Socket("127.0.0.1", tv.port).use { socket ->
                    val head = "POST ${TvPairing.SESSION_PATH} HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${sealed.size}\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().apply {
                        write(head.toByteArray(Charsets.US_ASCII))
                        write(sealed)
                        flush()
                    }
                    saving.await()
                    socket.setSoLinger(true, 0)
                }
                hungUp.complete(Unit)
                tv.host.state.first { it is TvSignInState.Done }
            }
        assertIs<TvSignInState.Done>(end)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(tookMs < 10_000, "the listener kept running for ${tookMs} ms after the sign-in")
    }
}
