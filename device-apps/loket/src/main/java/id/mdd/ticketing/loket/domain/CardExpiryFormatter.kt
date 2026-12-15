package id.mdd.ticketing.loket.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * ⭐⭐⭐ FORMAT EXPIRY KARTU UNTUK SERVER (T3.5, 16 Des 2026).
 *
 * ⭐ Kenapa TIDAK pakai `java.time.Instant`:
 * `java.time` baru ada di **API 26** (Android 8.0). Tablet LOKET ini
 * **API 25** (Android 7.1.1) dan project ini `minSdk = 24` **tanpa**
 * core library desugaring ⇒ `java.time.Instant` ⇒
 * `java.lang.NoClassDefFoundError` ⇒ **app crash** saat registrasi.
 *
 * Bukti: crash `LoketViewModel.kt:352` (16 Des 2026, 16:24:52).
 *
 * ⭐ `SimpleDateFormat` + `TimeZone` tersedia sejak **API 1** ⇒ aman di
 * semua device yang didukung project ini. Pola yang sama sudah dipakai
 * di `VendorCardInfoProbe.kt:198`.
 *
 * ⭐ Format output `yyyy-MM-dd` — sama dengan format yang dipakai backend
 * (`Carbon::parse($expiry)->format('Y-m-d')`) dan sama dengan nilai
 * `cards.card_expirity` kartu venue (`2027-12-09`).
 */
object CardExpiryFormatter {

    /** Zona waktu aplikasi — WIB, sesuai hard rule project. */
    private const val ZONE = "Asia/Jakarta"

    private const val PATTERN = "yyyy-MM-dd"

    /**
     * Ubah epoch detik → `yyyy-MM-dd` (WIB).
     *
     * @param epochSec epoch detik (uint), mis. `1828771178`.
     * @return tanggal `yyyy-MM-dd`, atau **string kosong** kalau input
     *         tidak valid (epoch <= 0) — pemanggil tidak boleh mengirim
     *         nilai yang dikarang.
     */
    fun format(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return try {
            SimpleDateFormat(PATTERN, Locale.US).apply {
                timeZone = TimeZone.getTimeZone(ZONE)
            }.format(Date(epochSec * 1000L))
        } catch (_: Throwable) {
            ""
        }
    }
}
