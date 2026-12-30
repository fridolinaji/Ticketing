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

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ CHIP NFC ON-BOARD NXP (Gate asli Decard P18Q) — 30 Des 2026
    //
    // Dari log driver `libdc_mobile_mate.so` di Gate asli:
    //   0471:A112:control:control:32:32   (PN512)
    //   0471:A12A:control:control:32:32  (PN5180)
    //   0471:A133:control:control:32:32  (PN7160)
    //   0471:7002:interrupt:control:64:64 (PN7002)
    //
    // TANPA ini reader on-board TIDAK PERNAH terdeteksi:
    //  · USB class-nya `control` (0x00), bukan smart-card (0x0B)
    //  · productName "PN512"/"NXP..." → tidak mengandung smart card/mifare/pcsc
    //  · isKnownDecardReader hanya 257B:A001
    // ⇒ requestPermission tak pernah dipanggil ⇒ openTransport null
    //   ⇒ KARTU TIDAK PERNAH TERBACA.
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `chip nfc on-board nxp dikenali walau nama produk kosong dan class control`() {
        listOf(0xA112, 0xA12A, 0xA133, 0x7002).forEach { pid ->
            assertTrue(
                "NXP 0471:${"%04x".format(pid)} harus dikenali",
                CardReaderHeuristics.isKnownNxpOnboardReader(0x0471, pid),
            )
            assertTrue(
                "NXP 0471:${"%04x".format(pid)} harus jadi kandidat reader",
                CardReaderHeuristics.looksLikeSmartCardReader(
                    vendorId = 0x0471,
                    productId = pid,
                    productName = "",
                    manufacturerName = "",
                    deviceClass = 0x00,
                ),
            )
        }
    }

    @Test
    fun `npx vendor lain bukan reader on-board tidak dianggap reader`() {
        assertFalse(CardReaderHeuristics.isKnownNxpOnboardReader(0x0471, 0x1234))
        assertFalse(CardReaderHeuristics.isKnownNxpOnboardReader(0x04E8, 0xA112))
        assertFalse(
            CardReaderHeuristics.looksLikeSmartCardReader(
                vendorId = 0x0471,
                productId = 0x1234,
                productName = "",
                manufacturerName = "",
                deviceClass = 0x00,
            ),
        )
    }
}
