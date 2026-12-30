package id.mdd.ticketing.bridge.card

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST KOMPOSISI KANDIDAT READER (31 Des 2026).
 *
 * ⭐⭐⭐ BUG YANG DIPERBAIKI — *variable shadowing* di
 * [CardServiceFactory.createWithMdd]:
 *
 * ```kotlin
 * fun createWithMdd(..., nfcReader: ProbeableCardReader? = null, ...) {
 *     val nfcReader: ProbeableCardReader? = null   // ⭐ MENYEMBUNYIKAN parameter!
 *     val reader = CompositeCardReader(buildList {
 *         add(MddCardReader(engine))
 *         nfcReader?.let { add(it) }                 // ⭐ selalu null ⇒ tak pernah ditambah
 *     })
 * ```
 *
 * ⇒ Parameter `nfcReader` **selalu diabaikan** ⇒ rantai transport hanya
 *   punya 1 kandidat ⇒ pada Gate P18Q (reader on-board SPI, tanpa USB)
 *   kandidat `DECARD_USB` dilewati ⇒ "Reader tidak tersedia" ⇒ kode 5.
 *
 * ⭐ Test ini menjaga agar shadowing tidak muncul lagi.
 */
class CardServiceFactoryCandidateSourceTest {

    private fun deviceAppsRoot(): File {
        val candidates = listOf(File("../"), File("../../"), File("."))
        return candidates.firstOrNull { File(it, "shared/src/main/java").isDirectory }
            ?: error("Tidak menemukan root device-apps dari ${File(".").absolutePath}")
    }

    private fun factorySource(): String {
        val file = File(
            deviceAppsRoot(),
            "bridge/src/main/java/id/mdd/ticketing/bridge/card/CardServiceFactory.kt",
        )
        assertTrue("berkas factory tidak ditemukan: ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    @Test
    fun `parameter nfcReader tidak boleh disembunyikan variabel lokal`() {
        val src = factorySource()
        assertFalse(
            "BUG: `val nfcReader` lokal menyembunyikan parameter fungsi ⇒ " +
                "kandidat NFC tidak pernah masuk rantai transport",
            src.contains("val nfcReader: ProbeableCardReader? = null"),
        )
    }

    @Test
    fun `kandidat nfcReader tetap ditambahkan ke rantai transport`() {
        val src = factorySource()
        assertTrue(
            "kandidat nfcReader harus masuk CompositeCardReader",
            src.contains("nfcReader?.let { add(it) }"),
        )
    }

    @Test
    fun `MddCardReader tetap jadi kandidat pertama`() {
        val src = factorySource()
        assertTrue(
            "MddCardReader harus tetap jadi kandidat pertama (perilaku lama, proven)",
            src.contains("add(MddCardReader(engine))"),
        )
    }
}
