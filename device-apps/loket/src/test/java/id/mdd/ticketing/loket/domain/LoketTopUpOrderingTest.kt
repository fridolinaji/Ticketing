package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.ValueBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST URUTAN WAJIB — **SERVER YANG OTORITATIF** (K-C).
 *
 * ⭐⭐⭐ Ini aturan anti-kehilangan-uang pada arsitektur kartu token UID:
 * ```
 * 1. inquiry ke server   → approval_code (saldo BELUM berubah)
 * 2. confirm ke server   → saldo berubah di SERVER
 * ```
 * **Kartu tidak pernah ditulis di antara langkah 1 dan 2** — dan juga
 * tidak setelahnya. Kartu hanya membawa UID.
 *
 * ⭐ Konsekuensi: tidak ada lagi "saldo kartu sudah naik tapi server
 * belum". Saldo ada di satu tempat saja ⇒ tidak bisa dobel, tidak bisa
 * hilang diam-diam.
 *
 * ⚠️ Test ini memakai **domain** (`LoketCardCoordinator` + `LoketFlow`),
 * bukan mock HTTP — aturan yang diuji persis sama dengan ViewModel
 * produksi.
 */
class LoketTopUpOrderingTest {

    // ── Fake reader yang mencatat urutan operasi ──────────────────────

    private class RecordingReader(
        initialBalance: Int = 0,
    ) : CardReader {
        val calls = mutableListOf<String>()

        var stored: ValueBlock = ValueBlock(balance = initialBalance, counter = 0)
            .signedWithCounter(0)

        override fun findCard(timeoutMs: Int): CardHandle? {
            calls += "findCard"
            return CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
            calls += "authenticate($sector)"
            return true
        }

        override fun readBlock(handle: CardHandle, block: Int): ByteArray {
            calls += "readBlock($block)"
            return stored.toRaw()
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "writeBlock($block)"
            stored = ValueBlock().parse(data)
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = true

        companion object {
            val UID = byteArrayOf(
                0x4B.toByte(), 0x05.toByte(), 0x02.toByte(), 0xB9.toByte(),
                0x11.toByte(), 0x22.toByte(), 0x33.toByte(),
            )
        }
    }

    private fun service(reader: RecordingReader) =
        CardService(reader = reader, keys = CardKeys())

    // ── Aturan: kartu TIDAK PERNAH ditulis ────────────────────────────

    @Test
    fun `registrasi - tidak ada penulisan value block sama sekali`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        coordinator.registerCard(cardNumber = "CARD-001")

        assertTrue(
            "⭐⭐ registrasi tidak boleh menulis value block",
            reader.calls.none { it.startsWith("writeBlock") },
        )
    }

    @Test
    fun `registrasi - tidak ada pembacaan value block yang jadi sumber saldo`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        coordinator.registerCard(cardNumber = "CARD-002")

        assertTrue(
            "⭐⭐ value block tidak lagi otoritatif — tidak perlu dibaca",
            reader.calls.none { it.startsWith("readBlock") },
        )
        assertEquals("saldo kartu fisik tidak berubah", 10_000, reader.stored.balance)
    }

    @Test
    fun `registrasi - hanya findCard yang dijalankan`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        coordinator.registerCard(cardNumber = "CARD-003")

        assertEquals(
            "⭐ hanya operasi baca UID",
            listOf("findCard"),
            reader.calls.toList(),
        )
    }

    // ── Aturan: inquiry ≠ kredit ──────────────────────────────────────

    @Test
    fun `inquiry tidak pernah mengubah saldo kartu`() {
        val reader = RecordingReader(initialBalance = 10_000)

        // Fase 1 = inquiry → di domain ini tidak ada operasi kartu sama sekali.
        val state = LoketFlow.onTopupInquiry(
            approvalCode = "APPROVAL-1",
            cardNumber = "CARD-001",
            amount = 25_000,
            prevBalance = 10_000,
            reffNo = "REFF-1",
        )

        assertTrue(
            "⭐ inquiry tidak boleh mengubah saldo kartu",
            reader.calls.none { it.startsWith("writeBlock") },
        )
        assertEquals("saldo kartu tetap", 10_000, reader.stored.balance)
        assertTrue(
            "⭐ inquiry tidak boleh dianggap sebagai saldo berubah",
            !LoketFlow.balanceChanged(state),
        )
    }

    @Test
    fun `hanya state fase 2 yang dianggap saldo sudah berubah`() {
        val awaiting = LoketFlow.onTopupInquiry(
            approvalCode = "APPROVAL-1",
            cardNumber = "CARD-001",
            amount = 25_000,
            prevBalance = 10_000,
            reffNo = "REFF-1",
        )
        assertTrue("fase 1 = saldo BELUM berubah", !LoketFlow.balanceChanged(awaiting))
        assertTrue("fase 1 = inquiry tidak kredit", !LoketFlow.inquiryCreditsBalance(awaiting))

        val confirmed = LoketFlow.onTopupConfirmed(
            cardNumber = "CARD-001",
            amount = 25_000,
            lastBalance = 35_000,
            reffNo = "REFF-1",
        )
        assertTrue("fase 2 = saldo SUDAH berubah", LoketFlow.balanceChanged(confirmed))
    }

    // ── Aturan: refund ke SERVER, bukan ke kartu ──────────────────────

    @Test
    fun `tidak ada refund ke kartu - saldo hanya di server`() {
        val reader = RecordingReader(initialBalance = 35_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        // ⭐ Tidak ada `refundToCard` — refund adalah urusan server.
        val methods = coordinator.javaClass.methods.map { it.name }.toSet()

        assertTrue(
            "⭐ refund ke kartu harus dihapus",
            !methods.contains("refundToCard"),
        )
        assertTrue(
            "⭐ writeTopUpToCard harus dihapus",
            !methods.contains("writeTopUpToCard"),
        )
        assertTrue(
            "⭐ restoreAfterFailedDeduct harus dihapus",
            !methods.contains("restoreAfterFailedDeduct"),
        )
        assertTrue(
            "⭐ tidak boleh ada penulisan value block",
            reader.calls.none { it.startsWith("writeBlock") },
        )
    }
}
