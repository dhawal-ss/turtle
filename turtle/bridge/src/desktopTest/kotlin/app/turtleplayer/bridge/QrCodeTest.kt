package app.turtleplayer.bridge

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The QR encoder against the standard's published values, and against a reader written apart from
 * it: [readQr] works out where the data is from the symbol's regions, takes its block sizes from
 * the standard's table rather than the encoder's arithmetic, and checks error correction by
 * evaluating syndromes with log tables where the encoder divides polynomials.
 */
class QrCodeTest {
    @Test
    fun errorCorrectionMatchesThePublishedExample() {
        // The worked example in every QR tutorial: "HELLO WORLD" at version 1, level M.
        val data = intArrayOf(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17)
        val ecc = QrCode.reedSolomonRemainder(data, QrCode.reedSolomonDivisor(10))
        assertContentEquals(intArrayOf(196, 35, 39, 119, 235, 215, 231, 226, 93, 23), ecc)
    }

    @Test
    fun formatBitsMatchTheStandardsTable() {
        val levelM = listOf(
            "101010000010010", "101000100100101", "101111001111100", "101101101001011",
            "100010111111001", "100000011001110", "100111110010111", "100101010100000",
        )
        for (mask in 0 until 8) assertEquals(levelM[mask], QrCode.formatBits(mask).toString(2).padStart(15, '0'), "mask $mask")
    }

    @Test
    fun versionBitsMatchTheStandardsTable() {
        assertEquals(0x07C94, QrCode.versionBits(7))
        assertEquals(0x085BC, QrCode.versionBits(8))
        assertEquals(0x09A99, QrCode.versionBits(9))
        assertEquals(0x0A4D3, QrCode.versionBits(10))
    }

    @Test
    fun capacityMatchesTheStandardsTable() {
        val bytesAtLevelM = listOf(14, 26, 42, 62, 84, 106, 122, 152, 180, 213)
        for (version in 1..10) assertEquals(bytesAtLevelM[version - 1], QrCode.capacity(version), "version $version")
    }

    @Test
    fun everyVersionReadsBack() {
        for (version in 1..10) {
            for (length in listOf(QrCode.capacity(version), QrCode.capacity(version) - 1)) {
                val bytes = ByteArray(length) { (it * 37 + version * 11 + length).toByte() }
                val qr = assertNotNull(QrCode.encode(bytes))
                assertEquals(version, qr.version)
                assertContentEquals(bytes, readQr(qr), "version $version, $length bytes")
            }
        }
    }

    @Test
    fun aSignInLinkReadsBack() {
        val link = "http://192.168.100.200:65535/#00112233445566778899aabbccddeeff"
        val qr = assertNotNull(QrCode.encode(link))
        assertEquals(4, qr.version, "the longest link still fits the 33-module symbol")
        assertEquals(link, readQr(qr).decodeToString())
    }

    @Test
    fun theSymbolHasItsFixedPatterns() {
        val qr = assertNotNull(QrCode.encode("turtle"))
        val n = qr.size
        assertEquals(21, n)
        val finder = listOf("1111111", "1000001", "1011101", "1011101", "1011101", "1000001", "1111111")
        for ((ox, oy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            for (y in 0 until 7) for (x in 0 until 7) assertEquals(finder[y][x] == '1', qr.dark(ox + x, oy + y), "finder at $ox,$oy: $x,$y")
        }
        // The separators, the timing patterns between the finders, and the module that is always dark.
        for (i in 0..7) {
            assertTrue(!qr.dark(7, i) && !qr.dark(i, 7) && !qr.dark(n - 8, i) && !qr.dark(i, n - 8))
        }
        for (i in 8 until n - 8) {
            assertEquals(i % 2 == 0, qr.dark(i, 6))
            assertEquals(i % 2 == 0, qr.dark(6, i))
        }
        assertTrue(qr.dark(8, n - 8))
    }

    @Test
    fun theSameTextGivesTheSameSymbol() {
        val a = assertNotNull(QrCode.encode("http://10.0.0.7:40000/#0123456789abcdef0123456789abcdef"))
        val b = assertNotNull(QrCode.encode("http://10.0.0.7:40000/#0123456789abcdef0123456789abcdef"))
        assertEquals(a.mask, b.mask)
        for (y in 0 until a.size) for (x in 0 until a.size) assertEquals(a.dark(x, y), b.dark(x, y))
    }

    @Test
    fun tooLongIsRefused() {
        assertNotNull(QrCode.encode(ByteArray(213)))
        assertNull(QrCode.encode(ByteArray(214)))
    }
}

// ---- A reader, kept apart from the encoder. Level M, versions 1 to 10, no error repair. ----

/** Data codewords in each block at level M (ISO/IEC 18004, table 9). */
private val dataBlocks = listOf(
    listOf(16), listOf(28), listOf(44), listOf(32, 32), listOf(43, 43), listOf(27, 27, 27, 27), listOf(31, 31, 31, 31),
    listOf(38, 38, 39, 39), listOf(36, 36, 36, 37, 37), listOf(43, 43, 43, 43, 44),
)
private val eccPerBlock = listOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26)

/** Alignment pattern centres (ISO/IEC 18004, annex E). */
private val alignment = listOf(
    listOf(), listOf(6, 18), listOf(6, 22), listOf(6, 26), listOf(6, 30), listOf(6, 34), listOf(6, 22, 38),
    listOf(6, 24, 42), listOf(6, 26, 46), listOf(6, 28, 50),
)
private val versionInfo = mapOf(7 to 0x07C94, 8 to 0x085BC, 9 to 0x09A99, 10 to 0x0A4D3)

/** The bytes a symbol holds; fails when its format, version or error correction do not check out. */
internal fun readQr(qr: QrCode): ByteArray {
    val n = qr.size
    val version = (n - 17) / 4
    check(version in 1..10 && version * 4 + 17 == n) { "not a size this reader knows: $n" }

    // Format: the copy round the top-left finder and the one split between the other two must agree.
    val first = (0..5).map { qr.dark(8, it) } + qr.dark(8, 7) + qr.dark(8, 8) + qr.dark(7, 8) + (9..14).map { qr.dark(14 - it, 8) }
    val second = (0..7).map { qr.dark(n - 1 - it, 8) } + (8..14).map { qr.dark(8, n - 15 + it) }
    check(first == second) { "the two copies of the format bits differ" }
    val format = first.withIndex().sumOf { (i, dark) -> if (dark) 1 shl i else 0 } xor 0x5412
    check(remainder(format, 0x537, 11, 15) == 0) { "format bits fail their check" }
    check(format ushr 13 == 0) { "not level M" }
    val mask = (format ushr 10) and 7
    check(mask == qr.mask)

    if (version >= 7) {
        var a = 0
        var b = 0
        for (i in 0 until 18) {
            if (qr.dark(n - 11 + i % 3, i / 3)) a = a or (1 shl i)
            if (qr.dark(i / 3, n - 11 + i % 3)) b = b or (1 shl i)
        }
        check(a == versionInfo[version] && b == versionInfo[version]) { "version bits are wrong" }
    }

    val centres = alignment[version - 1]

    fun function(x: Int, y: Int): Boolean {
        if (x < 9 && y < 9) return true
        if (x >= n - 8 && y < 9) return true
        if (x < 9 && y >= n - 8) return true
        if (x == 6 || y == 6) return true
        if (version >= 7 && ((x < 6 && y in n - 11..n - 9) || (y < 6 && x in n - 11..n - 9))) return true
        for (cx in centres) for (cy in centres) {
            val corner = (cx == 6 && cy == 6) || (cx == 6 && cy == centres.last()) || (cx == centres.last() && cy == 6)
            if (!corner && kotlin.math.abs(x - cx) <= 2 && kotlin.math.abs(y - cy) <= 2) return true
        }
        return false
    }

    // The alignment patterns themselves: a dark centre in a light ring in a dark ring.
    for (cx in centres) for (cy in centres) {
        val corner = (cx == 6 && cy == 6) || (cx == 6 && cy == centres.last()) || (cx == centres.last() && cy == 6)
        if (corner) continue
        for (dy in -2..2) for (dx in -2..2) {
            val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
            check(qr.dark(cx + dx, cy + dy) == (ring != 1)) { "alignment pattern at $cx,$cy" }
        }
    }

    // Data modules, in two-module columns from the right, upward first, skipping the timing column.
    val bits = ArrayList<Boolean>()
    var x = n - 1
    var up = true
    while (x > 0) {
        if (x == 6) x--
        for (step in 0 until n) {
            val y = if (up) n - 1 - step else step
            for (col in listOf(x, x - 1)) {
                if (function(col, y)) continue
                val flip = when (mask) {
                    0 -> (y + col) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> col % 3 == 0
                    3 -> (y + col) % 3 == 0
                    4 -> (y / 2 + col / 3) % 2 == 0
                    5 -> (y * col) % 2 + (y * col) % 3 == 0
                    6 -> ((y * col) % 2 + (y * col) % 3) % 2 == 0
                    else -> ((y + col) % 2 + (y * col) % 3) % 2 == 0
                }
                bits += qr.dark(col, y) != flip
            }
        }
        x -= 2
        up = !up
    }
    val blocks = dataBlocks[version - 1]
    val ecc = eccPerBlock[version - 1]
    val total = blocks.sum() + ecc * blocks.size
    check(bits.size / 8 == total) { "expected $total codewords, the symbol has room for ${bits.size / 8}" }
    val codewords = IntArray(total) { i -> (0 until 8).fold(0) { v, b -> (v shl 1) or if (bits[i * 8 + b]) 1 else 0 } }

    // Take the interleaving apart: data codewords column by column, then error correction the same way.
    val data = blocks.map { IntArray(it) }
    val check = blocks.map { IntArray(ecc) }
    var at = 0
    for (i in 0 until blocks.max()) for (b in blocks.indices) if (i < blocks[b]) data[b][i] = codewords[at++]
    for (i in 0 until ecc) for (b in blocks.indices) check[b][i] = codewords[at++]

    // Every block must be a Reed-Solomon codeword: zero at the first `ecc` powers of alpha.
    val exp = IntArray(510)
    val log = IntArray(256)
    var v = 1
    for (i in 0 until 255) {
        exp[i] = v
        exp[i + 255] = v
        log[v] = i
        v = v shl 1
        if (v >= 256) v = v xor 0x11D
    }
    fun times(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]
    for (b in blocks.indices) {
        val word = data[b] + check[b]
        for (power in 0 until ecc) {
            val syndrome = word.fold(0) { acc, c -> times(acc, exp[power]) xor c }
            check(syndrome == 0) { "block $b fails error correction at power $power" }
        }
    }

    val stream = data.flatMap { block -> block.flatMap { c -> (7 downTo 0).map { (c ushr it) and 1 } } }
    fun take(from: Int, count: Int) = (0 until count).fold(0) { acc, i -> (acc shl 1) or stream[from + i] }
    check(take(0, 4) == 4) { "not byte mode" }
    val lengthBits = if (version < 10) 8 else 16
    val length = take(4, lengthBits)
    return ByteArray(length) { take(4 + lengthBits + it * 8, 8).toByte() }
}

/** The remainder of [value] ([bits] bits) divided by [poly] ([polyBits] bits), over GF(2). */
private fun remainder(value: Int, poly: Int, polyBits: Int, bits: Int): Int {
    var v = value
    for (i in bits - 1 downTo polyBits - 1) if ((v ushr i) and 1 != 0) v = v xor (poly shl (i - (polyBits - 1)))
    return v
}
