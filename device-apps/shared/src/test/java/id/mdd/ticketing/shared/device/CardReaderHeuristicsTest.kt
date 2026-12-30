package id.mdd.ticketing.shared.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — HEURISTIK DETEKSI PEMBACA KARTU USB.
 *
 * 28 Des 2026: Gate device punya **reader built-in** (bukan reader DECARD
 * eksternal `257B:A001` seperti di tablet Loket) ⇒ heuristik wajib bisa
 * mengenali kandidat reader internal supaya tidak selalu "tidak ditemukan".
 */
class CardReaderHeuristicsTest {

    @Test
    fun `reader decard proven dikenali persis`() {
        assertTrue(CardReaderHeuristics.isKnownDecardReader(0x257B, 0xA001))
        assertFalse(CardReaderHeuristics.isKnownDecardReader(0x257B, 0xA002))
        assertFalse(CardReaderHeuristics.isKnownDecardReader(0x05C6, 0x9039))
    }

    @Test
    fun `smart card reader dari vendor lain tetap dikenali sebagai kandidat`() {
        assertTrue(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x076B,
                productId = 0x0001,
                productName = "Smart Card Reader",
                manufacturerName = "OMRON",
            ),
        )
    }

    @Test
    fun `nama device Quartet atau PCSC reader dikenali`() {
        assertTrue(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x0BDA,
                productId = 0x0165,
                productName = "PC/SC Smart Card Reader",
                manufacturerName = "Realtek",
            ),
        )
        assertTrue(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x1234,
                productId = 0x5678,
                productName = "MIFARE Reader",
                manufacturerName = "ACR122",
            ),
        )
    }

    @Test
    fun `perangkat biasa tidak dianggap reader kartu`() {
        assertFalse(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x05C6,
                productId = 0x9039,
                productName = "ADB Interface",
                manufacturerName = "Google",
            ),
        )
        assertFalse(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x2EF4,
                productId = 0x4944,
                productName = "USB 2.0 Web Camera",
                manufacturerName = "Alcor Micro, Corp.",
            ),
        )
    }

    @Test
    fun `reader decard proven otomatis dianggap kandidat walau nama produk kosong`() {
        assertTrue(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x257B,
                productId = 0xA001,
                productName = "",
                manufacturerName = "",
            ),
        )
    }

    /**
     * ⭐⭐⭐ 30 Des 2026 — reader built-in Gate sering **tanpa nama produk**
     * (Android sering-reported NULL) ⇒ deteksi berbasis nama gagal ⇒ reader
     * yang ADA tetap dilaporkan "tidak ada".
     *
     * ⇒ USB class **Smart Card (0x0B)** wajib jadi sinyal.
     */
    @Test
    fun `reader dengan usb class smart card dikenali walau tanpa nama`() {
        assertTrue(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x1A2B,
                productId = 0x3C4D,
                productName = "",
                manufacturerName = "",
                deviceClass = CardReaderHeuristics.USB_CLASS_SMART_CARD,
            ),
        )
    }

    @Test
    fun `usb class biasa bukan smart card tetap bukan kandidat reader`() {
        assertFalse(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x05C6,
                productId = 0x9039,
                productName = "",
                manufacturerName = "",
                deviceClass = 0xFF,
            ),
        )
    }
}
