package id.mdd.ticketing.shared.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.SecureRandom

/**
 * ⭐ Uji 3DES no-padding — harus identik dengan implementasi PHP
 * (`backend/tests/Feature/Gate/TripleDesTest.php`).
 *
 * ⭐ Golden vector di bawah DIHASILKAN oleh PHP (implementasi otoritatif),
 *    sehingga parity PHP <-> Kotlin dijamin, bukan asumsi.
 */
class TripleDesTest {

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val random = SecureRandom()

    // ── golden vector dari PHP ────────────────────────────────────────────
    private val goldenKey = hex("00112233445566778899AABBCCDDEEFF0102030405060708")
    private val goldenIv = hex("A1B2C3D4E5F60718")
    private val goldenPlain = hex("00112233445566778899AABBCCDDEEFF")
    private val goldenCipher = hex("BAA23D12750C96A42DE4784178821E5A")

    @Test
    fun `matches golden vector produced by php implementation`() {
        val cipherText = TripleDes.cbcEncrypt(goldenPlain, goldenKey, goldenIv)

        assertEquals("panjang ciphertext harus sama dengan plaintext", goldenPlain.size, cipherText.size)
        assertArrayEquals(goldenCipher, cipherText)

        val plain = TripleDes.cbcDecrypt(goldenCipher, goldenKey, goldenIv)
        assertArrayEquals(goldenPlain, plain)
    }

    @Test
    fun `encrypt output length equals input length`() {
        val key = ByteArray(24).also { random.nextBytes(it) }
        val iv = ByteArray(8).also { random.nextBytes(it) }

        for (size in intArrayOf(8, 16, 24, 32, 64, 128)) {
            val plain = ByteArray(size).also { random.nextBytes(it) }
            val cipherText = TripleDes.cbcEncrypt(plain, key, iv)

            assertEquals("ukuran $size", size, cipherText.size)
        }
    }

    @Test
    fun `encrypt then decrypt round trip preserves payload`() {
        val key = ByteArray(24).also { random.nextBytes(it) }
        val iv = ByteArray(8).also { random.nextBytes(it) }

        repeat(20) {
            val plain = ByteArray(random.nextInt(1, 9) * 8).also { random.nextBytes(it) }
            val cipherText = TripleDes.cbcEncrypt(plain, key, iv)

            val decrypted = TripleDes.cbcDecryptNoPadding(cipherText, key, iv)

            // ⭐ Panjang WAJIB eksak sama — dekripsi NoPadding tidak memotong byte.
            assertEquals(plain.size, decrypted.size)
            assertArrayEquals(plain, decrypted)
        }
    }

    @Test
    fun `rejects payload that is not a multiple of eight bytes`() {
        val key = ByteArray(24).also { random.nextBytes(it) }
        val iv = ByteArray(8).also { random.nextBytes(it) }

        // ⭐ Kontrak no-padding: payload WAJIB kelipatan 8 (identik PHP).
        assertThrows(IllegalArgumentException::class.java) {
            TripleDes.cbcEncrypt(ByteArray(10), key, iv)
        }
    }

    @Test
    fun `different iv produces different ciphertext`() {
        val key = ByteArray(24).also { random.nextBytes(it) }
        val plain = ByteArray(32).also { random.nextBytes(it) }

        val a = TripleDes.cbcEncrypt(plain, key, ByteArray(8).also { random.nextBytes(it) })
        val b = TripleDes.cbcEncrypt(plain, key, ByteArray(8).also { random.nextBytes(it) })

        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `wrong key produces different plaintext`() {
        val plain = ByteArray(32).also { random.nextBytes(it) }
        val cipherText = TripleDes.cbcEncrypt(plain, ByteArray(24).also { random.nextBytes(it) }, ByteArray(8).also { random.nextBytes(it) })

        val wrong = TripleDes.cbcDecryptNoPadding(
            cipherText,
            ByteArray(24).also { random.nextBytes(it) },
            ByteArray(8).also { random.nextBytes(it) },
        )

        assertEquals(plain.size, wrong.size)
        assertFalse(plain.contentEquals(wrong))
    }
}
