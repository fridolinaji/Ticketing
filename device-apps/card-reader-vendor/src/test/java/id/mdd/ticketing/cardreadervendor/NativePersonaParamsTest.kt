package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST PARAMETER PERSONA NATIVE (Task 8, 10 Des 2026).
 *
 * ⭐ Load-bearing: test "delta bukan absolut" sengaja memakai angka nyata
 * dari kartu venue `CB77F59F` (re-persona 9 Des 2026):
 * ```
 * cSessionId (issued) = 1796799777   ← regDb = 1796799777000000
 * expiry terpakai     = 1828335777   ← 2027-12-09
 * 1828335777 - 1796799777 = 31536000 ← TEPAT 365 hari
 * ```
 * ⇒ param ke-4 `mddTicketingSetPerso` = **DELTA** (detik relatif).
 * Kalau param itu absolut ⇒ `cSessionId + (cSessionId+delta)` **overflow
 * int32** ⇒ expiry acak ⇒ kartu langsung `0x100f ERROR_CARD_EXPIRED`.
 */
class NativePersonaParamsTest {

    private companion object {
        /** cSessionId nyata saat re-persona kartu venue (9 Des 2026). */
        const val REAL_CSESSION_ID = 1_796_799_777

        /** Expiry nyata yang terpakai di kartu venue = 2027-12-09. */
        const val REAL_EXPIRY = 1_828_335_777L

        const val ONE_YEAR_SEC = 31_536_000
    }

    @Test
    fun `expiry delta menghasilkan expiry nyata kartu venue`() {
        val delta = NativePersonaParams.expiryDeltaSec(ONE_YEAR_SEC)
        val expected = NativePersonaParams.expectedExpiry(REAL_CSESSION_ID, delta)
        assertEquals(
            "expiry hasil native harus sama dengan expiry nyata kartu venue",
            REAL_EXPIRY,
            expected,
        )
    }

    @Test
    fun `BUKAN absolut - param delta tidak boleh ditambah cSessionId dua kali`() {
        val delta = NativePersonaParams.expiryDeltaSec(ONE_YEAR_SEC)
        val benar = NativePersonaParams.expectedExpiry(REAL_CSESSION_ID, delta)

        // Versi salah: kirim absolut lalu native menjumlahkan cSessionId lagi.
        val salah = NativePersonaParams.expectedExpiry(
            REAL_CSESSION_ID,
            REAL_CSESSION_ID + delta,
        )
        assertTrue(
            "versi absolut harus berbeda jauh (membuktikan bug overflow int32)",
            kotlin.math.abs(benar - salah) > 86_400L,
        )
    }

    @Test
    fun `regDb adalah 16 digit hex dari epoch issued`() {
        val regDb = NativePersonaParams.regDb(REAL_CSESSION_ID)
        assertEquals("1796799777000000", regDb)
        assertEquals(16, regDb.length)
        assertTrue("regDb harus hex", regDb.all { it in "0123456789ABCDEF" })
        // 8 byte saat di-HexStringToByteArray.
        assertEquals(8, regDb.length / 2)
    }

    @Test
    fun `default expiry delta adalah 365 hari`() {
        assertEquals(ONE_YEAR_SEC, NativePersonaParams.DEFAULT_EXPIRY_DELTA_SEC)
        assertEquals(ONE_YEAR_SEC, NativePersonaParams.expiryDeltaSec())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `delta harus positif`() {
        NativePersonaParams.expiryDeltaSec(0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `cSessionId tidak valid ditolak`() {
        NativePersonaParams.regDb(0)
    }
}
