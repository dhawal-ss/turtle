package app.turtleplayer.bridge

/**
 * AES-GCM's mode of operation (NIST SP 800-38D) over any AES block function, for the platforms whose
 * system library offers AES itself but not GCM to Kotlin. iOS is one: CommonCrypto has no public GCM
 * call and CryptoKit is Swift only. Android and desktop use the JVM's own `AES/GCM/NoPadding`; the
 * desktop tests hold this code to that cipher's output, byte for byte.
 *
 * Only the mode is ours. The block cipher, the part where a slip leaks a key through timing, stays
 * the platform's. The field multiplication below uses no table and no branch on secret bits.
 */
internal object AesGcm {
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16
    private const val BLOCK = 16

    /** The reduction polynomial of GF(2^128), in GCM's bit order. */
    private const val R = 0xE1L shl 56

    /** The ciphertext followed by its 16-byte tag. [encryptBlock] encrypts one 16-byte block under the key. */
    fun seal(encryptBlock: (ByteArray) -> ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        require(nonce.size == NONCE_BYTES) { "GCM here takes a 96-bit nonce" }
        val cipher = counterMode(encryptBlock, nonce, plain)
        return cipher + tag(encryptBlock, nonce, cipher, aad)
    }

    /** The plain bytes, or null when the tag does not match (wrong key, wrong [aad], or changed bytes). */
    fun open(encryptBlock: (ByteArray) -> ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (nonce.size != NONCE_BYTES || sealed.size < TAG_BYTES) return null
        val cipher = sealed.copyOfRange(0, sealed.size - TAG_BYTES)
        val expected = tag(encryptBlock, nonce, cipher, aad)
        var difference = 0
        for (i in 0 until TAG_BYTES) difference = difference or (expected[i].toInt() xor sealed[cipher.size + i].toInt())
        return if (difference == 0) counterMode(encryptBlock, nonce, cipher) else null
    }

    private fun counterBlock(nonce: ByteArray, counter: Int): ByteArray {
        val block = ByteArray(BLOCK)
        nonce.copyInto(block)
        for (i in 0 until 4) block[NONCE_BYTES + i] = (counter ushr (24 - 8 * i)).toByte()
        return block
    }

    /** Counter 1 masks the tag, so the data starts at 2. Encrypting and decrypting are the same step. */
    private fun counterMode(encryptBlock: (ByteArray) -> ByteArray, nonce: ByteArray, input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        var counter = 2
        var at = 0
        while (at < input.size) {
            val stream = encryptBlock(counterBlock(nonce, counter++))
            val count = minOf(BLOCK, input.size - at)
            for (i in 0 until count) out[at + i] = (input[at + i].toInt() xor stream[i].toInt()).toByte()
            at += count
        }
        return out
    }

    private fun tag(encryptBlock: (ByteArray) -> ByteArray, nonce: ByteArray, cipher: ByteArray, aad: ByteArray): ByteArray {
        val h = encryptBlock(ByteArray(BLOCK))
        val hash = Ghash(h.long(0), h.long(8))
        hash.absorb(aad)
        hash.absorb(cipher)
        hash.absorb(aad.size.toLong() * 8, cipher.size.toLong() * 8)
        val mask = encryptBlock(counterBlock(nonce, 1))
        return (hash.high xor mask.long(0)).bytes() + (hash.low xor mask.long(8)).bytes()
    }

    private class Ghash(private val hHigh: Long, private val hLow: Long) {
        var high = 0L
        var low = 0L

        /** Whole blocks, the last one padded with zeros. */
        fun absorb(bytes: ByteArray) {
            var at = 0
            while (at < bytes.size) {
                val block = ByteArray(BLOCK)
                bytes.copyInto(block, 0, at, minOf(bytes.size, at + BLOCK))
                absorb(block.long(0), block.long(8))
                at += BLOCK
            }
        }

        /** (state xor block) times H in GF(2^128): shift and add, most significant bit first. */
        fun absorb(blockHigh: Long, blockLow: Long) {
            val xHigh = high xor blockHigh
            val xLow = low xor blockLow
            var zHigh = 0L
            var zLow = 0L
            var vHigh = hHigh
            var vLow = hLow
            for (i in 0 until 128) {
                val bit = if (i < 64) (xHigh ushr (63 - i)) and 1L else (xLow ushr (127 - i)) and 1L
                val take = -bit
                zHigh = zHigh xor (vHigh and take)
                zLow = zLow xor (vLow and take)
                val reduce = -(vLow and 1L)
                vLow = (vLow ushr 1) or (vHigh shl 63)
                vHigh = (vHigh ushr 1) xor (reduce and R)
            }
            high = zHigh
            low = zLow
        }
    }

    private fun ByteArray.long(at: Int): Long {
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (this[at + i].toLong() and 0xFF)
        return value
    }

    private fun Long.bytes(): ByteArray = ByteArray(8) { (this ushr (56 - 8 * it)).toByte() }
}

/**
 * Reads a whole HTTP/1.x reply that ended with the connection: its status and its body. Null when the
 * head is missing or the body is shorter than the head says. For the platforms that read the socket
 * to its end in one go (iOS); the JVM reads it piece by piece.
 */
internal fun tvPairingReadReply(all: ByteArray): TvPairingPosted? {
    var end = -1
    for (i in 0..all.size - 4) {
        if (all[i] == '\r'.code.toByte() && all[i + 1] == '\n'.code.toByte() && all[i + 2] == '\r'.code.toByte() && all[i + 3] == '\n'.code.toByte()) {
            end = i
            break
        }
    }
    if (end < 0) return null
    val lines = all.copyOfRange(0, end).decodeToString().split("\r\n").filter { it.isNotEmpty() }
    val first = lines.firstOrNull()?.split(' ') ?: return null
    if (first.size < 2 || !first[0].startsWith("HTTP/1.")) return null
    val status = first[1].toIntOrNull() ?: return null
    val declared = lines.drop(1).firstOrNull { it.substringBefore(':').trim().equals("Content-Length", ignoreCase = true) }
    val bodyStart = end + 4
    val length = if (declared == null) all.size - bodyStart else declared.substringAfter(':').trim().toIntOrNull() ?: return null
    if (length < 0 || bodyStart + length > all.size) return null
    return TvPairingPosted(status, all.copyOfRange(bodyStart, bodyStart + length))
}
