package id.mdd.ticketing.loket.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐⭐⭐ TEST FORMAT EXPIRY KARTU (16 Des 2026).
 *
 * ⭐ Ini test yang mengunci **bug crash** yang ditemukan 16 Des 2026:
 * `java.time.Instant` (API 26+) dipakai di tablet **API 25** (Android 7.1.1)
 * tanpa core library desugaring ⇒ `NoClassDefFoundError` ⇒ app crash saat
 * registrasi kartu (16:24:52, `LoketViewModel.kt:352`).
 *
 * ⭐ `CardExpiryFormatter` memakai `SimpleDateFormat` + `TimeZone`
 * (tersedia sejak API 1) ⇒ aman di semua device yang didukung project.
 *
 * ⭐️ Nilai acuan diambil dari **kartu fisik sungguhan** (`54082C39`,
 * dump `post-topup2-54082C39.txt`) — bukan angka tebakan.
 */
class CardExpiryFormatterTest {

    /**
     * ⭐ Expiry kartu `54082C39` setelah re-persona native.
     * B08 expiry epoch = `1828771178` ⇒ `2027-12-14` (WIB).
     */
    @Test
    fun `epoch expiry kartu asli jadi tanggal WIB yang benar`() {
        assertEquals("2027-12-14", CardExpiryFormatter.format(1828771178L))
    }

    /**
     * ⭐ Expiry kartu venue `CB77F59F` ⇒ `2027-12-09` (WIB).
     */
    @Test
    fun `epoch expiry kartu venue jadi tanggal WIB yang benar`() {
        assertEquals("2027-12-09", CardExpiryFormatter.format(1828335777L))
    }

    /**
     * ⭐ Zona waktu = WIB, bukan UTC. `1828771178` = 2027-12-14 07:59:38 UTC
     * = **2027-12-14 14:59:38 WIB** ⇒ tanggalnya tetap 14 Des.
     * Kalau zona waktu salah (mis. UTC), tanggal bisa bergeser ⇒ data
     * `card_expirity` di server jadi meleset sehari.
     */
    @Test
    fun `konversi memakai zona waktu WIB bukan UTC`() {
        // 1828771178 → 07:59:38 UTC → 14:59:38 WIB (tanggal sama).
        assertEquals("2027-12-14", CardExpiryFormatter.format(1828771178L))

        // Epoch tepat tengah malam WIB → UTC-nya **hari sebelumnya**.
        // 2026-12-15 00:00:00 WIB = 2026-12-14 17:00:00 UTC = 1797267600.
        // Kalau zona waktu salah (UTC) ⇒ hasilnya jadi "2026-12-14" (geser 1 hari).
        assertEquals("2026-12-15", CardExpiryFormatter.format(1797267600L))
    }

    /**
     * ⭐ Epoch <= 0 ⇒ **string kosong**, bukan tanggal karangan.
     * Kolom `card_expirity` kosong ⇒ proteksi expiry server tidak aktif,
     * tapi TIDAK boleh berisi tanggal palsu.
     */
    @Test
    fun `epoch tidak valid menghasilkan string kosong bukan tanggal karangan`() {
        assertEquals("", CardExpiryFormatter.format(0L))
        assertEquals("", CardExpiryFormatter.format(-1L))
        assertEquals("", CardExpiryFormatter.format(Long.MIN_VALUE))
    }

    /**
     * ⭐ Format output harus persis `yyyy-MM-dd` — backend mem-parse dengan
     * `Carbon::parse($expiry)->format('Y-m-d')` dan nilai yang disimpan
     * `cards.card_expirity` juga `Y-m-d` (mis. `2027-12-09`).
     */
    @Test
    fun `format output persis yyyy-MM-dd tanpa jam atau timezone`() {
        val out = CardExpiryFormatter.format(1828771178L)
        assertEquals("panjang harus 10", 10, out.length)
        org.junit.Assert.assertTrue(
            "harus cocok pola yyyy-MM-dd, dapat: $out",
            Regex("""^\d{4}-\d{2}-\d{2}$""").matches(out),
        )
    }
}
