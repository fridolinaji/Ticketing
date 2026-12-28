package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST — Kontrak wiring policy deteksi di engine native.
 *
 * Engine memakai JNI sehingga tidak bisa diuji di JVM ⇒ wiring-nya dikunci lewat
 * sumber. Fungsi ini mencegah regresi: engine kembali ke "satu percobaan
 * tanpa deadline" (bug lapangan 28 Des 2026).
 */
class CardDetectWiringContractTest {

    /** Cari file sumber relatif, baik dari folder modul maupun dari root project. */
    private fun source(relativePath: String): String {
        var dir: File? = File(".").absoluteFile
        repeat(7) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate.readText()
            dir = dir?.parentFile
        }
        throw AssertionError("sumber tidak ditemukan: $relativePath")
    }

    @Test
    fun `engine memakai CardDetectLoop dan CardDetectGuard`() {
        val src = source("src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt")
        assertTrue(src.contains("CardDetectLoop"))
        assertTrue(src.contains("CardDetectGuard"))
        assertTrue(src.contains("detectGuard.runOnce"))
        assertTrue(src.contains("detectLoop.run"))
    }

    @Test
    fun `kegagalan reader dipetakan ke exception bertipe`() {
        val src = source("src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt")
        assertTrue(src.contains("CardException.readTimeout()"))
        assertTrue(src.contains("CardException.readerBusy()"))
        assertTrue(src.contains("CardException.readerNotReady"))
    }

    @Test
    fun `tidak ada lagi percobaan tunggal tanpa retry`() {
        val src = source("src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt")
        // fungsi lama (satu percobaan) harus hilang
        assertTrue(
            "readCardLocked versi lama masih ada — retry belum dipasang",
            !src.contains("private fun readCardLocked"),
        )
        assertTrue(src.contains("private fun nativeDetectAttempt"))
    }
}
