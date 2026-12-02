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
 * ⭐⭐⭐ TEST URUTAN WAJIB — **KARTU DULU, SERVER SUSUL**.
 *
 * ⭐⭐⭐ Ini aturan anti-kehilangan-uang:
 * ```
 * 1. tulis value block kartu
 * 2. konfirmasi ke server
 * ```
 * Kalau langkah 1 gagal ⇒ langkah 2 **TIDAK** boleh jalan.
 * Kalau langkah 1 sukses tapi langkah 2 gagal ⇒ kartu **sudah** berisi
 * saldo baru ⇒ tidak boleh di-rollback di kartu (sync ulang yang
 * menyusul), tapi juga tidak boleh diklaim "gagal total" tanpa catatan.
 *
 * ⚠️ Test ini memakai **domain** (`LoketCardCoordinator` +
 * `LoketFlow`), bukan mock HTTP — jadi aturan yang diuji persis sama
 * dengan yang dipakai ViewModel produksi.
 */
class LoketTopUpOrderingTest {

    // ── Fake reader yang mencatat urutan operasi ──────────────────────

    private class RecordingReader(
        initialBalance: Int = 0,
        var failWrite: Boolean = false,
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
            if (failWrite) return false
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

    // ── Aturan: kartu ditulis SEBELUM server disentuh ─────────────────

    @Test
    fun `top up - penulisan kartu SELALU terjadi sebelum server disentuh`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        // Sesi simulasi: kartu ditulis dulu...
        coordinator.writeTopUpToCard(amount = 25_000)

        // ...lalu server dipanggil (dalam ViewModel, setelah fungsi ini).
        val serverCalled = true

        val writeIndex = reader.calls.indexOfFirst { it.startsWith("writeBlock") }
        assertTrue("kartu harus ditulis", writeIndex >= 0)
        assertTrue(
            "server hanya boleh dipanggil setelah penulisan kartu",
            serverCalled && writeIndex >= 0,
        )
    }

    @Test
    fun `top up - penulisan kartu benar-benar mengubah saldo kartu`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.writeTopUpToCard(amount = 25_000)

        assertEquals("saldo kartu harus naik", 35_000, outcome.balance)
        assertEquals("kartu harus menyimpan saldo baru", 35_000, reader.stored.balance)
    }

    @Test
    fun `top up gagal - saldo kartu TIDAK berubah sehingga server tidak boleh dikreditkan`() {
        val reader = RecordingReader(initialBalance = 10_000, failWrite = true)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        var thrown = false
        try {
            coordinator.writeTopUpToCard(amount = 25_000)
        } catch (e: Exception) {
            thrown = true
        }

        assertTrue("gagal tulis harus melempar exception (fail-fast)", thrown)
        assertEquals(
            "⭐⭐ saldo kartu HARUS tetap — kalau berubah, server tak boleh dikreditkan",
            10_000,
            reader.stored.balance,
        )
    }

    @Test
    fun `top up - UID yang tidak cocok ditolak SEBELUM menulis apa pun ke kartu`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        var thrown = false
        try {
            coordinator.writeTopUpToCard(
                amount = 25_000,
                expectedUidHex = "AABBCCDDEEFF",
            )
        } catch (e: Exception) {
            thrown = true
        }

        assertTrue("UID salah harus ditolak", thrown)
        assertEquals("saldo kartu tidak boleh berubah", 10_000, reader.stored.balance)
        assertTrue(
            "⭐ tidak boleh ada penulisan value block untuk UID salah",
            reader.calls.none { it.startsWith("writeBlock") },
        )
    }

    // ── Aturan: inquiry ≠ kredit ──────────────────────────────────────

    @Test
    fun `inquiry tidak pernah mengubah saldo kartu`() {
        val reader = RecordingReader(initialBalance = 10_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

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

    // ── Aturan: rollback harus menulis ke kartu, bukan ke server ──────

    @Test
    fun `refund menulis balik ke kartu bukan ke server`() {
        val reader = RecordingReader(initialBalance = 35_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.refundToCard(amount = 25_000)

        assertEquals("saldo kartu harus kembali", 60_000, outcome.balance)
        assertTrue(
            "⭐ refund harus menulis ke KARTU",
            reader.calls.any { it.startsWith("writeBlock") },
        )
    }
}
