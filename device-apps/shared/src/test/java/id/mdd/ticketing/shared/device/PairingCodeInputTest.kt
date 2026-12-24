package id.mdd.ticketing.shared.device

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐⭐⭐ REGRESI: input kode pairing TIDAK boleh diubah huruf besarnya.
 *
 * ⭐ BUG LAPANGAN (24 Des 2026): layar setup memaksa `value.uppercase()` ⇒
 * device mengirim huruf besar, sedangkan kode yang terbit sebelum fix bisa
 * campur huruf ⇒ bcrypt *case-sensitive* ⇒ kode BENAR ditolak 401 ⇒ operator
 * melihat "Kode Pairing sudah pernah dipakai".
 *
 * Aturan:
 *  1. Huruf besar/kecil dari operator **harus utuh** (tidak diubah).
 *  2. Spasi & tanda baca dibuang (kode sering disalin dari chat/WhatsApp).
 *  3. Panjang dibatasi 8 karakter.
 *  4. Kode legacy 6 digit tetap utuh.
 */
class PairingCodeInputTest {

    @Test
    fun `huruf kecil tetap huruf kecil`() {
        assertEquals("aB3xY9zQ", normalizePairingCodeInput("aB3xY9zQ"))
    }

    @Test
    fun `huruf besar tetap huruf besar`() {
        assertEquals("7K2M9XQP", normalizePairingCodeInput("7K2M9XQP"))
    }

    @Test
    fun `spasi dan tanda baca dibuang`() {
        assertEquals("7K2M9XQP", normalizePairingCodeInput(" 7K2-M9 XQP "))
        assertEquals("7K2M9XQP", normalizePairingCodeInput("7K2.M9XQP"))
    }

    @Test
    fun `panjang dibatasi delapan karakter`() {
        assertEquals(8, normalizePairingCodeInput("1234567890").length)
    }

    @Test
    fun `kode legacy enam digit tetap utuh`() {
        assertEquals("123456", normalizePairingCodeInput("123456"))
    }

    @Test
    fun `input kosong menghasilkan string kosong`() {
        assertEquals("", normalizePairingCodeInput("   "))
    }
}
