package id.mdd.ticketing.gate

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST — Kontrak **rantai transport** di sisi Gate (28 Des 2026, Aji).
 *
 * Gate harus **tidak mengasumsikan** satu jenis reader:
 *  1. Factory menyusun `CompositeCardReader` (bukan satu reader tetap).
 *  2. Kandidat ke-2 = NFC built-in (modul `:card-reader-nfc` harus jadi
 *     dependensi Gate).
 *  3. Modul `:card-reader-nfc` benar-benar jadi dependensi Gate.
 */
class GateDynamicReaderContractTest {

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
    fun `factory menyusun composite reader`() {
        val src = source("../bridge/src/main/java/id/mdd/ticketing/bridge/card/CardServiceFactory.kt")
        assertTrue(src.contains("CompositeCardReader"))
        assertTrue(src.contains("MddCardReader(engine)"))
    }

    @Test
    fun `kandidat nfc diteruskan ke factory`() {
        val src = source("src/main/java/id/mdd/ticketing/gate/MainActivity.kt")
        assertTrue(src.contains("nfcReader = nfcReader"))
        assertTrue(src.contains("NfcReaderFactory"))
        assertTrue(src.contains("isReaderModeSupported"))
    }

    @Test
    fun `modul nfc adalah dependensi gate`() {
        val gradle = source("build.gradle.kts")
        assertTrue(gradle.contains(":card-reader-nfc"))
    }
}
