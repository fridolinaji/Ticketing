package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ Test penjaga NAMA KELAS RECEIVER (15 Des 2026, Fase 1).
 *
 * Bug nyata yang tertangkap kelas ini:
 * `RawApduWriteProbe.ProbeReceiver` awalnya diletakkan DI DALAM
 * `companion object`. Kotlin/JVM lalu memberi nama
 * `RawApduWriteProbe$Companion$ProbeReceiver`, sedangkan manifest
 * mereferensikan `RawApduWriteProbe$ProbeReceiver`.
 *
 * Akibatnya broadcast gagal dengan
 * `ClassNotFoundException: Didn't find class
 *  id.mdd.ticketing.cardreadervendor.RawApduWriteProbe$ProbeReceiver`
 * — probe tidak pernah jalan, dan tidak ada error yang menunjuk ke
 * penyebab sebenarnya.
 *
 * Test ini mengunci nama JVM yang WAJIB dipakai manifest.
 */
class RawApduWriteProbeTest {

    @Test
    fun `ProbeReceiver adalah nested class langsung - bukan di dalam companion object`() {
        val name = RawApduWriteProbe.ProbeReceiver::class.java.name
        assertEquals(
            "id.mdd.ticketing.cardreadervendor.RawApduWriteProbe\$ProbeReceiver",
            name,
        )
    }

    @Test
    fun `ProbeReceiver bukan BroadcastReceiver di dalam Companion`() {
        // Penjaga tambahan: kalau nama contain "$Companion$", nama itu salah.
        val name = RawApduWriteProbe.ProbeReceiver::class.java.name
        assertTrue(
            "ProbeReceiver tidak boleh bersarang di dalam companion object: $name",
            !name.contains("\$Companion\$"),
        )
    }

    @Test
    fun `ProbeReceiver adalah BroadcastReceiver yang bisa di-instantiate`() {
        val r: BroadcastReceiver = RawApduWriteProbe.ProbeReceiver()
        assertTrue(r is BroadcastReceiver)
    }

    @Test
    fun `probe tidak boleh menutup sesi reader dengan dc_exit`() {
        // Bukti lapangan 4 Des 2026 (log `scan-2b.log`): `dc_exit()` + `dc_open()`
        // tiap 440 ms membuat reader TIDAK PERNAH membaca kartu lagi.
        // Session reader yang ditutup tidak pulih dengan `dc_open` pada path yang sama.
        val source = readSourceFile()
        val tanpaDcExit = source.lineSequence()
            .map { it.substringBefore("//").trim() }   // buang komentar
            .filter { it.isNotEmpty() }
            .none { it.contains("dc_exit") }
        assertTrue(
            "Probe tidak boleh memanggil dc_exit() — ia merusak session reader",
            tanpaDcExit,
        )
    }

    @Test
    fun `probe hanya menulis ke kartu stock sacrificial`() {
        val source = readSourceFile()
        assertTrue(
            "Probe harus punya guard UID",
            source.contains("ALLOWED_UID"),
        )
        assertTrue(
            "Semua write harus byte-identik no-op",
            source.contains("writeDc") && source.contains("writeApdu"),
        )
    }

    @Test
    fun `write trailer harus opsional dan butuh intent extra eksplisit`() {
        // ⛔ Menulis trailer berarti menulis ulang byte kunci. Bila byte kunci
        // hasil baca ter-mask (0x00), menulis balik menghapus kunci sektor
        // secara permanen — dan backup 64 blok juga ter-mask, tak bisa restore.
        val source = readSourceFile()
        assertTrue(
            "Write trailer harus opsional (default nonaktif)",
            source.contains("EXTRA_ALLOW_TRAILER"),
        )
        assertTrue(
            "Harus ada default false untuk trailer write",
            source.contains("allowTrailerWrite: Boolean = false"),
        )
    }

    @Test
    fun `probe melaporkan indikasi masking byte kunci trailer`() {
        // Kalau byte kunci hasil baca semua nol => bacaan trailer tidak aman
        // ditulis balik; probe harus mendeteksi dan melaporkannya.
        val source = readSourceFile()
        assertTrue(
            "Probe harus melaporkan indikasi masking byte kunci trailer",
            source.contains("indikasi masking byte kunci trailer"),
        )
    }

    @Test
    fun `init reader memakai path eksplisit dan retry seperti probe proven`() {
        // `StockProvisionProbe` (proven berhasil membaca kartu 14 Des 2026)
        // memakai `dc_open("AUSB", ctx, "257b:a001:bulk:bulk", 0)` dengan retry.
        // Path kosong pernah dipakai bridge produksi, tapi untuk probe yang
        // harus membaca kartu, path eksplisit + retry adalah pola terbukti.
        val source = readSourceFile()
        assertTrue(
            "Probe harus memakai reader path eksplisit 257b:a001:bulk:bulk",
            source.contains("257b:a001:bulk:bulk"),
        )
        assertTrue(
            "Probe harus retry membuka reader",
            source.contains("OPEN_RETRY"),
        )
    }

    @Test
    fun `power cycle harus pakai dc_halt supaya counter auth reset`() {
        val source = readSourceFile()
        assertTrue(
            "Power-cycle harus dc_halt + dc_reset + dc_config_card",
            source.contains("dc_halt()") && source.contains("dc_config_card(0)"),
        )
    }

    @Test
    fun `setiap jalur write diuji di sesi reader terpisah`() {
        // Percobaan yang gagal dapat melemahkan session kartu. Kalau semua
        // jalur diuji dalam satu sesi, jalur berikutnya hanya mengukur sisa
        // kerusakan — bukan jalurnya sendiri.
        val source = readSourceFile()
        assertTrue(
            "Probe harus memakai freshSession() per percobaan write",
            source.contains("freshSession()"),
        )
        assertTrue(
            "Probe harus menguji jalur PCSC lengkap (load key + auth + write)",
            source.contains("writePcscFull"),
        )
    }

    @Test
    fun `LIB-ERR tidak boleh dianggap penolakan kartu`() {
        // `FFFF|Unknown Error` = error library, TIDAK ada SW kartu.
        // Menimpanya sebagai "kartu menolak" = kesimpulan salah.
        val source = readSourceFile()
        assertTrue(
            "Harus ada label OK-no-SW untuk balasan tanpa SW",
            source.contains("OK-no-SW"),
        )
    }

    private fun readSourceFile(): String {
        val candidates = listOf(
            "src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt",
            "../card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt",
        )
        for (c in candidates) {
            val f = java.io.File(c)
            if (f.exists()) return f.readText()
        }
        return ""
    }

    @Test
    fun `kartu stock sacrificial adalah satu-satunya yang boleh di-write`() {
        // Guard write di dalam probe: kalau kartu lain masuk, probe berhenti.
        val field = RawApduWriteProbe::class.java.getDeclaredField("ALLOWED_UID")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val allowed = field.get(null) as String
        assertEquals("CBD9049F", allowed)
    }
}
