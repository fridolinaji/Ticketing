package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardException.Companion.readerBusy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * ⭐⭐⭐ TEST KODE ERROR LAPISAN READER (31 Des 2026).
 *
 * ⭐⭐⭐ BUG YANG DIPERBAIKI:
 * `GateCardCoordinator.processTap()` menangkap **semua** exception baca kartu
 * dengan `catch (e: Exception)` lalu memetakan SEMUA-nya ke
 * `TicketingCode.ERROR_INVALID_CARD` (= **5**, "kartu tidak valid").
 *
 * ⇒ Operator melihat "kode 5 / kartu tidak valid" padahal penyebab sebenarnya
 *   "reader belum siap" (65485), "timeout" (65486), "reader busy" (65487),
 *   atau "kartu tidak ditemukan" (65488) — semuanya sudah punya kode sendiri
 *   di [CardException].
 *
 * ⭐ Bukti lapangan (31 Des 2026, Gate P18Q `192.168.2.156`, APK v0.4.1):
 *   layar: `Gagal (kode 5)` + "Reader tidak tersedia di perangkat ini —
 *   yang sudah dicek: DECARD_USB: tidak tersedia."
 *   padahal reader board `/dev/dc_spi32765.0` **TERBUKA** (`g_handle = 80`).
 */
class GateCardCoordinatorReaderErrorCodeTest {

    // ── Fake API (tidak boleh dipanggil pada jalur error baca) ───────
    private class FailIfCalledGateCardApi : GateCardApi {
        var called = false

        override suspend fun cardInquiry(body: GateCardInquiryRequest) = run {
            called = true
            ApiEnvelope(data = data())
        }

        override suspend fun cardDeduct(body: GateCardDeductRequest) = run {
            called = true
            ApiEnvelope(data = data())
        }

        override suspend fun cardRollback(body: GateCardRollbackRequest) = run {
            called = true
            ApiEnvelope(data = data())
        }

        private fun data() = GateCardData(
            cardId = 1,
            cardUid = "AABBCCDDEEFF",
            kodeGate = 1,
            balanceBefore = 100_000,
            balanceAfter = 50_000,
            fee = 50_000,
            mayOpenBarrier = true,
        )
    }

    // ── Fake reader yang melempar exception tertentu ──────────────────
    private class ThrowingUidReader(private val error: Throwable) : UidReader {
        override fun detectUid(timeoutMs: Int): String = throw error
    }

    private fun coordinator(reader: UidReader, api: GateCardApi = FailIfCalledGateCardApi()) =
        GateCardCoordinator(
            uidReader = reader,
            gateApi = api,
            openBarrier = { true },
            deviceReady = { true },
            terminalCode = "GATE-01",
            deviceSn = "SN-TEST-001",
        )

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ KODE HARUS IKUT NAIK — bukan 5 lagi
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `reader belum siap menghasilkan kode 65485 bukan 5`() = runBlocking {
        val outcome = coordinator(
            ThrowingUidReader(CardException.readerNotReady("Reader tidak tersedia")),
        ).processTap()

        val state = outcome.state
        assertEquals(
            "kode error lapisan reader harus ikut naik, bukan 5",
            TicketingCode.ERROR_READER_NOT_READY,
            (state as CardGateState.Error).code,
        )
    }

    @Test
    fun `timeout baca kartu menghasilkan kode 65486 bukan 5`() = runBlocking {
        val outcome = coordinator(
            ThrowingUidReader(CardException.readTimeout()),
        ).processTap()

        val state = outcome.state
        assertEquals(
            TicketingCode.ERROR_READER_TIMEOUT,
            (state as CardGateState.Error).code,
        )
    }

    @Test
    fun `reader busy menghasilkan kode 65487 bukan 5`() = runBlocking {
        val outcome = coordinator(
            ThrowingUidReader(CardException.readerBusy()),
        ).processTap()

        val state = outcome.state
        assertEquals(
            TicketingCode.ERROR_READER_BUSY,
            (state as CardGateState.Error).code,
        )
    }

    @Test
    fun `kartu tidak ditemukan menghasilkan kode 65488 bukan 5`() = runBlocking {
        val outcome = coordinator(
            ThrowingUidReader(CardException.notFound()),
        ).processTap()

        val state = outcome.state
        assertEquals(
            TicketingCode.ERROR_CARD_NOT_FOUND,
            (state as CardGateState.Error).code,
        )
    }

    @Test
    fun `exception tak dikenal menghasilkan kode unknown bukan 5`() = runBlocking {
        val outcome = coordinator(
            ThrowingUidReader(IllegalStateException("boom")),
        ).processTap()

        val state = outcome.state
        val code = (state as CardGateState.Error).code
        assertEquals(TicketingCode.ERROR_UNKNOWN, code)
        assertNotEquals(
            "kode 5 = 'kartu tidak valid' ⇒ menyesatkan untuk exception tak dikenal",
            TicketingCode.ERROR_INVALID_CARD,
            code,
        )
    }

    @Test
    fun `pesan error asli reader tidak dihapus saat dipetakan ke kode`() = runBlocking {
        val pesan = "Reader tidak tersedia di perangkat ini — yang sudah dicek: DECARD_USB: tidak tersedia."
        val outcome = coordinator(
            ThrowingUidReader(CardException.readerNotReady(pesan)),
        ).processTap()

        val state = outcome.state
        assertEquals(
            pesan,
            (state as CardGateState.Error).message,
        )
    }

    @Test
    fun `kegagalan baca kartu tidak pernah memanggil server`() = runBlocking {
        val api = FailIfCalledGateCardApi()
        coordinator(ThrowingUidReader(CardException.readerNotReady()), api).processTap()

        assertEquals("server tidak boleh dipanggil saat UID gagal dibaca", false, api.called)
    }
}
