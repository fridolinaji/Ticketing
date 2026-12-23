package id.mdd.ticketing.licenseissuer

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Unit durasi lisensi.
 *
 * ⭐ Semantics HARUS sama dengan script PHP penerbit:
 *   `issue-license-days.php` -> `starts_at` = hari ini 00:00, `not_after` = +N hari 23:59:59
 *   `LicenseIssueCommand`    -> `starts_at` = hari ini 00:00, `not_after` = +N bulan 23:59:59
 */
enum class DurationUnit(val label: String) {
    DAY("Hari"),
    WEEK("Minggu"),
    MONTH("Bulan"),
    YEAR("Tahun"),
}

/**
 * Durasi lisensi yang dipilih pengguna.
 *
 * Timezone selalu Asia/Jakarta (WIB) - bukan zona mesin - supaya masa berlaku
 * lisensi sama persis dengan yang dihitung server.
 */
data class DurationSpec(val amount: Int, val unit: DurationUnit) {

    init {
        require(amount in MIN..MAX) {
            "Durasi harus antara $MIN dan $MAX."
        }
    }

    fun startDate(today: LocalDate): LocalDate = today

    /**
     * Tanggal berakhir = tanggal mulai + durasi.
     *
     * ⭐ `LocalDate.plusMonths` MENGCLAMP (31 Jan + 1 bulan = 28 Feb 2026),
     * sama seperti `CarbonImmutable::addMonths()` di PHP. Ini disengaja.
     */
    fun endDate(today: LocalDate): LocalDate = when (unit) {
        DurationUnit.DAY -> today.plusDays(amount.toLong())
        DurationUnit.WEEK -> today.plusWeeks(amount.toLong())
        DurationUnit.MONTH -> today.plusMonths(amount.toLong())
        DurationUnit.YEAR -> today.plusYears(amount.toLong())
    }

    /** ISO-8601 dengan offset, contoh: `2026-12-23T00:00:00+07:00`. */
    fun startsAt(today: LocalDate): String =
        today.atStartOfDay().atZone(WIB).format(ISO)

    /** ISO-8601 dengan offset, contoh: `2027-01-23T23:59:59+07:00`. */
    fun notAfter(today: LocalDate): String =
        endDate(today).atTime(23, 59, 59).atZone(WIB).format(ISO)

    /** Periode default lisensi, contoh: `2026-12` (harus <= 20 karakter). */
    fun period(today: LocalDate): String = today.format(PERIOD)

    companion object {
        val WIB: ZoneId = ZoneId.of("Asia/Jakarta")
        const val MIN = 1
        const val MAX = 3650

        private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
        private val PERIOD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
    }
}
