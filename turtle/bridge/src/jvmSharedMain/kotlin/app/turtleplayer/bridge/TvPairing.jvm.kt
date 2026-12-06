package app.turtleplayer.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// The JVM's part of TV pairing (TvPairing.kt), for Android and desktop alike: the platform's own
// cipher, digest and random source, and plain sockets. The app's network rules refuse clear-text
// HTTP clients, which is right for the internet; this talks to one address on the home network
// and seals what matters itself.

private const val NONCE_BYTES = 12
private const val TAG_BITS = 128
private const val MAX_HEAD_BYTES = 8 * 1024
private const val MAX_BODY_BYTES = 64 * 1024
private const val READ_TIMEOUT_MS = 8_000
private const val ACCEPT_POLL_MS = 400
private const val CONNECT_TIMEOUT_MS = 5_000

/** YouTube confirms the session before the TV answers, so the phone waits longer for the reply. */
private const val ANSWER_TIMEOUT_MS = 45_000
private const val MAX_CONNECTIONS = 8

internal actual fun tvPairingRandom(count: Int): ByteArray = ByteArray(count).also { SecureRandom().nextBytes(it) }

internal actual fun tvPairingSha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

internal actual fun tvPairingSeal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
    val nonce = tvPairingRandom(NONCE_BYTES)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
    cipher.updateAAD(aad)
    return nonce + cipher.doFinal(plain)
}

internal actual fun tvPairingOpen(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
    if (sealed.size < NONCE_BYTES + TAG_BITS / 8) return null
    return try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
        cipher.updateAAD(aad)
        cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    } catch (_: GeneralSecurityException) {
        null
    }
}

internal actual fun tvPairingAddresses(): List<String> =
    runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { face ->
                // A VPN's tunnel also has a private address, and no phone can reach the TV through it.
                val wired = face.name.startsWith("wlan") || face.name.startsWith("eth") || face.name.startsWith("en")
                face.inetAddresses.asSequence().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { wired to it.hostAddress }
            }
            .sortedByDescending { it.first }
            .mapNotNull { it.second }
            .toList()
    }.getOrDefault(emptyList())

internal actual suspend fun tvPairingServe(address: String, onPort: (Int) -> Unit, handle: suspend (TvPairingRequest) -> TvPairingReply) {
    withContext(Dispatchers.IO) {
        val open = Collections.synchronizedSet(HashSet<Socket>())
        val room = Semaphore(MAX_CONNECTIONS)
        val server = ServerSocket(0, MAX_CONNECTIONS, InetAddress.getByName(address))
        try {
            server.soTimeout = ACCEPT_POLL_MS
            onPort(server.localPort)
            while (true) {
                ensureActive()
                val socket =
                    try {
                        server.accept()
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                // A browser opens spare connections and leaves them idle, so each gets its own turn.
                if (!room.tryAcquire()) {
                    runCatching { socket.close() }
                    continue
                }
                open += socket
                launch {
                    var reply: TvPairingReply? = null
                    try {
                        socket.soTimeout = READ_TIMEOUT_MS
                        val request = readRequest(socket.getInputStream())
                        val answer = if (request == null) TvPairingReply(400) else handle(request)
                        reply = answer
                        writeReply(socket, answer)
                    } catch (_: IOException) {
                        // The other side went away or sent nothing; there is nobody to tell.
                    } finally {
                        open -= socket
                        runCatching { socket.close() }
                        room.release()
                        // Whether or not the phone was still there to read it: a sign-in that was saved
                        // still ends the listener.
                        reply?.then()
                    }
                }
            }
        } finally {
            runCatching { server.close() }
            // Wakes any connection still waiting to be read, so stopping does not wait out its timeout.
            synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        }
    }
}

internal actual suspend fun tvPairingPost(host: String, port: Int, path: String, body: ByteArray): TvPairingPosted? =
    withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getByName(host), port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = ANSWER_TIMEOUT_MS
                val head = "POST $path HTTP/1.1\r\nHost: $host:$port\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                val out = socket.getOutputStream()
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(body)
                out.flush()
                val input = socket.getInputStream()
                val lines = readHead(input) ?: return@use null
                val status = lines.first().split(' ').getOrNull(1)?.toIntOrNull() ?: return@use null
                val length = contentLength(lines) ?: return@use null
                TvPairingPosted(status, readExactly(input, length) ?: return@use null)
            }
        } catch (_: IOException) {
            null
        }
    }

private fun readRequest(input: InputStream): TvPairingRequest? {
    val lines = readHead(input) ?: return null
    val first = lines.first().split(' ')
    if (first.size != 3 || !first[2].startsWith("HTTP/1.")) return null
    val length = contentLength(lines) ?: return null
    val body = readExactly(input, length) ?: return null
    return TvPairingRequest(first[0], first[1].substringBefore('?'), body)
}

/** The request or status line and the headers, or null when they are missing, cut short or too long. */
private fun readHead(input: InputStream): List<String>? {
    val head = ByteArrayOutputStream()
    var matched = 0
    while (matched < 4) {
        val b = input.read()
        if (b < 0 || head.size() >= MAX_HEAD_BYTES) return null
        head.write(b)
        matched = if (b == "\r\n\r\n"[matched].code) matched + 1 else if (b == '\r'.code) 1 else 0
    }
    return head.toString(Charsets.ISO_8859_1.name()).split("\r\n").filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
}

/** The body's length: 0 when none is declared, null when it is not a number or is too long. */
private fun contentLength(lines: List<String>): Int? {
    val header = lines.drop(1).firstOrNull { it.substringBefore(':').trim().equals("Content-Length", ignoreCase = true) } ?: return 0
    return header.substringAfter(':').trim().toIntOrNull()?.takeIf { it in 0..MAX_BODY_BYTES }
}

private fun readExactly(input: InputStream, count: Int): ByteArray? {
    val bytes = ByteArray(count)
    var at = 0
    while (at < count) {
        val read = input.read(bytes, at, count - at)
        if (read < 0) return null
        at += read
    }
    return bytes
}

private fun writeReply(socket: Socket, reply: TvPairingReply) {
    val reason =
        when (reply.status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            410 -> "Gone"
            else -> "Error"
        }
    val head =
        "HTTP/1.1 ${reply.status} $reason\r\nContent-Type: ${reply.type}\r\nContent-Length: ${reply.body.size}\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n"
    val out = socket.getOutputStream()
    out.write(head.toByteArray(Charsets.US_ASCII))
    out.write(reply.body)
    out.flush()
}
