package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST — Kontrak **reader dinamis** (28 Des 2026, Aji).
 *
 * "Kenapa gak reader-nya fleksibel? jangan hardcoded, tapi dinamis sesuai
 * device yang dipakai."
 *
 * ⭐ Yang dikunci di sini:
 *  1. **Tidak boleh ada** opening reader dengan VID:PID hardcode `257b:a001`.
 *  2. `dc_open` **wajib** memakai VID:PID device yang **terdeteksi**.
 *  3. Kandidat reader dicari lewat heuristik, bukan satu ID tetap.
 *  4. Reader DECARD yang sudah proven **tetap jadi prioritas pertama**
 *     (nol regresi untuk perangkat yang sudah terbukti bekerja).
 *
 * Fungsi ini mencegah regresi: aplikasi kembali mengasumsikan satu model
 * reader ⇒ di perangkat Gate klien (reader built-in) Reading Always Failed.
 */
class DynamicReaderContractTest {

    private fun source(relativePath: String): String {
        var dir: File? = File(".").absoluteFile
        repeat(7) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate.readText()
            dir = dir?.parentFile
        }
        throw AssertionError("sumber tidak ditemukan: $relativePath")
    }

    private fun engineSource(): String =
        source("src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt")

    private fun providerSource(): String =
        source("src/main/java/id/mdd/ticketing/cardreadervendor/UsbReaderProvider.kt")

    /** ⭐ Buang komentar ⇒ guardrail memeriksa **kode**, bukan dokumentasi. */
    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("//.*"), " ")

    @Test
    fun `tidak ada lagi open reader dengan vid pid hardcode`() {
        val code = stripComments(engineSource())
        assertFalse(
            "masih ada dc_open dengan VID:PID hardcode 257b:a001",
            code.contains("\"257b:a001") || code.contains("\"257B:A001"),
        )
    }

    @Test
    fun `dc open memakai vid pid device yang terdeteksi`() {
        val src = engineSource()
        assertTrue(src.contains("device.vendorId"))
        assertTrue(src.contains("device.productId"))
        assertTrue(
            "format VID:PID dari device terdeteksi harus dipakai",
            src.contains("format(device.vendorId)") || src.contains("%04x\".format(device.vendorId)"),
        )
    }

    @Test
    fun `kandidat reader dicari lewat heuristics`() {
        val src = providerSource()
        assertTrue(src.contains("findCandidateReader"))
        assertTrue(src.contains("CardReaderHeuristics"))
        assertTrue(src.contains("looksLikeSmartCardReader"))
    }

    @Test
    fun `reader decard yang proven tetap jadi prioritas pertama`() {
        val src = providerSource()
        val idxKnown = src.indexOf("UsbHostTransport.READER_VENDOR_ID")
        val idxHeuristik = src.indexOf("looksLikeSmartCardReader")
        assertTrue("kandidat known-good harus tetap ada", idxKnown > 0)
        assertTrue("heuristik harus jadi cadangan", idxHeuristik > 0)
        assertTrue(
            "kandidat known-good harus dicek lebih dulu",
            idxKnown < idxHeuristik,
        )
    }

    @Test
    fun `engine bisa melaporkan ketersediaan dan deskripsi reader`() {
        val src = engineSource()
        assertTrue(src.contains("override fun isReaderAvailable"))
        assertTrue(src.contains("override fun readerDescription"))
    }
}
