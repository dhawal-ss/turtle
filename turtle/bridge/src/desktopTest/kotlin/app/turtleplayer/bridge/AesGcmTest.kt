package app.turtleplayer.bridge

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Our GCM mode (the iPhone's path) against the JVM's own cipher and NIST's published vectors. */
class AesGcmTest {
    private fun block(key: ByteArray): (ByteArray) -> ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return { cipher.doFinal(it) }
    }

    private fun jvmSeal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    private fun ByteArray.hex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test
    fun nistTestCasesOneAndTwo() {
        val key = ByteArray(16)
        val nonce = ByteArray(12)
        assertEquals("58e2fccefa7e3061367f1d57a4e7455a", AesGcm.seal(block(key), nonce, ByteArray(0), ByteArray(0)).hex())
        assertEquals(
            "0388dace60b6a392f328c2b971b2fe78" + "ab6e47d42cec13bdf53a67b21257bddf",
            AesGcm.seal(block(key), nonce, ByteArray(16), ByteArray(0)).hex(),
        )
    }

    @Test
    fun nistTestCaseFourHasAssociatedDataAndAPartBlock() {
        val key = hex("feffe9928665731c6d6a8f9467308308")
        val nonce = hex("cafebabefacedbaddecaf888")
        val plain =
            hex(
                "d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a72" +
                    "1c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39",
            )
        val aad = hex("feedfacedeadbeeffeedfacedeadbeefabaddad2")
        val sealed = AesGcm.seal(block(key), nonce, plain, aad).hex()
        assertEquals("5bc94fbc3221a5db94fae95ae7121a47", sealed.takeLast(32))
        assertEquals("42831ec2217774244b7221b784d0d49c", sealed.take(32))
    }

    @Test
    fun matchesTheJvmCipherAtEveryLengthAndKeySize() {
        val random = Random(41873)
        for (keyBytes in listOf(16, 32)) {
            for (length in listOf(0, 1, 15, 16, 17, 31, 32, 33, 100, 1000, 4097)) {
                for (aadLength in listOf(0, 1, 16, 27)) {
                    val key = random.nextBytes(keyBytes)
                    val nonce = random.nextBytes(12)
                    val plain = random.nextBytes(length)
                    val aad = random.nextBytes(aadLength)
                    val expected = jvmSeal(key, nonce, plain, aad)
                    assertContentEquals(expected, AesGcm.seal(block(key), nonce, plain, aad), "key $keyBytes, $length bytes, aad $aadLength")
                    assertContentEquals(plain, assertNotNull(AesGcm.open(block(key), nonce, expected, aad)))
                }
            }
        }
    }

    @Test
    fun aChangedByteTagAadKeyOrNonceDoesNotOpen() {
        val random = Random(7)
        val key = random.nextBytes(32)
        val nonce = random.nextBytes(12)
        val aad = "turtle".encodeToByteArray()
        val sealed = AesGcm.seal(block(key), nonce, random.nextBytes(40), aad)
        assertNotNull(AesGcm.open(block(key), nonce, sealed, aad))
        for (at in listOf(0, 39, 40, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertNull(AesGcm.open(block(key), nonce, changed, aad), "byte $at")
        }
        assertNull(AesGcm.open(block(key), nonce, sealed, "turtlf".encodeToByteArray()))
        assertNull(AesGcm.open(block(random.nextBytes(32)), nonce, sealed, aad))
        assertNull(AesGcm.open(block(key), random.nextBytes(12), sealed, aad))
        assertNull(AesGcm.open(block(key), nonce, sealed.copyOf(15), aad))
    }

    @Test
    fun whatAnIphoneSealsTheTvOpensAndBack() {
        val key = TvPairing.key(ByteArray(16) { it.toByte() })
        val nonce = ByteArray(12) { (it * 7).toByte() }
        val plain = "session".encodeToByteArray()
        val fromPhone = nonce + AesGcm.seal(block(key), nonce, plain, TvPairing.sessionAad)
        assertContentEquals(plain, tvPairingOpen(key, fromPhone, TvPairing.sessionAad))
        val fromTv = tvPairingSeal(key, "ok".encodeToByteArray(), TvPairing.resultAad)
        val opened = AesGcm.open(block(key), fromTv.copyOf(12), fromTv.copyOfRange(12, fromTv.size), TvPairing.resultAad)
        assertContentEquals("ok".encodeToByteArray(), opened)
    }

    @Test
    fun aWholeReplyIsReadIntoStatusAndBody() {
        val reply = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\ncontent-length: 3\r\nConnection: close\r\n\r\n".encodeToByteArray() + byteArrayOf(1, 2, 3)
        val posted = assertNotNull(tvPairingReadReply(reply))
        assertEquals(200, posted.status)
        assertContentEquals(byteArrayOf(1, 2, 3), posted.body)
        assertEquals(403, assertNotNull(tvPairingReadReply("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".encodeToByteArray())).status)
        assertNull(tvPairingReadReply(reply.copyOf(reply.size - 1)), "a body cut short")
        assertNull(tvPairingReadReply("HTTP/1.1 200 OK\r\nContent-Length: 3\r\n".encodeToByteArray()), "no end of head")
        assertNull(tvPairingReadReply("nonsense\r\n\r\n".encodeToByteArray()))
        assertNull(tvPairingReadReply(ByteArray(0)))
    }
}
