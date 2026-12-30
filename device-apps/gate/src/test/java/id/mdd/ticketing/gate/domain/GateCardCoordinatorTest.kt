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
 * ⭐⭐⭐ TEST KOORDINATOR TAP — SERVER-AUTHORITATIVE.
 *
 * ⭐⚠️ File ini sebelumnya berisi test "potong di kartu" (arsitektur lama).
 * **Isi diganti** pada Fase 1 plan kartu-token-uid (K-C): kartu tidak lagi
 * ditulis, server yang otoritatif atas saldo.
 *
 * ⭐ Test server-authoritative yang lebih lengkap ada di
 * [GateCardCoordinatorServerTest]. File ini sengaja kept supaya riwayat
 * nama file tetap (tidak ada dua file menguji coordinator dengan kontrak
 * yang berbeda).
 */
class GateCardCoordinatorTest {

    // ── Fake API ─────────────────────────────────────────────────────
    private class FakeGateCardApi(
        var failWith: Exception? = null,
        var deductData: GateCardData = GateCardData(
            cardId = 1,
            cardUid = "AABBCCDDEEFF",
            kodeGate = 1,
            balanceBefore = 100_000,
            balanceAfter = 50_000,
            fee = 50_000,
            mayOpenBarrier = true,
        ),
    ) : GateCardApi {
        var deductCalls = 0
        var rollbackCalls = 0
        var inquiryCalls = 0
        var lastCardUid: String? = null
        var lastReffNo: String? = null
        var lastSessionId: String? = null
        var lastRollbackReffNo: String? = null
        // ⭐⭐⭐ 30 Des 2026 — tangkap identitas terminal untuk regresi.
        var lastTerminal: String? = null
        var lastSn: String? = null
        var lastRollbackTerminal: String? = null

        override suspend fun cardInquiry(body: GateCardInquiryRequest): ApiEnvelope<GateCardData> {
            inquiryCalls++
            failWith?.let { throw it }
            return ApiEnvelope(data = deductData)
        }

        override suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData> {
            deductCalls++
            lastCardUid = body.cardUid
            lastReffNo = body.reffNo
            lastSessionId = body.sessionId
            lastTerminal = body.terminal
            lastSn = body.sn
            failWith?.let { throw it }
            return ApiEnvelope(data = deductData)
        }

        override suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData> {
            rollbackCalls++
            lastRollbackReffNo = body.reffNo
            lastRollbackTerminal = body.terminal
            failWith?.let { throw it }
            return ApiEnvelope(data = deductData)
        }
    }

    // ── Fake reader (baca UID saja, tanpa write) ─────────────────────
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
        terminalCode: String = "GATE-01",
        deviceSn: String = "SN-TEST-001",
    ): GateCardCoordinator {
        barrierOpened = false
        return GateCardCoordinator(
            uidReader = reader,
            gateApi = api,
            openBarrier = {
                barrierOpened = true
                true
            },
            deviceReady = { deviceReady },
            terminalCode = terminalCode,
            deviceSn = deviceSn,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ IDENTITAS TERMINAL WAJIB pada request kartu (30 Des 2026)
    //
    // Backend `AuthenticateDevice::resolveTerminalCode()` membaca
    // `terminal` → `gate_id` → `terminal_code` → `tid`. Kalau semua kosong,
    // terminal code = null ⇒ `deviceTokenCandidates()` tak bisa menyempitkan
    // kredensial ⇒ server harus bcrypt-check SEMUA kredensial (±11 kandidat
    // ⇒ ±17 detik!) dan berisiko resolve ke device lain.
    // Endpoint QR (`ticket/inquiry`) sudah kirim `terminal` ⇒ cepat & tepat.
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `deduct mengirim terminal dan sn ke server`() {
        val api = FakeGateCardApi()

        runBlocking { coordinator(api).processTap() }

        assertEquals("GATE-01", api.lastTerminal)
        assertEquals("SN-TEST-001", api.lastSn)
    }

    @Test
    fun `rollback juga mengirim terminal - palang gagal bukan jalur tanpa identitas`() {
        val api = FakeGateCardApi()
        val coordinator = GateCardCoordinator(
            uidReader = FakeUidReader(),
            gateApi = api,
            openBarrier = { false },
            deviceReady = { true },
            terminalCode = "GATE-01",
            deviceSn = "SN-TEST-001",
        )

        runBlocking { coordinator.processTap() }

        assertEquals(1, api.rollbackCalls)
        assertEquals("GATE-01", api.lastRollbackTerminal)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Sukses
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `tap sukses - deduct server lalu palang dibuka`() {
        val api = FakeGateCardApi()

        val outcome = runBlocking { coordinator(api).processTap() }

        assertTrue("palang harus terbuka", barrierOpened)
        assertEquals(1, api.deductCalls)
        assertTrue(outcome.state is CardGateState.Deducted)
    }

    @Test
    fun `tap sukses - saldo server berkurang sesuai response`() {
        val outcome = runBlocking { coordinator().processTap() }

        assertEquals(100_000, outcome.balanceBefore)
        assertEquals(50_000, outcome.balanceAfter)
        assertEquals(50_000, outcome.fee)
    }

    @Test
    fun `tap sukses - reff_no dan session_id terkirim`() {
        val api = FakeGateCardApi()

        runBlocking { coordinator(api).processTap() }

        assertEquals("AABBCCDDEEFF", api.lastCardUid)
        assertTrue("reff_no harus ada", !api.lastReffNo.isNullOrBlank())
        assertTrue("session_id harus ada", !api.lastSessionId.isNullOrBlank())
    }

    // ═══════════════════════════════════════════════════════════════════
    // Penolakan
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `server menolak - palang TIDAK dipanggil`() {
        val api = FakeGateCardApi().apply {
            deductData = GateCardData(mayOpenBarrier = false, fee = 50_000)
        }

        val outcome = runBlocking { coordinator(api).processTap() }

        assertFalse("palang TIDAK boleh terbuka", barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    @Test
    fun `kartu tidak terbaca - error pada tahap READ dan TIDAK deduct`() {
        val api = FakeGateCardApi()
        val reader = FakeUidReader(failWith = RuntimeException("kartu tidak terbaca"))

        val outcome = runBlocking { coordinator(api, reader).processTap() }

        assertEquals(0, api.deductCalls)
        assertFalse(barrierOpened)
        val state = outcome.state
        assertTrue(state is CardGateState.Error)
        assertEquals(CardStage.READ, (state as CardGateState.Error).stage)
    }

    @Test
    fun `server tidak terjangkau - palang TIDAK dipanggil (fail-closed)`() {
        val api = FakeGateCardApi(failWith = SocketTimeoutException("timeout"))

        val outcome = runBlocking { coordinator(api).processTap() }

        assertFalse("palang TIDAK boleh terbuka saat server mati", barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Rollback (palang gagal ⇒ rollback ke SERVER)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `palang gagal - rollback ke server`() {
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
        assertEquals(api.lastReffNo, api.lastRollbackReffNo)
        assertTrue(outcome.state is CardGateState.RolledBack)
    }

    @Test
    fun `palang lempar exception - tetap rollback ke server`() {
        val api = FakeGateCardApi()
        val coordinator = GateCardCoordinator(
            uidReader = FakeUidReader(),
            gateApi = api,
            openBarrier = { throw RuntimeException("palang meledak") },
            deviceReady = { true },
        )

        val outcome = runBlocking { coordinator.processTap() }

        assertEquals(1, api.rollbackCalls)
        assertTrue(outcome.state is CardGateState.RolledBack)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Penjaga kunci perangkat (fail-closed)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `kunci perangkat belum terverifikasi - tap ditolak, kartu TIDAK disentuh`() {
        val api = FakeGateCardApi()
        val reader = FakeUidReader()

        val outcome = runBlocking { coordinator(api, reader, deviceReady = false).processTap() }

        assertEquals(0, reader.detectCalls)
        assertEquals(0, api.deductCalls)
        assertFalse(barrierOpened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    @Test
    fun `kunci terverifikasi - tap normal dan palang terbuka`() {
        val outcome = runBlocking { coordinator(deviceReady = true).processTap() }

        assertTrue(barrierOpened)
        assertTrue(outcome.state is CardGateState.Deducted)
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ NOL WRITE ke kartu
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `tap tidak pernah menulis ke kartu`() {
        val reader = FakeUidReader()

        runBlocking { coordinator(FakeGateCardApi(), reader).processTap() }

        assertEquals(0, reader.writeCalls)
    }
}
