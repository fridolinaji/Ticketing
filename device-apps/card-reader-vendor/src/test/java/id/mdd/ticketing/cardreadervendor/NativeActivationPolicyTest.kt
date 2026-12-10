package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST KEBIJAKAN AKTIVASI NATIVE (Task 8, 10 Des 2026).
 *
 * Load-bearing: aturan "kegagalan READ `CardInfoJNI` tidak boleh
 * memblokir WRITE persona" diuji dengan error nyata dari lapangan
 * (`0x1027` = 4135 CRC_ERROR pada kartu persona vendor `2BD2FA9E`).
 */
class NativeActivationPolicyTest {

    @Test
    fun `kegagalan CRC CardInfoJNI TIDAK boleh memblokir write persona`() {
        assertTrue(
            "0x1027 (4135 CRC_ERROR) hanya masalah READ ⇒ boleh lanjut write",
            NativeActivationPolicy.mayProceedToWrite(NativeActivationPolicy.ERR_CRC),
        )
    }

    @Test
    fun `kegagalan AUTH CardInfoJNI juga boleh lanjut - native yang menegakkan auth`() {
        assertTrue(
            "0x5001 (20481) tetap boleh lanjut; native yang menolak tulis",
            NativeActivationPolicy.mayProceedToWrite(NativeActivationPolicy.ERR_MIFARE_AUTH),
        )
    }

    @Test
    fun `error tak dikenal juga tidak boleh memblokir write`() {
        assertTrue(
            NativeActivationPolicy.mayProceedToWrite(9999),
        )
    }

    @Test
    fun `nama persona - prioritas info kartu lalu blok 1 lalu fallback`() {
        assertEquals(
            "MDD TICKETING",
            NativeActivationPolicy.personaName("MDD TICKETING", "LAIN", "TKL-CARD"),
        )
        assertEquals(
            "MDD TICKETING",
            NativeActivationPolicy.personaName(null, "MDD TICKETING", "TKL-CARD"),
        )
        assertEquals(
            "TKL-CARD",
            NativeActivationPolicy.personaName(null, null, "TKL-CARD"),
        )
        assertEquals(
            "TKL-CARD",
            NativeActivationPolicy.personaName("", "  ", "TKL-CARD"),
        )
    }

    @Test
    fun `default persona venue - deposit 0 dan min saldo 0`() {
        assertEquals(0, NativeActivationPolicy.defaultDeposit())
        assertEquals(0, NativeActivationPolicy.defaultMinBalance())
    }

    @Test
    fun `kode error native sesuai tabel kontrak prepaid`() {
        // docs/prepaid/Kontrak-API-Prepaid.md: ERROR_MIFARE_AUTH = 20481.
        assertEquals(20481, NativeActivationPolicy.ERR_MIFARE_AUTH)
        // 4135 = 0x1027 = CRC_ERROR.
        assertEquals(4135, NativeActivationPolicy.ERR_CRC)
        assertFalse(NativeActivationPolicy.ERR_CRC == NativeActivationPolicy.ERR_MIFARE_AUTH)
    }
}
