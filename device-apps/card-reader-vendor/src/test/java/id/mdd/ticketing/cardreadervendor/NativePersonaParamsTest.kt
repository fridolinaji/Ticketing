package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST PARAMETER PERSONA NATIVE (Task 8, 10 Des 2026 — dikoreksi 14 Des 2026).
 *
 * ⭐⭐ KOREKSI 14 Des 2026: param ke-4 `mddTicketingSetPerso` = **EPOCH ABSOLUT**,
 * BUKAN delta relatif. Test versi lama ("delta bukan absolut") **mengabadikan
 * penalaran keliru** — kartu venue `CB77F59F` yang jadi bukti saat itu ditulis
 * oleh flow vendor (yang sudah absolut), sehingga ambigu.
 *
 * ⭐ BUKTI KONTROL (kartu `54082C39`, 14 Des 2026 — dua percobaan terkontrol):
 * ```
 * kirim delta 31536000        → tertulis 31536000 → terbaca 1971-01-01 07:00:00 ❌
 * kirim cSessionId + 31536000 → tertulis 1828771178 → terbaca 2027-12-14 14:59:38 ✅
 * ```
 * ⇒ native TIDAK menjumlahkan `cSessionId` ⇒ param yang dikirim WAJIB absolut.
 *
 * Kontrak vendor `MifareTicketingV2:548`:
 * `this.hostCardExpirity = this.cSessionId + Integer.parseInt(split[2]);`
 * lalu `:861` meneruskannya apa adanya ke native.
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
    fun `epoch absolut yang dikirim menghasilkan expiry nyata kartu venue`() {
        val delta = NativePersonaParams.expiryDeltaSec(ONE_YEAR_SEC)
        val expected = NativePersonaParams.expectedExpiry(REAL_CSESSION_ID, delta)
        assertEquals(
            "expiry hasil native harus sama dengan expiry nyata kartu venue",
            REAL_EXPIRY,
            expected,
        )
    }

    @Test
    fun `param ke-4 yang dikirim ke native adalah epoch absolut`() {
        val delta = NativePersonaParams.expiryDeltaSec(ONE_YEAR_SEC)
        val dikirim = NativePersonaParams.hostCardExpirity(REAL_CSESSION_ID, delta)

        // Yang dikirim harus = expiry nyata yang terverifikasi di kartu venue.
        assertEquals(
            "nilai yang dikirim ke native harus epoch absolut (bukan delta)",
            REAL_EXPIRY.toInt(),
            dikirim,
        )
        assertTrue(
            "nilai yang dikirim harus berbeda dari delta mentah " +
                "(delta mentah ⇒ kartu terbaca 1971-01-01)",
            dikirim != delta,
        )
    }

    @Test
    fun `kontrol - delta mentah akan menulis epoch 1971 pada kartu`() {
        // ⭐ Regresi untuk bug yang ditemukan 14 Des 2026: mengirim delta
        // membuat native menulis 31536000 ⇒ terbaca 1971-01-01 07:00:00.
        val delta = NativePersonaParams.expiryDeltaSec(ONE_YEAR_SEC)
        val epochJikaDeltaDikirim = delta.toLong()
        assertEquals(
            "delta yang salah kirim = epoch 1971 (bukti empiris di kartu 54082C39)",
            31_536_000L,
            epochJikaDeltaDikirim,
        )
        // Epoch absolut benar = cSessionId + delta ⇒ jauh dari 1971.
        val absolut = NativePersonaParams.hostCardExpirity(REAL_CSESSION_ID, delta)
        assertTrue(
            "epoch absolut harus > 1.8e9 (tahun 2027), bukan epoch 1971",
            absolut > 1_800_000_000,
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
