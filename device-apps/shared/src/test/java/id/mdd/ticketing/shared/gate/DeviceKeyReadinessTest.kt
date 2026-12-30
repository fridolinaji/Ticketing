package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.device.DeviceSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST PENAGA KUNCI PERANGKAT (fail-closed).
 *
 * Sesi B (2 Des 2026): `DeviceKeyInstaller` sebelumnya **tidak pernah
 * dipanggil siapa pun** ⇒ gerbang/loket bisa beroperasi tanpa bukti
 * kunci yang benar. `DeviceKeyReadiness` menjadikannya satu state yang
 * dibaca UI dan dipakai sebagai gerbang fail-closed.
 *
 * Yang diuji:
 * 1. Status `VERIFIED` **HANYA** kalau parity device↔server terbukti.
 * 2. Tanpa shared key / ceremony gagal / parity gagal ⇒ `FAILED`.
 * 3. Kegagalan tidak pernah melempar exception (device harus tetap bisa
 *    menampilkan pesan ke operator).
 */
class DeviceKeyReadinessTest {

    /** Shared key UJI (bukan produksi) — hex dari "0123456789AB0123456789AB". */
    private val testSharedKeyHex = "303132333435363738394142303132333435363738394142"

    /** Golden vector sintetis (aman — bukan material kunci produksi). */
    private val goldenDebugResponse =
        "898635AB1D155050D805E867B5B506E62594A7F52E76F54D321B94E1E626A18DE6EBCB17C7267794"

    private val settings = DeviceSettings(
        baseUrl = "http://127.0.0.1:8137/",
        tid = "TID-01",
        mid = "MID-01",
        deviceToken = "TOKEN-DEV",
        sn = "TN03201E40006",
        sharedKeyHex = testSharedKeyHex,
    )

    private class FakeGateApi(
        private val data: KeyCeremonyData,
        private val code: Int = 200,
    ) : GateApi {
        var calls = 0

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> {
            calls++
            return ApiEnvelope(
                data = data,
                response = ApiResponse(code = code, message = if (code == 200) "OK" else "GAGAL"),
            )
        }

        override suspend fun inquiry(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun redeem(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun exit(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun sync(body: GateSyncRequest) = throw UnsupportedOperationException()
        override suspend fun transaction(body: GateTransactionRequest) =
            throw UnsupportedOperationException()
        // ⭐ Endpoint audit palang (P3.4) — tidak dipakai test ini,
        //   tapi wajib diimplementasikan supaya interface lengkap.
        override suspend fun barrierEvent(
            body: id.mdd.ticketing.shared.gate.GateBarrierEventRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateBarrierEventData> =
            throw UnsupportedOperationException()
        override suspend fun diagnostics(
            body: id.mdd.ticketing.shared.gate.GateDiagnosticsRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateDiagnosticsData> =
            throw UnsupportedOperationException()
    }

    private fun okData(debugResponse: String) = KeyCeremonyData(
        createdAt = "2026-12-02 10:00:19",
        debugResponse = debugResponse,
        expiredAt = "2026-12-03 10:00:19",
        imei = "000000000000000",
        state = "SUCCESS",
    )

    /** Pencatat parity (meniru `MddNativeEngine.verifyRuntimeKeyParity`). */
    private class ParityRecorder {
        var parityCalls = 0
        var parityResult = true

        fun verify(key: ByteArray): Boolean {
            parityCalls++
            return parityResult
        }
    }

    private fun readiness(
        api: GateApi,
        parity: ParityRecorder = ParityRecorder(),
    ) = DeviceKeyReadiness(
        DeviceKeyInstaller(
            ceremony = DeviceKeyCeremony(KeyCeremonyClient(api)),
            installer = { true },
            parityVerifier = parity::verify,
        ),
    )

    // ── happy path ─────────────────────────────────────────────────────

    @Test
    fun `ceremony sukses dan parity cocok - status VERIFIED`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val parity = ParityRecorder()
        val gate = readiness(api, parity)

        val state = gate.verify(settings)

        assertEquals(KeyReadinessStatus.VERIFIED, state.status)
        assertTrue("parity harus terverifikasi", state.isParityVerified)
        assertTrue("isVerified harus true", gate.isVerified)
        assertEquals("ceremony harus dipanggil 1x", 1, api.calls)
        assertEquals("parity harus dicek 1x", 1, parity.parityCalls)
    }

    @Test
    fun `state flow menyimpan status terbaru dan bisa diamati`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val gate = readiness(api)

        assertEquals(
            "sebelum dicek harus UNKNOWN",
            KeyReadinessStatus.UNKNOWN,
            gate.state.value.status,
        )

        gate.verify(settings)

        assertEquals(
            "setelah dicek harus VERIFIED",
            KeyReadinessStatus.VERIFIED,
            gate.state.value.status,
        )
    }

    // ── fail-closed ────────────────────────────────────────────────────

    @Test
    fun `parity tidak cocok - status FAILED dan pesan menyebut parity`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val parity = ParityRecorder().apply { parityResult = false }
        val gate = readiness(api, parity)

        val state = gate.verify(settings)

        assertEquals(KeyReadinessStatus.FAILED, state.status)
        assertFalse("tidak boleh terverifikasi", state.isParityVerified)
        assertFalse("isVerified harus false", gate.isVerified)
        assertTrue("pesan harus menyebut parity", state.message.contains("Parity"))
    }

    @Test
    fun `shared key belum terpasang - status FAILED tanpa memanggil server`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val gate = readiness(api)

        val state = gate.verify(settings.copy(sharedKeyHex = ""))

        assertEquals(KeyReadinessStatus.FAILED, state.status)
        assertEquals("server TIDAK boleh dipanggil", 0, api.calls)
        assertTrue(
            "pesan harus menyebut provisioning",
            state.message.contains("provisioning"),
        )
    }

    @Test
    fun `server menolak ceremony - status FAILED`() = runTest {
        val api = FakeGateApi(okData(""), code = 500)
        val gate = readiness(api)

        val state = gate.verify(settings)

        assertEquals(KeyReadinessStatus.FAILED, state.status)
        assertFalse(gate.isVerified)
    }

    @Test
    fun `reset mengembalikan status ke UNKNOWN`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val gate = readiness(api)

        gate.verify(settings)
        assertEquals(KeyReadinessStatus.VERIFIED, gate.state.value.status)

        val afterReset = gate.reset()

        assertEquals(KeyReadinessStatus.UNKNOWN, afterReset.status)
        assertFalse(gate.isVerified)
    }

    /**
     * ⭐⭐⭐ Kegagalan TIDAK boleh melempar exception.
     *
     * Device harus tetap bisa menampilkan pesan ke operator kalau server
     * mati atau payload rusak — crash hanya membuat situasi lebih sulit didiagnosis.
     */
    @Test
    fun `installer melempar exception - status FAILED, tidak exception`() = runTest {
        val gate = DeviceKeyReadiness(
            DeviceKeyInstaller(
                ceremony = DeviceKeyCeremony(KeyCeremonyClient(FakeGateApi(okData(goldenDebugResponse)))),
                installer = { true },
                parityVerifier = { throw IllegalStateException("native tidak termuat") },
            ),
        )

        val state = gate.verify(settings)

        assertEquals(KeyReadinessStatus.FAILED, state.status)
        assertFalse(gate.isVerified)
        assertTrue("pesan harus menjelaskan", state.message.isNotBlank())
    }
}
