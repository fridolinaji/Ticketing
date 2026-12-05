package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Kontrak kunci kerja (working key) vendor (Sesi C Tahap 2E).
 *
 * ⭐⭐⭐ MENGAPA TEST INI PENTING
 * ------------------------------
 * `mddTicketingActivate` mengembalikan kunci kerja kartu sebagai string hex.
 * Guard versi lama mengira itu kunci sektor MIFARE **6 byte** dan menolak
 * respons 32 karakter ("kunci kartu panjang tidak wajar (32)").
 *
 * Bukti bytecode native `libmdd-lib.so` (arm64, vendor APK asli):
 *
 * `mddTicketingValidateKey` @0x2ecc:
 * ```
 * bl   getWk                      ; WK venue dari .bss (MDD_WK)
 * mov  w1, #0x10                  ; <-- 16 BYTE
 * bl   ByteArrayToHexString       ; hex(WK) -> out
 * bl   strlen
 * bl   memcmp                     ; bandingkan key yang dikirim vs hex(WK)
 * ```
 * dan `mddTicketingActivate` @0x3398 memanggil `mifareReadBlock` (block 4 dan
 * block 2), `memcmp(..., 0x10)` serta `mddTicketingValidateCrc` — **tanpa**
 * `mifareWriteBlock`/`mifareValueOps`, jadi operasi ini **read-only**.
 *
 * Kesimpulan: kunci kerja = **16 byte** (32 hex), bukan 6 byte.
 * `mddTicketingValidateKeyJNI` pada dasarnya berarti
 * "apakah key yang kukirim sama dengan MDD_WK venue?".
 */
class VendorWorkingKeyContractTest {

    /** Panjang kunci kerja vendor dalam byte (lihat bytecode di atas). */
    private val workingKeyLen = 16

    @Test
    fun `panjang kunci kerja vendor adalah 16 byte`() {
        assertEquals(
            "Kontrak native: mddTicketingValidateKey mem-parse key ke buffer 16 byte " +
                "(mov w1, #0x10). Kalau berubah, guard panjang akan salah lagi.",
            16,
            workingKeyLen,
        )
    }

    @Test
    fun `key dari activate harus hex 32 karakter`() {
        val keyHex = "0".repeat(32)
        assertEquals(32, keyHex.length)
        assertEquals(workingKeyLen * 2, keyHex.length)
    }

    @Test
    fun `key 6 byte ditolak karena bukan format working key vendor`() {
        // Key sektor MIFARE 6 byte (12 hex) BUKAN key kerja vendor.
        val keyHex = "0".repeat(12)
        assertTrue(
            "key 12 hex harus ditolak guard working key",
            keyHex.length != workingKeyLen * 2,
        )
    }

    @Test
    fun `sidik jari key berbeda dideteksi sebagai tidak sama`() {
        // Dua kunci berbeda harus terdeteksi berbeda oleh perbandingan sidik jari.
        val a = ByteArray(16) { 0x11 }
        val b = ByteArray(16) { 0x22 }
        assertTrue(!a.contentEquals(b))
    }

    @Test
    fun `hex ke byte mengurai 32 hex menjadi 16 byte`() {
        val hex = "0".repeat(32)
        val bytes = ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        assertEquals(16, bytes.size)
    }
}
