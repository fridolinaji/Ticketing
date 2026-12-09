package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST - semantik hasil sesi kartu vendor (Tahap 8).
 *
 * Bukti lapangan (9 Des 2026, kartu venue CB77F59F):
 *
 *   VendorCardSession: mddTicketingActivate -> true err=0x9000
 *   VendorCardSession: mddTicketingValidateKeyJNI -> false
 *   VendorTopUp: TOPUP ... -> ok=true status=0x0000
 *
 * Native **succeed** menulis kartu walau `validateKey` menolak.
 * Alur top-up vendor (`MifareTicketingV2.topupBalanceCardTask`) memang
 * tidak pernah memanggil `mddTicketingValidateKeyJNI` - validasi kunci
 * hanya dipakai di `activateKey` (jalur aktivasi kartu).
 *
 * Karena itu `ok` harus berarti "sesi native siap dipakai untuk tulis",
 * sedangkan hasil validasi kunci dilaporkan terpisah lewat `keyValidated`.
 */
class VendorCardSessionResultTest {

    @Test
    fun `sesi siap tulis tetap ok walau validasi kunci ditolak`() {
        val result = VendorCardSession.Result(
            ok = true,
            cardKey = ByteArray(16) { 0x11 },
            error = null,
            keyValidated = false,
        )

        assertTrue("sesi native siap harus ok", result.ok)
        assertFalse("validasi kunci ditolak dilaporkan terpisah", result.keyValidated)
        assertEquals(null, result.error)
    }

    @Test
    fun `validasi kunci lolos ditandai keyValidated true`() {
        val result = VendorCardSession.Result(
            ok = true,
            cardKey = ByteArray(16) { 0x11 },
            error = null,
            keyValidated = true,
        )

        assertTrue(result.ok)
        assertTrue(result.keyValidated)
    }

    @Test
    fun `sesi gagal tetap ok false dan error terisi`() {
        val result = VendorCardSession.Result(
            ok = false,
            cardKey = null,
            error = "activateDebug gagal (payload venue ditolak)",
        )

        assertFalse(result.ok)
        assertTrue(result.error!!.contains("activateDebug"))
        assertFalse("sesi gagal tidak boleh diklaim key tervalidasi", result.keyValidated)
    }

    @Test
    fun `kunci kartu tetap dikembalikan walau validasi ditolak`() {
        // Kunci kartu (blok 4) dibutuhkan bahan self-provisioning.
        val key = ByteArray(16) { 0x22 }
        val result = VendorCardSession.Result(
            ok = true,
            cardKey = key,
            error = null,
            keyValidated = false,
        )

        assertEquals(16, result.cardKey!!.size)
        assertTrue(result.cardKey!!.contentEquals(key))
    }
}
