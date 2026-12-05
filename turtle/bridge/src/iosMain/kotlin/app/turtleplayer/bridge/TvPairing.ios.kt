package app.turtleplayer.bridge

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCOptionECBMode
import platform.CoreCrypto.kCCSuccess
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.posix.AF_INET
import platform.posix.EINPROGRESS
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.POLLOUT
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_SNDTIMEO
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getsockopt

import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.timeval
import kotlin.time.TimeSource

// The iPhone's and iPad's part of TV pairing (TvPairing.kt). They are only ever the sender: the
// device that scans a TV's code and hands its session over. So the cipher, the digest, the random
// source and the client are real, and the TV's listener is not here.
//
// CommonCrypto gives Kotlin AES but not GCM, so the mode is ours (AesGcm.kt) over the system's
// block cipher. The client is a plain socket, as on Android: App Transport Security would refuse a
// clear-text URLSession request, and what matters in the request is sealed anyway.

private const val BLOCK_BYTES = 16
private const val CONNECT_TIMEOUT_MS = 5_000
private const val SEND_TIMEOUT_S = 8
private const val ANSWER_TIMEOUT_S = 45
private const val MAX_REPLY_BYTES = 80 * 1024
private const val CONNECT_RETRY_MS = 1_000L
private const val CONNECT_RETRY_FOR_MS = 20_000L

/** The TV could not be reached at all, so nothing was sent. */
private class NotConnected : Exception()

@OptIn(ExperimentalForeignApi::class)
internal actual fun tvPairingRandom(count: Int): ByteArray {
    val bytes = ByteArray(count)
    if (count > 0) {
        bytes.usePinned { pinned ->
            check(SecRandomCopyBytes(kSecRandomDefault, count.toULong(), pinned.addressOf(0)) == errSecSuccess) { "No random bytes" }
        }
    }
    return bytes
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun tvPairingSha256(bytes: ByteArray): ByteArray {
    val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
    bytes.usePinned { input ->
        digest.usePinned { output ->
            CC_SHA256(if (bytes.isEmpty()) null else input.addressOf(0), bytes.size.toUInt(), output.addressOf(0).reinterpret())
        }
    }
    return digest
}

/** One AES block under [key], by the system's cipher (ECB over a single block is the raw block function). */
@OptIn(ExperimentalForeignApi::class)
private fun aesBlock(key: ByteArray): (ByteArray) -> ByteArray =
    { block ->
        val out = ByteArray(BLOCK_BYTES)
        memScoped {
            val moved = alloc<ULongVar>()
            val status =
                key.usePinned { k ->
                    block.usePinned { input ->
                        out.usePinned { output ->
                            CCCrypt(
                                kCCEncrypt,
                                kCCAlgorithmAES,
                                kCCOptionECBMode,
                                k.addressOf(0),
                                key.size.convert(),
                                null,
                                input.addressOf(0),
                                BLOCK_BYTES.convert(),
                                output.addressOf(0),
                                BLOCK_BYTES.convert(),
                                moved.ptr,
                            )
                        }
                    }
                }
            check(status == kCCSuccess && moved.value.toInt() == BLOCK_BYTES) { "AES failed" }
        }
        out
    }

internal actual fun tvPairingSeal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
    val nonce = tvPairingRandom(AesGcm.NONCE_BYTES)
    return nonce + AesGcm.seal(aesBlock(key), nonce, plain, aad)
}

internal actual fun tvPairingOpen(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
    if (sealed.size < AesGcm.NONCE_BYTES + AesGcm.TAG_BYTES) return null
    return AesGcm.open(aesBlock(key), sealed.copyOf(AesGcm.NONCE_BYTES), sealed.copyOfRange(AesGcm.NONCE_BYTES, sealed.size), aad)
}

// An iPhone never shows a TV's code, so it has no address to listen on and nothing to serve.
internal actual fun tvPairingAddresses(): List<String> = emptyList()

internal actual suspend fun tvPairingServe(address: String, onPort: (Int) -> Unit, handle: suspend (TvPairingRequest) -> TvPairingReply) = Unit

internal actual suspend fun tvPairingPost(host: String, port: Int, path: String, body: ByteArray): TvPairingPosted? =
    withContext(Dispatchers.IO) {
        val head = "POST $path HTTP/1.1\r\nHost: $host:$port\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        exchangeOnceConnected(host, port, head.encodeToByteArray() + body)?.let(::tvPairingReadReply)
    }

/**
 * The first connection to a device on the home network brings up iOS's own "find devices on your
 * local network" question, and fails until it is answered. Connecting again for a while gives the
 * phone's owner time to answer it. Nothing has been sent when a connection fails.
 */
private suspend fun exchangeOnceConnected(host: String, port: Int, request: ByteArray): ByteArray? {
    val started = TimeSource.Monotonic.markNow()
    while (true) {
        try {
            return exchange(host, port, request)
        } catch (_: NotConnected) {
            if (started.elapsedNow().inWholeMilliseconds >= CONNECT_RETRY_FOR_MS) return null
            delay(CONNECT_RETRY_MS)
        }
    }
}

/**
 * Connects, sends [request] and reads until the TV closes the connection. Throws [NotConnected]
 * when no connection could be made, and gives null when a later step fails.
 */
@OptIn(ExperimentalForeignApi::class)
private fun exchange(host: String, port: Int, request: ByteArray): ByteArray? =
    memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return null
        try {
            // A write to a connection the TV already closed must fail, not end the app with SIGPIPE.
            val on = alloc<IntVar>().apply { value = 1 }
            setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, on.ptr, sizeOf<IntVar>().convert())

            val address = alloc<sockaddr_in>()
            address.sin_len = sizeOf<sockaddr_in>().convert()
            address.sin_family = AF_INET.convert()
            // Network byte order, by hand: htons is a macro and has no Kotlin name.
            address.sin_port = (((port and 0xFF) shl 8) or ((port shr 8) and 0xFF)).toUShort()
            // A TV's link only ever holds a literal IPv4 address (TvPairing.parse). Its four bytes
            // are stored in the order they are written, which is network order.
            val octets = host.split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
            if (octets.size != 4) return null
            address.sin_addr.s_addr = (octets[0] or (octets[1] shl 8) or (octets[2] shl 16) or (octets[3] shl 24)).toUInt()

            // A connect that can time out: start it without blocking, then wait for the socket to become writable.
            val flags = fcntl(fd, F_GETFL, 0)
            fcntl(fd, F_SETFL, flags or O_NONBLOCK)
            if (connect(fd, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) != 0) {
                if (errno != EINPROGRESS) throw NotConnected()
                val wait = alloc<pollfd>()
                wait.fd = fd
                wait.events = POLLOUT.convert()
                if (poll(wait.ptr, 1.convert(), CONNECT_TIMEOUT_MS) <= 0) throw NotConnected()
                val failure = alloc<IntVar>()
                val size = alloc<UIntVar>().apply { value = sizeOf<IntVar>().convert() }
                if (getsockopt(fd, SOL_SOCKET, SO_ERROR, failure.ptr, size.ptr) != 0 || failure.value != 0) throw NotConnected()
            }
            fcntl(fd, F_SETFL, flags)

            fun timeout(option: Int, seconds: Int) {
                val time = alloc<timeval>()
                time.tv_sec = seconds.convert()
                time.tv_usec = 0
                setsockopt(fd, SOL_SOCKET, option, time.ptr, sizeOf<timeval>().convert())
            }
            timeout(SO_SNDTIMEO, SEND_TIMEOUT_S)
            // YouTube confirms the session before the TV answers, so the reply can take a while.
            timeout(SO_RCVTIMEO, ANSWER_TIMEOUT_S)

            var sent = 0
            request.usePinned { pinned ->
                while (sent < request.size) {
                    val count = send(fd, pinned.addressOf(sent), (request.size - sent).convert(), 0).toInt()
                    if (count <= 0) return null
                    sent += count
                }
            }

            val reply = ByteArray(MAX_REPLY_BYTES)
            var read = 0
            reply.usePinned { pinned ->
                while (read < reply.size) {
                    val count = recv(fd, pinned.addressOf(read), (reply.size - read).convert(), 0).toInt()
                    if (count < 0) return null
                    if (count == 0) break
                    read += count
                }
            }
            reply.copyOf(read)
        } finally {
            close(fd)
        }
    }
