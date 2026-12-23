package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 4 — [GateCardCoordinator] dengan `openBarrier` **suspending**.
 *
 * Kenapa test ini ada:
 *  · `openBarrier` berubah dari `() -> Boolean` (blocking) menjadi
 *    **`suspend () -> Boolean`** ⇒ I/O palang tidak lagi memblokir thread UI
 *    (anti-ANR).
 *  · Aturan **A/B/C** sudah dikunci `GateCardCoordinatorServerTest`; file ini
 *    fokus pada **kontrak suspending** + konsekuensinya:
 *    · palang lambat tidak menggagalkan alur (deduct tetap COMMIT),
 *    · palang lambat tapi gagal ⇒ tetap rollback ke server,
 *    · palang sukses ⇒ rollback **TIDAK** dipanggil.
 */
class GateCardCoordinatorBarrierTest {

    private class FakeGateCardApi : GateCardApi {
        var deductCalls = 0
        var rollbackCalls = 0

        private val data = GateCardData(
            cardId = 1,
            cardUid = "AABBCCDDEEFF",
            kodeGate = 1,
            balanceBefore = 100_000,
            balanceAfter = 50_000,
            fee = 50_000,
            mayOpenBarrier = true,
        )

        override suspend fun cardInquiry(body: GateCardInquiryRequest) = ApiEnvelope(data = data)

        override suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData> {
            deductCalls++
            return ApiEnvelope(data = data)
        }

        override suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData> {
            rollbackCalls++
            return ApiEnvelope(data = data)
        }
    }

    private class FakeUidReader : UidReader {
        override fun detectUid(timeoutMs: Int): String = "AABBCCDDEEFF"
    }

    private fun coordinator(
        api: FakeGateCardApi = FakeGateCardApi(),
        openBarrier: suspend () -> Boolean,
    ) = GateCardCoordinator(
        uidReader = FakeUidReader(),
        gateApi = api,
        openBarrier = openBarrier,
        deviceReady = { true },
    )

    @Test
    fun `palang lambat tidak menggagalkan alur tap`() = runBlocking {
        val api = FakeGateCardApi()
        val koordinator = coordinator(api) {
            delay(300)
            true
        }

        val hasil = koordinator.processTap()

        assertEquals("deduct harus tetap jalan", 1, api.deductCalls)
        assertTrue("tap harus sukses", hasil.state is CardGateState.Deducted)
        assertEquals("rollback tidak boleh jalan", 0, api.rollbackCalls)
    }

    @Test
    fun `palang lambat lalu gagal memicu rollback ke server`() = runBlocking {
        val api = FakeGateCardApi()
        val koordinator = coordinator(api) {
            delay(200)
            false
        }

        val hasil = koordinator.processTap()

        assertEquals("rollback harus dipanggil", 1, api.rollbackCalls)
        assertTrue("hasil harus RolledBack", hasil.state is CardGateState.RolledBack)
    }

    @Test
    fun `palang sukses tidak memicu rollback`() = runBlocking {
        val api = FakeGateCardApi()
        val koordinator = coordinator(api) { true }

        koordinator.processTap()

        assertEquals(1, api.deductCalls)
        assertEquals("rollback TIDAK boleh dipanggil", 0, api.rollbackCalls)
    }
}
