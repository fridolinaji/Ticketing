package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Kontrak jalur DECARD untuk auth/read/write engine.
 *
 * ⭐⭐⭐ MENGAPA TEST INI PENTING
 * ------------------------------
 * Driver vendor `dcard_d8_nDriver.m1Auth` (baris 227-231) memakai:
 * ```java
 * int i  = b2 == 65 ? 0 : 4;   // keyType: 0 = key A, 4 = key B
 * int i2 = b >> 2;             // keyIndex = SECTOR (b = blok pertama sektor)
 * dc_load_key_hex(i, i2, keyHex) && dc_authentication(i, i2)
 * ```
 *
 * ⇒ **Indeks kunci adalah SEKTOR, bukan nomor blok.** Kalau salah (pakai
 * nomor blok), autentikasi selalu gagal ⇒ "notif gagal" + kartu tertinggal
 * *selected* ⇒ reader macet.
 *
 * ⭐ Test ini mengunci pemetaan itu tanpa perangkat.
 */
class DecardSectorAuthContractTest {

    @Test
    fun `keyIndex adalah sector bukan nomor blok`() {
        // Sektor 3 -> blok 12,13,14,15. Indeks yang dipakai reader = 3.
        assertEquals(3, DecardSectorAuth.keyIndexForSector(3))
        assertEquals(3, MifareSectorLayout.sectorOfBlock(12))
        assertEquals(3, MifareSectorLayout.sectorOfBlock(15))
    }

    @Test
    fun `sector 0 dan 15 terpetakan dengan benar`() {
        assertEquals(0, MifareSectorLayout.sectorOfBlock(0))
        assertEquals(0, MifareSectorLayout.sectorOfBlock(3))
        assertEquals(15, MifareSectorLayout.sectorOfBlock(60))
        assertEquals(15, MifareSectorLayout.sectorOfBlock(63))
    }

    @Test
    fun `key type A = 0 dan key type B = 4 sesuai driver vendor`() {
        assertEquals(0, DecardSectorAuth.KEY_TYPE_A)
        assertEquals(4, DecardSectorAuth.KEY_TYPE_B)
    }

    @Test
    fun `blok di luar rentang ditolak`() {
        assertTrue(MifareSectorLayout.isValidBlock(12))
        assertTrue(MifareSectorLayout.isValidBlock(63))
        assertTrue(!MifareSectorLayout.isValidBlock(-1))
        assertTrue(!MifareSectorLayout.isValidBlock(64))
    }
}
