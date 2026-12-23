package id.mdd.ticketing.licenseissuer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Semantik durasi lisensi.
 *
 * ⭐ HARUS SAMA dengan script PHP penerbit:
 *   - `issue-license-days.php`: starts_at = hari ini 00:00, not_after = +N hari 23:59:59
 *   - `LicenseIssueCommand`     : starts_at = hari ini 00:00, not_after = +N bulan 23:59:59
 *   - timezone: Asia/Jakarta (WIB) SELALU, walau mesin di zona lain
 */
class DurationSpecTest {

    private val hariIni = LocalDate.of(2026, 12, 23)

    @Test
    fun `satu bulan - berlaku 23 Des 00 00 sampai 23 Jan 23 59 59`() {
        val spec = DurationSpec(1, DurationUnit.MONTH)
        assertEquals("2026-12-23T00:00:00+07:00", spec.startsAt(hariIni))
        assertEquals("2027-01-23T23:59:59+07:00", spec.notAfter(hariIni))
    }

    @Test
    fun `tujuh hari - sama persis dengan issue-license-days php`() {
        val spec = DurationSpec(7, DurationUnit.DAY)
        assertEquals("2026-12-23T00:00:00+07:00", spec.startsAt(hariIni))
        assertEquals("2026-12-30T23:59:59+07:00", spec.notAfter(hariIni))
    }

    @Test
    fun `satu tahun`() {
        val spec = DurationSpec(1, DurationUnit.YEAR)
        assertEquals("2027-12-23T23:59:59+07:00", spec.notAfter(hariIni))
    }

    @Test
    fun `dua minggu sama dengan empat belas hari`() {
        val spec = DurationSpec(2, DurationUnit.WEEK)
        assertEquals("2027-01-06T23:59:59+07:00", spec.notAfter(hariIni))
    }

    @Test
    fun `bulan di-clamp seperti php - 31 Jan plus 1 bulan jadi 28 Feb`() {
        val spec = DurationSpec(1, DurationUnit.MONTH)
        assertEquals("2026-02-28T23:59:59+07:00", spec.notAfter(LocalDate.of(2026, 1, 31)))
    }

    @Test
    fun `bulan di-clamp di tahun kabisat - 31 Jan 2028 plus 1 bulan jadi 29 Feb`() {
        val spec = DurationSpec(1, DurationUnit.MONTH)
        assertEquals("2028-02-29T23:59:59+07:00", spec.notAfter(LocalDate.of(2028, 1, 31)))
    }

    @Test
    fun `periode default mengikuti bulan mulai`() {
        assertEquals("2026-12", DurationSpec(1, DurationUnit.MONTH).period(hariIni))
        assertEquals("2027-01", DurationSpec(1, DurationUnit.MONTH).period(LocalDate.of(2027, 1, 5)))
    }

    @Test
    fun `durasi di luar 1 sampai 3650 ditolak`() {
        assertThrows(IllegalArgumentException::class.java) { DurationSpec(0, DurationUnit.DAY) }
        assertThrows(IllegalArgumentException::class.java) { DurationSpec(-1, DurationUnit.DAY) }
        assertThrows(IllegalArgumentException::class.java) { DurationSpec(3651, DurationUnit.DAY) }
    }

    @Test
    fun `waktu selalu ditulis dalam zona WIB`() {
        val spec = DurationSpec(1, DurationUnit.DAY)
        assertTrue(spec.startsAt(hariIni).endsWith("+07:00"))
        assertTrue(spec.notAfter(hariIni).endsWith("+07:00"))
        assertTrue(spec.startsAt(hariIni).startsWith("2026-12-23T00:00:00"))
        assertTrue(spec.notAfter(hariIni).startsWith("2026-12-24T23:59:59"))
    }
}
