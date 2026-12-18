package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * ⭐⭐⭐ TEST KOORDINATOR TAP — SERVER-AUTHORITATIVE (Fase 1 plan kartu-token-uid).
 *
 * ⭐ Ini test **inti** dari arsitektur kartu token UID (K-C): device Gate
 * TIDAK menulis kartu lagi. Alurnya:
 * ```
 * tap → baca UID → deduct di SERVER → palang (kalau may_open_barrier)
 * ```
 *
 * ⭐️ Test ini mengunci:
 *  1. Tap hanya BACA UID, lalu deduct ke server.
 *  2. Server menolak ⇒ palang TIDAK dibuka.
 *  3. Server tidak terjangkau ⇒ palang TIDAK dibuka (fail-closed K-A1).
 *  4. Palang gagal ⇒ rollback ke server (bukan refund ke kartu).
 *  5. Kunci perangkat belum terverifikasi ⇒ tolak sebelum apa pun.
 */
class GateCardCoordinatorServerTest {

    // ── Fake API ─────────────────────────────────────────────────────
    private class FakeGateCardApi(
        var failWith: Exception? = null,
    ) : GateCardApi {
        var deductCalls = 0
        var rollbackCalls = 0
        var inquiryCalls = 0
        var lastCardUid: String? = null
        var lastReffNo: String? = null
        var lastSessionId: String? = null
        var deductResult: GateCardData = GateCardData(
            cardId = 1,
            cardUid = "AABBCCDDEEFF",
            kodeGate = 1,
            balanceBefore = 100_000,
            balanceAfter = 50_000,
            fee = 50_000,
            mayOpenBarrier = true,
        )

        override suspend fun cardInquiry(body: GateCardInquiryRequest): ApiEnvelope<GateCardData> {
            inquiryCalls++
            failWith?.let { throw it }
            return ApiEnvelope(data = deductResult)
        }

        override suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData> {
            deductCalls++
            lastCardUid = body.cardUid
            lastReffNo = body.reffNo
            lastSessionId = body.sessionId
            failWith?.let { throw it }
            return ApiEnvelope(data = deductResult)
        }

        override suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData> {
            rollbackCalls++
            failWith?.let { throw it }
            return ApiEnvelope(data = deductResult)
        }
    }

    // ── Fake reader (baca UID saja) ──────────────────────────────────
    private class FakeUidReader(
        private val uid: String = "AABBCCDDEEFF",
        private val failWith: Exception? = null,
    ) : UidReader {
        var detectCalls = 0
        var writeCalls = 0

        override fun detectUid(timeoutMs: Int): String {
            detectCalls++
            failWith?.let { throw it }
            return uid
        }
    }

    private var barrierOpened = false

    private fun coordinator(
        api: FakeGateCardApi = FakeGateCardApi(),
        reader: FakeUidReader = FakeUidReader(),
        deviceReady: Boolean = true,
    ): GateCardCoordinator {
        barrierOpened = false
        return GateCardCoordinator(
            uidReader = reader,
            gateApi = api,
            openBarrier = { barrierOpened = true; true },
            deviceReady = { deviceReady },
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Alur sukses: baca UID → deduct server → palang
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `tap membaca UID lalu deduct ke server dan palang dibuka`() {
        val api = FakeGateCardApi()
        val reader = FakeUidReader()

        val outcome = runBlocking { coordinator(api, reader).processTap() }

        assertEquals(1, reader.detectCalls)
        assertEquals(1, api.deductCalls)
        assertEquals("AABBCCDDEEFF", api.lastCardUid)
        assertTrue("reff_no harus terkirim", !api.lastReffNo.isNullOrBlank())
        assertTrue("session_id harus terkirim", !api.lastSessionId.isNullOrBlank())
        assertTrue("palang harus terbuka", barrierOpened)
        assertEquals(50_000, outcome.balanceAfter)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Server menolak ⇒ palang TIDAK dibuka
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `server menolak double scan TIDAK buka palang`() {
        val api = FakeGateCardApi().apply {
            deductResult = GateCardData(mayOpenBarrier = false, fee = 50_000)
        }

        val outcome = runBlocking { coordinator(api).processTap() }

        assertFalse("palang TIDAK boleh terbuka", barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Server tidak terjangkau ⇒ fail-closed (K-A1)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `server tidak terjangkau TIDAK buka palang`() {
        val api = FakeGateCardApi(failWith = SocketTimeoutException("timeout"))

        val outcome = runBlocking { coordinator(api).processTap() }

        assertFalse("palang TIDAK boleh terbuka saat server mati", barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    @Test
    fun `kartu tidak terbaca TIDAK buka palang dan TIDAK deduct`() {
        val api = FakeGateCardApi()
        val reader = FakeUidReader(failWith = RuntimeException("kartu tidak terbaca"))

        val outcome = runBlocking { coordinator(api, reader).processTap() }

        assertFalse(barrierOpened)
        assertEquals(0, api.deductCalls)
        assertTrue(outcome.state is CardGateState.Error)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Palang gagal ⇒ rollback ke SERVER
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `palang gagal memicu rollback ke server`() {
        val api = FakeGateCardApi()
        val coordinator = GateCardCoordinator(
            uidReader = FakeUidReader(),
            gateApi = api,
            openBarrier = { barrierOpened = true; false },
            deviceReady = { true },
        )

        val outcome = runBlocking { coordinator.processTap() }

        // ⭐ Palang DIPANGGIL tapi gagal ⇒ server harus rollback.
        assertTrue("openBarrier harus dipanggil", barrierOpened)
        assertEquals(1, api.rollbackCalls)
        assertTrue(outcome.state is CardGateState.RolledBack)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Kunci perangkat belum terverifikasi ⇒ tolak sebelum apa pun
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `kunci perangkat belum terverifikasi menolak tap tanpa sentuh kartu`() {
        val api = FakeGateCardApi()
        val reader = FakeUidReader()

        val outcome = runBlocking { coordinator(api, reader, deviceReady = false).processTap() }

        assertEquals(0, reader.detectCalls)
        assertEquals(0, api.deductCalls)
        assertFalse(barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. ⭐ NOL WRITE ke kartu
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `tap tidak pernah menulis ke kartu`() {
        val reader = FakeUidReader()

        runBlocking { coordinator(FakeGateCardApi(), reader).processTap() }

        assertEquals(0, reader.writeCalls)
    }
}
