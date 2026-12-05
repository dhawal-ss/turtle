package app.turtleplayer.bridge

/**
 * A QR code symbol, [size] modules a side. Turtle draws one on a TV so a phone can pick up the
 * sign-in link ([TvSignIn]); nothing else uses it, so it does only what that needs: bytes, error
 * level M (15% of the symbol may be unreadable), versions 1 to 10 (up to 213 bytes).
 *
 * The layout follows ISO/IEC 18004: function patterns first, then the codewords in the zigzag from
 * the bottom right, then the mask with the lowest penalty. A reader needs four light modules of
 * margin on every side; whoever draws it adds them.
 */
class QrCode internal constructor(val version: Int, val mask: Int, private val modules: BooleanArray) {
    val size: Int = version * 4 + 17

    /** True where the module at column [x], row [y] is dark. */
    fun dark(x: Int, y: Int): Boolean = modules[y * size + x]

    companion object {
        /** The symbol for [text] as UTF-8, or null when it is longer than version 10 holds. */
        fun encode(text: String): QrCode? = encode(text.encodeToByteArray())

        fun encode(bytes: ByteArray): QrCode? {
            val version = (1..MAX_VERSION).firstOrNull { bytes.size <= capacity(it) } ?: return null
            val codewords = interleave(version, dataCodewords(version, bytes))
            val grid = QrGrid(version)
            grid.drawFunctionPatterns()
            grid.drawCodewords(codewords)
            var best = 0
            var bestPenalty = Int.MAX_VALUE
            for (mask in 0 until 8) {
                grid.applyMask(mask)
                grid.drawFormat(mask)
                val penalty = grid.penalty()
                if (penalty < bestPenalty) {
                    best = mask
                    bestPenalty = penalty
                }
                grid.applyMask(mask) // XOR again takes it off
            }
            grid.applyMask(best)
            grid.drawFormat(best)
            return QrCode(version, best, grid.modules)
        }

        internal const val MAX_VERSION = 10

        /** Error correction codewords in each block at level M, by version. */
        private val eccPerBlock = intArrayOf(0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26)

        /** Blocks at level M, by version. */
        private val blocks = intArrayOf(0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5)

        /** Modules that carry data or error correction in a symbol of [version]. */
        internal fun rawModules(version: Int): Int {
            var count = (16 * version + 128) * version + 64
            if (version >= 2) {
                val align = version / 7 + 2
                count -= (25 * align - 10) * align - 55
                if (version >= 7) count -= 36
            }
            return count
        }

        internal fun dataCodewordCount(version: Int): Int = rawModules(version) / 8 - eccPerBlock[version] * blocks[version]

        /** Bytes of text a symbol of [version] holds: its data codewords less the mode and length header. */
        internal fun capacity(version: Int): Int = dataCodewordCount(version) - if (version < 10) 2 else 3

        /** Mode, length, the bytes, the terminator, and padding out to the version's data codewords. */
        internal fun dataCodewords(version: Int, bytes: ByteArray): IntArray {
            val total = dataCodewordCount(version)
            val bits = QrBits(total)
            bits.put(0b0100, 4)
            bits.put(bytes.size, if (version < 10) 8 else 16)
            for (b in bytes) bits.put(b.toInt() and 0xFF, 8)
            bits.put(0, minOf(4, total * 8 - bits.length))
            bits.put(0, (8 - bits.length % 8) % 8)
            var pad = 0xEC
            while (bits.length < total * 8) {
                bits.put(pad, 8)
                pad = pad xor (0xEC xor 0x11)
            }
            return bits.codewords
        }

        /** Splits [data] into the version's blocks, adds each block's error correction, and interleaves them. */
        internal fun interleave(version: Int, data: IntArray): IntArray {
            val count = blocks[version]
            val ecc = eccPerBlock[version]
            val raw = rawModules(version) / 8
            val shortBlocks = count - raw % count
            val shortLength = raw / count
            val divisor = reedSolomonDivisor(ecc)
            val dataParts = ArrayList<IntArray>(count)
            val eccParts = ArrayList<IntArray>(count)
            var at = 0
            for (i in 0 until count) {
                val length = shortLength - ecc + if (i < shortBlocks) 0 else 1
                val part = data.copyOfRange(at, at + length)
                at += length
                dataParts += part
                eccParts += reedSolomonRemainder(part, divisor)
            }
            val out = IntArray(raw)
            var o = 0
            for (i in 0..shortLength - ecc) for (part in dataParts) if (i < part.size) out[o++] = part[i]
            for (i in 0 until ecc) for (part in eccParts) out[o++] = part[i]
            return out
        }

        /** The generator polynomial of [degree], highest power first, without its leading 1. */
        internal fun reedSolomonDivisor(degree: Int): IntArray {
            val result = IntArray(degree)
            result[degree - 1] = 1
            var root = 1
            repeat(degree) {
                for (j in result.indices) {
                    result[j] = multiply(result[j], root)
                    if (j + 1 < result.size) result[j] = result[j] xor result[j + 1]
                }
                root = multiply(root, 2)
            }
            return result
        }

        internal fun reedSolomonRemainder(data: IntArray, divisor: IntArray): IntArray {
            val result = IntArray(divisor.size)
            for (b in data) {
                val factor = b xor result[0]
                result.copyInto(result, 0, 1)
                result[result.size - 1] = 0
                for (i in result.indices) result[i] = result[i] xor multiply(divisor[i], factor)
            }
            return result
        }

        /** Multiplication in GF(256) over x^8 + x^4 + x^3 + x^2 + 1. */
        internal fun multiply(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z
        }

        /** The 15 format bits for level M and [mask]: 5 data bits, 10 of BCH, under the fixed pattern. */
        internal fun formatBits(mask: Int): Int {
            val data = (LEVEL_M shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            return ((data shl 10) or rem) xor 0x5412
        }

        /** The 18 version bits (version 7 and up): 6 data bits and 12 of BCH. */
        internal fun versionBits(version: Int): Int {
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            return (version shl 12) or rem
        }

        /** Centres of the alignment patterns along one axis. */
        internal fun alignmentCentres(version: Int): IntArray =
            when {
                version == 1 -> intArrayOf()
                version < 7 -> intArrayOf(6, version * 4 + 10)
                else -> intArrayOf(6, version * 2 + 8, version * 4 + 10)
            }

        private const val LEVEL_M = 0
    }
}

/** A string of bits, written high bit first into codewords. */
private class QrBits(capacity: Int) {
    val codewords = IntArray(capacity)
    var length = 0
        private set

    fun put(value: Int, count: Int) {
        for (i in count - 1 downTo 0) {
            if ((value ushr i) and 1 != 0) codewords[length ushr 3] = codewords[length ushr 3] or (0x80 ushr (length and 7))
            length++
        }
    }
}

/** The symbol while it is being drawn: the modules, and which of them belong to a function pattern. */
private class QrGrid(private val version: Int) {
    val size = version * 4 + 17
    val modules = BooleanArray(size * size)
    private val function = BooleanArray(size * size)

    private fun set(x: Int, y: Int, dark: Boolean) {
        modules[y * size + x] = dark
        function[y * size + x] = true
    }

    fun drawFunctionPatterns() {
        for (i in 0 until size) {
            set(6, i, i % 2 == 0)
            set(i, 6, i % 2 == 0)
        }
        finder(3, 3)
        finder(size - 4, 3)
        finder(3, size - 4)
        val centres = QrCode.alignmentCentres(version)
        val last = centres.size - 1
        for (i in centres.indices) for (j in centres.indices) {
            // The three corners with a finder pattern have no alignment pattern.
            if ((i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)) continue
            for (dy in -2..2) for (dx in -2..2) set(centres[i] + dx, centres[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        }
        drawFormat(0) // reserves the format modules; the real bits come with the mask
        if (version >= 7) {
            val bits = QrCode.versionBits(version)
            for (i in 0 until 18) {
                val dark = (bits ushr i) and 1 != 0
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, dark)
                set(b, a, dark)
            }
        }
    }

    /** A finder pattern centred on ([cx], [cy]) with its light separator. */
    private fun finder(cx: Int, cy: Int) {
        for (dy in -4..4) for (dx in -4..4) {
            val x = cx + dx
            val y = cy + dy
            if (x !in 0 until size || y !in 0 until size) continue
            val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
            set(x, y, ring != 2 && ring != 4)
        }
    }

    /** Both copies of the format bits, and the module that is always dark. */
    fun drawFormat(mask: Int) {
        val bits = QrCode.formatBits(mask)
        fun bit(i: Int) = (bits ushr i) and 1 != 0
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6))
        set(8, 8, bit(7))
        set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(size - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, size - 15 + i, bit(i))
        set(8, size - 8, true)
    }

    /** Lays [codewords] in two-module columns from the right edge, alternately up and down. */
    fun drawCodewords(codewords: IntArray) {
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5 // the vertical timing pattern takes a whole column
            for (step in 0 until size) for (j in 0..1) {
                val x = right - j
                val upward = (right + 1) and 2 == 0
                val y = if (upward) size - 1 - step else step
                if (function[y * size + x] || i >= codewords.size * 8) continue
                modules[y * size + x] = (codewords[i ushr 3] ushr (7 - (i and 7))) and 1 != 0
                i++
            }
            right -= 2
        }
    }

    /** Flips the data modules the mask picks; applying the same mask again restores them. */
    fun applyMask(mask: Int) {
        for (y in 0 until size) for (x in 0 until size) {
            if (function[y * size + x]) continue
            if (masked(mask, x, y)) modules[y * size + x] = !modules[y * size + x]
        }
    }

    /** The standard's four penalty rules; the mask with the lowest total reads best. */
    fun penalty(): Int {
        var result = 0
        // Runs of five or more in a row or column, and finder-like patterns.
        for (vertical in listOf(false, true)) for (a in 0 until size) {
            var run = 0
            var colour = false
            var history = 0
            for (b in 0 until size) {
                val dark = if (vertical) modules[b * size + a] else modules[a * size + b]
                if (b > 0 && dark == colour) {
                    run++
                    if (run == 5) result += 3 else if (run > 5) result++
                } else {
                    colour = dark
                    run = 1
                }
                history = ((history shl 1) or (if (dark) 1 else 0)) and 0x7FF
                if (b >= 10 && (history == 0b10111010000 || history == 0b00001011101)) result += 40
            }
        }
        // Two-by-two blocks of one colour.
        for (y in 0 until size - 1) for (x in 0 until size - 1) {
            val c = modules[y * size + x]
            if (c == modules[y * size + x + 1] && c == modules[(y + 1) * size + x] && c == modules[(y + 1) * size + x + 1]) result += 3
        }
        // How far the share of dark modules is from half, in steps of 5%.
        val dark = modules.count { it }
        result += (kotlin.math.abs(dark * 20 - modules.size * 10) / modules.size) * 10
        return result
    }
}

/** True where [mask] (0 to 7) flips the module at column [x], row [y]. */
internal fun masked(mask: Int, x: Int, y: Int): Boolean =
    when (mask) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> (x / 3 + y / 2) % 2 == 0
        5 -> x * y % 2 + x * y % 3 == 0
        6 -> (x * y % 2 + x * y % 3) % 2 == 0
        else -> ((x + y) % 2 + x * y % 3) % 2 == 0
    }
