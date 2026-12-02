package id.mdd.ticketing.shared.gate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST KEBIJAKAN PEMASANGAN RUNTIME KEY.
 *
 * ⭐⭐⭐ KOREKSI 2 Des 2026 — TEST INI TETAP RELEVAN, TAPI ALASANNYA BERUBAH
 * ------------------------------------------------------------------------
 * Versi lama test ini menganggap keyring backend **korup off-by-2**
 * (`eb22c67a50d4` vs `bf8cda8e2f52`). ❌ **TERBUKTI SALAH.**
 *
 * Disassembly `getKeyJNI` (`libnative-lib.so` @ `0x3d8bc`) menunjukkan fungsi
 * itu **tanpa cabang** — selalu memuat 24 byte dari `.rodata` @ **`0x7d036`**,
 * dan 24 byte itu **sha256-identik** dengan `material->key()` server.
 * ⇒ Keyring backend **benar**; yang keliru adalah offset pembacaan.
 *
 * ⭐⭐⭐ TAPI ATURAN INI TETAP WAJIB — alasannya berubah:
 * `setRandom(String)` hanya menyimpan **24 byte pertama dari String** apa
 * adanya. Key canonical memang **sengaja binary** (2 byte non-ASCII di
 * depan sisanya ASCII-printable) ⇒ kalau dipaksakan lewat String, byte-nya
 * berubah dan kunci tersimpan ≠ kunci server.
 *
 * Dan karena `getKeyJNI()` sudah membaca kunci yang sama secara langsung dari
 * `.rodata`, **install via `setRandom` tidak diperlukan** untuk parity 3DES.
 *
 * ⭐ Test ini mengunci aturan: runtime key yang mau diangkut lewat
 * `setRandom(String)` **wajib** ASCII-printable, supaya key yang tidak bisa
 * diangkut 1:1 tidak bisa lolos diam-diam.
 *
 * ⚠️ **Semua fixture di file ini SINTETIS** — tidak pernah menyalin byte
 * material kunci nyata ke dalam source (aturan no-secrets-in-code).
 */
class RuntimeKeyPolicyTest {

    /** Key canonical vendor (ASCII) - pengganti kunci server yang valid. */
    private val canonicalAscii = "SYNTHETIC-RUNTIME-KEY-01".toByteArray(Charsets.US_ASCII)

    // ── key valid ───────────────────────────────────────────────────────────

    @Test
    fun `key ASCII 24 byte lolos`() {
        val verdict = RuntimeKeyPolicy.verify(canonicalAscii)
        assertTrue("harus valid: ${verdict.reason}", verdict.isValid)
        assertEquals("", verdict.reason)
    }

    @Test
    fun `seed string 24 char persis`() {
        val seed = RuntimeKeyPolicy.toSeedString(canonicalAscii)
        assertEquals(24, seed.length)
        assertEquals("SYNTHETIC-RUNTIME-KEY-01", seed)
    }

    @Test
    fun `seed string menghasilkan byte identik`() {
        val seed = RuntimeKeyPolicy.toSeedString(canonicalAscii)
        assertTrue(seed.toByteArray(Charsets.US_ASCII).contentEquals(canonicalAscii))
    }

    // ── panjang salah ───────────────────────────────────────────────────────

    @Test
    fun `key terlalu pendek ditolak`() {
        val verdict = RuntimeKeyPolicy.verify(ByteArray(23))
        assertFalse(verdict.isValid)
        assertTrue("harus menyebut panjang", verdict.reason.contains("23"))
    }

    @Test
    fun `key terlalu panjang ditolak`() {
        val verdict = RuntimeKeyPolicy.verify(ByteArray(25))
        assertFalse(verdict.isValid)
        assertTrue("harus menyebut panjang", verdict.reason.contains("25"))
    }

    @Test
    fun `key kosong ditolak`() {
        assertFalse(RuntimeKeyPolicy.verify(ByteArray(0)).isValid)
    }

    // ── non-ASCII ───────────────────────────────────────────────────────────

    @Test
    fun `key non-ASCII ditolak`() {
        val key = ByteArray(24) { 0x41 }
        key[0] = 0xC3.toByte()
        key[1] = 0xA9.toByte()

        val verdict = RuntimeKeyPolicy.verify(key)
        assertFalse("key non-ASCII harus ditolak", verdict.isValid)
        assertTrue(
            "harus menyebut non-ASCII",
            verdict.reason.contains("non-ASCII", ignoreCase = true),
        )
    }

    @Test
    fun `regresi off-by-2 keyring backend ditolak`() {
        // ⭐⭐⭐ BUG NYATA: keyring backend = b"\xe3\xa3" + canonical[0:22].
        val corrupt = ByteArray(24)
        corrupt[0] = 0xC3.toByte()
        corrupt[1] = 0xA9.toByte()
        canonicalAscii.copyInto(corrupt, destinationOffset = 2, endIndex = 22)

        val verdict = RuntimeKeyPolicy.verify(corrupt)
        assertFalse(
            "keyring korup off-by-2 harus ditolak sebelum sampai ke native",
            verdict.isValid,
        )
    }

    @Test
    fun `byte 0x7F dan 0x80 ditolak`() {
        val key = ByteArray(24) { 0x41 }
        key[0] = 0x7F
        assertFalse("0x7F bukan printable", RuntimeKeyPolicy.verify(key).isValid)

        key[0] = 0x80.toByte()
        assertFalse("0x80 bukan printable", RuntimeKeyPolicy.verify(key).isValid)
    }

    @Test
    fun `byte 0x20 dan 0x7E diterima`() {
        val key = ByteArray(24) { 0x41 }
        key[0] = 0x20
        assertTrue("0x20 printable", RuntimeKeyPolicy.verify(key).isValid)

        key[0] = 0x7E
        assertTrue("0x7E printable", RuntimeKeyPolicy.verify(key).isValid)
    }

    @Test
    fun `toSeedString melempar exception untuk key tidak valid`() {
        val key = ByteArray(24) { 0x41 }
        key[0] = 0xC3.toByte()

        try {
            RuntimeKeyPolicy.toSeedString(key)
            throw AssertionError("Harus melempar exception")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `semua key ASCII 24 byte menghasilkan seed 24 byte`() {
        // Sweep seluruh byte printable — pastikan tidak ada yang "bolos".
        for (v in 0x20..0x7E) {
            val key = ByteArray(24) { v.toByte() }
            val seed = RuntimeKeyPolicy.toSeedString(key)
            assertEquals("byte 0x${v.toString(16)}", 24, seed.length)
            assertTrue(
                "byte 0x${v.toString(16)} harus bolos",
                seed.toByteArray(Charsets.US_ASCII).contentEquals(key),
            )
        }
    }
}
