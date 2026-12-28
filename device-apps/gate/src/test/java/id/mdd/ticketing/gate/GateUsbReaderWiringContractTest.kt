package id.mdd.ticketing.gate

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST — Kontrak wiring reader di Gate.
 *
 * BUG FIELD 28 Des 2026: `UsbReaderProvider.install()` hanya dipanggil di
 * app LOKET ⇒ Gate tidak pernah mendaftarkan konteks USB reader ⇒
 * `dc_open` tidak jalan ⇒ Gate selalu "Kartu tidak ditemukan" walau reader
 * terpasang. Gate juga membuat instance engine native sendiri, padahal
 * dokumentasi mewajibkan instance SHARED (satu stack native per proses).
 *
 * `MainActivity` butuh Android ⇒ wiring-nya dikunci lewat sumber.
 */
class GateUsbReaderWiringContractTest {

    private fun mainActivitySource(): String {
        var dir: File? = File(".").absoluteFile
        repeat(7) {
            val candidate = File(dir, "src/main/java/id/mdd/ticketing/gate/MainActivity.kt")
            if (candidate.exists()) return candidate.readText()
            dir = dir?.parentFile
        }
        throw AssertionError("MainActivity Gate tidak ditemukan")
    }

    @Test
    fun `Gate mendaftarkan konteks USB reader`() {
        val src = mainActivitySource()
        assertTrue(
            "Gate harus memanggil UsbReaderProvider.install()",
            src.contains("UsbReaderProvider.install(applicationContext)"),
        )
    }

    @Test
    fun `Gate meminta izin USB reader saat start`() {
        val src = mainActivitySource()
        assertTrue(
            "Gate harus meminta izin USB reader",
            src.contains("UsbReaderProvider.requestPermission(applicationContext)"),
        )
    }

    @Test
    fun `Gate memakai engine native SHARED bukan instance baru`() {
        val src = mainActivitySource()
        assertTrue(
            "Gate harus memakai MddNativeEngine.shared(ctx)",
            src.contains("MddNativeEngine.shared(ctx)"),
        )
        assertTrue(
            "Gate tidak boleh membuat instance engine sendiri",
            !src.contains("MddNativeEngine(ctx.applicationContext)"),
        )
    }
}
