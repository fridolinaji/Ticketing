package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Forge payload `debug_response` (Sesi C Tahap 2F, 5 Des 2026)
 *
 * Menguji ability "create sendiri": payload `NAME=VALUE` bisa dibangun,
 * dienkripsi, dan didekripsi ulang dengan aturan transport vendor.
 *
 * ⭐⭐⭐ MENGAPA TEST INI PENTING
 * ------------------------------
 * Ini adalah bukti executable bahwa kita **tidak** bergantung pada
 * server vendor untuk mendapat payload. Kalau aturan enkripsi ini salah,
 * payload buatan kita akan ditolak `activateDebug()` dan seluruh alur
 * self-provisioning mati.
 *
 * ⭐ Fixture **sintetis** — bukan sidik jari canonical venue/produksi.
 */
class VendorPayloadForgeTest {

    /**
     * Seed sintetis (bukan IMEI device sungguhan).
     *
     * Panjang **15 karakter** — sama dengan panjang IMEI asli, supaya
     * posisi byte padding (spasi) identik dengan kondisi produksi.
     */
    private val seed = "TESTSEED0000000"

    /** Triple sintetis 16 byte — bukan key venue sungguhan. */
    private val mk = "000102030405060708090A0B0C0D0E0F"
    private val mc = "101112131415161718191A1B1C1D1E1F"
    private val wk = "202122232425262728292A2B2C2D2E2F"

    @Test
    fun `kunci device di-pad spasi ke 24 byte sesuai aturan vendor`() {
        val key = VendorPayloadForge.buildKey(seed)
        assertEquals(24, key.size)
        // Vendor: while (sb.length() < 24) sb.append(" ")
        assertEquals(seed.padEnd(24, ' '), String(key, Charsets.UTF_8))
        // byte pertama setelah seed adalah spasi, bukan 0x00
        assertEquals(' '.code.toByte(), key[seed.length])
    }

    @Test
    fun `kunci lebih dari 24 byte dipotong ke 24`() {
        val key = VendorPayloadForge.buildKey("A".repeat(40))
        assertEquals(24, key.size)
    }

    @Test
    fun `payload hasil forge bisa didekripsi kembali ke field yang sama`() {
        val fields = linkedMapOf(
            "DeviceId(IMEI)" to seed,
            "MDD" to "NOK",
            "LOKET" to "OK",
            "MDD_MK" to mk,
            "MDD_MC" to mc,
            "MDD_WK" to wk,
        )
        val plain = VendorPayloadForge.buildPlain(fields)
        val key = VendorPayloadForge.buildKey(seed)
        val payload = VendorPayloadForge.encrypt(plain, key)

        // Panjang ciphertext harus kelipatan 8 (NoPadding)
        assertEquals(0, (payload.length / 2) % 8)

        val back = VendorPayloadForge.decrypt(payload, key)
        val parsed = VendorPayloadForge.parseFields(back)
        assertEquals(mk, parsed["MDD_MK"])
        assertEquals(mc, parsed["MDD_MC"])
        assertEquals(wk, parsed["MDD_WK"])
        assertEquals("NOK", parsed["MDD"])
        assertEquals("OK", parsed["LOKET"])
    }

    @Test
    fun `penanda SIGNATURE selalu ada dan Offset minimal 11 agar device bisa memotong`() {
        val plain = VendorPayloadForge.buildPlain(mapOf("MDD_WK" to wk))
        val idx = plain.indexOf("SIGNATURE")
        assertTrue("indeks SIGNATURE harus >= 11", idx >= 11)
        // Device memotong dari (indeks - 11) => sisanya harus berisi field
        val sliced = plain.substring(idx - 11)
        assertTrue(sliced.contains("SIGNATURE"))
        assertTrue(sliced.contains("MDD_WK"))
    }

    @Test
    fun `ganti working key hanya menyentuh field MDD_WK`() {
        val fields = linkedMapOf("MDD_MK" to mk, "MDD_MC" to mc, "MDD_WK" to wk)
        val plain = VendorPayloadForge.buildPlain(fields)
        val newWk = "FFEEDDCCBBAA99887766554433221100"

        val updated = VendorPayloadForge.withWorkingKey(plain, newWk)
        val parsed = VendorPayloadForge.parseFields(updated)

        assertEquals(newWk, parsed["MDD_WK"])
        // Master & MAC key TIDAK boleh berubah
        assertEquals(mk, parsed["MDD_MK"])
        assertEquals(mc, parsed["MDD_MC"])
    }

    @Test
    fun `ganti working key menolak input yang bukan 32 hex`() {
        val plain = VendorPayloadForge.buildPlain(mapOf("MDD_WK" to wk))
        val failed = runCatching { VendorPayloadForge.withWorkingKey(plain, "ABC") }
        assertTrue("harus gagal kalau panjang bukan 32", failed.isFailure)
    }

    @Test
    fun `ganti working key gagal kalau field MDD_WK tidak ada`() {
        val plain = VendorPayloadForge.buildPlain(mapOf("MDD_MK" to mk))
        val failed = runCatching { VendorPayloadForge.withWorkingKey(plain, "AA".repeat(16)) }
        assertTrue("harus gagal kalau MDD_WK tidak ada", failed.isFailure)
    }

    @Test
    fun `payload dengan key berbeda tidak menghasilkan plaintext yang sama`() {
        val plain = VendorPayloadForge.buildPlain(mapOf("MDD_WK" to wk))
        val payload = VendorPayloadForge.encrypt(plain, VendorPayloadForge.buildKey(seed))

        val otherKey = VendorPayloadForge.buildKey("OTHERSEED0000000")
        val other = VendorPayloadForge.decrypt(payload, otherKey)
        assertNotEquals(plain, other)
    }

    @Test
    fun `sidik jari tidak membocorkan nilai key`() {
        val key = VendorPayloadForge.buildKey(seed)
        val fp = VendorPayloadForge.fingerprint(key)
        assertEquals(6, fp.length)
        assertTrue(fp.all { it in '0'..'9' || it in 'A'..'F' })
        // Berbeda seed => sidik jari berbeda
        assertNotEquals(
            fp,
            VendorPayloadForge.fingerprint(VendorPayloadForge.buildKey("OTHERSEED0000000")),
        )
    }
}
