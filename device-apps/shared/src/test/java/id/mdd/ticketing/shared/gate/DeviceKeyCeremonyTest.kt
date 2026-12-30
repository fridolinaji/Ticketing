package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST KEY CEREMONY DI DEVICE — master key otoritatif harus sampai ke device.
 *
 * ⭐⭐⭐ GAP YANG DIUJI (P0-2):
 * `KeyCeremonyClient` ada tapi **tidak pernah dipakai app mana pun** —
 * hasil grep `device-apps --include=*.kt` hanya menemukan file itu sendiri
 * & test-nya. Artinya perangkat tidak pernah menjalankan key ceremony ⇒
 * master key otoritatif (di server sebagai `KeyMaterial`) tidak pernah
 * sampai ke device.
 *
 * ⭐⭐⭐ GOLDEN VECTOR — DIHASILKAN BACKEND, BUKAN TEBAKAN
 * ```
 * shared key (uji)  = 0123456789AB0123456789AB   (24 byte ASCII)
 * iv                = SHA-256(key || "ticketing-debug-iv-v1")[0..8]
 *                    = 6EF4066A994A686D
 * payload           = 40 byte  = runtime key (24) || extra (16)
 *                    = "TEST-RUNTIME-KEY-012345" || "TESTEXTRA12345678"
 * debug_response    = 898635AB1D155050D805E867B5B506E62594A7F52E76F54D321B94E1E626A18DE6EBCB17C7267794
 * ```
 *
 * ⭐ Payload **SINTETIS** — BUKAN material key produksi. Master key asli
 * tidak pernah boleh masuk ke file test (hard rule: no secrets in code).
 *
 * ⭐⭐⭐ Bukti round-trip di server (1 Des 2026, `php artisan tinker`):
 * ```
 * runtimeKeyEqMaterialKey = YA
 * extraEqMaterialData     = YA
 * ```
 * ⇒ server = **satu-satunya sumber kebenaran** master key.
 */
class DeviceKeyCeremonyTest {

    /** Shared key UJI (bukan produksi) — hex dari "0123456789AB0123456789AB". */
    private val testSharedKeyHex = "303132333435363738394142303132333435363738394142"

    /** Golden vector dari backend. */
    private val goldenDebugResponse =
        "898635AB1D155050D805E867B5B506E62594A7F52E76F54D321B94E1E626A18DE6EBCB17C7267794"

    /** Runtime key sintetis hasil dekripsi (24 byte). */
    private val goldenRuntimeKeyHex = "52554E54494D454B45595445535430313233343536373839"

    /** Data tambahan sintetis (16 byte). */
    private val goldenExtraHex = "45585452414B45595445535431323334"

    /** GateApi palsu yang mengembalikan envelope yang diminta. */
    private class FakeGateApi(
        private val data: KeyCeremonyData,
        private val code: Int = 200,
        private val message: String = "OK",
    ) : GateApi {
        var calls = 0
        var lastRequest: KeyCeremonyRequest? = null

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> {
            calls++
            lastRequest = body
            return ApiEnvelope(
                data = data,
                response = ApiResponse(code = code, message = message),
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

    private fun ceremony(api: GateApi) = DeviceKeyCeremony(KeyCeremonyClient(api))

    private fun okData(debugResponse: String) = KeyCeremonyData(
        createdAt = "2026-12-02 10:00:19",
        debugResponse = debugResponse,
        expiredAt = "2026-12-03 10:00:19",
        imei = "000000000000000",
        state = "SUCCESS",
    )

    // ── happy path ───────────────────────────────────────────────────────────

    @Test
    fun `key ceremony sukses mengembalikan runtime key 24 byte`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        val outcome = ceremony(api).perform(
            debugToken = "TOKEN",
            sn = "TN03201E40006",
            sharedKeyHex = testSharedKeyHex,
        )

        assertTrue("harus sukses: ${outcome.errorMessage}", outcome.isSuccess)
        assertEquals(24, outcome.runtimeKey.size)
        assertEquals(16, outcome.extra.size)
    }

    @Test
    fun `runtime key sama dengan golden vector backend`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        val outcome = ceremony(api).perform(
            debugToken = "TOKEN",
            sn = "TN03201E40006",
            sharedKeyHex = testSharedKeyHex,
        )

        assertEquals(
            "runtime key harus identik dengan yang server kirim",
            goldenRuntimeKeyHex,
            Hex.encode(outcome.runtimeKey),
        )
    }

    @Test
    fun `data tambahan sama dengan golden vector backend`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        val outcome = ceremony(api).perform(
            debugToken = "TOKEN",
            sn = "TN03201E40006",
            sharedKeyHex = testSharedKeyHex,
        )

        assertEquals(goldenExtraHex, Hex.encode(outcome.extra))
    }

    @Test
    fun `request membawa debug token dan sn device`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        ceremony(api).perform(
            debugToken = "TOKEN-ABC",
            sn = "SN-XYZ",
            sharedKeyHex = testSharedKeyHex,
        )

        assertEquals(1, api.calls)
        assertEquals("TOKEN-ABC", api.lastRequest?.debugToken)
        assertEquals("SN-XYZ", api.lastRequest?.sn)
        assertEquals(1, api.lastRequest?.enableMddCard)
    }

    @Test
    fun `tanggal kedaluwarsa diteruskan dari server`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = testSharedKeyHex,
        )

        assertEquals("2026-12-03 10:00:19", outcome.expiredAt)
    }

    // ── fail-closed ──────────────────────────────────────────────────────────

    @Test
    fun `shared key salah panjang ditolak tanpa memanggil server`() = runTest {
        val api = FakeGateApi(okData(""))

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = "ABC",
        )

        assertFalse(outcome.isSuccess)
        assertEquals("server tidak boleh dipanggil", 0, api.calls)
    }

    @Test
    fun `server menolak - hasil gagal tanpa exception`() = runTest {
        val api = FakeGateApi(data = okData(""), code = 401, message = "Unauthorized")

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = testSharedKeyHex,
        )

        assertFalse("harus gagal", outcome.isSuccess)
        assertTrue(
            "pesan harus menyebut Unauthorized: ${outcome.errorMessage}",
            outcome.errorMessage.contains("Unauthorized"),
        )
        assertEquals(0, outcome.runtimeKey.size)
    }

    @Test
    fun `state PENDING dari server dianggap gagal`() = runTest {
        val api = FakeGateApi(
            data = KeyCeremonyData(debugResponse = "", state = "PENDING", expiredAt = ""),
        )

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = testSharedKeyHex,
        )

        assertFalse("PENDING bukan sukses", outcome.isSuccess)
        assertTrue("pesan harus menyebut state", outcome.errorMessage.contains("PENDING"))
    }

    @Test
    fun `debug_response tidak bisa didekripsi - gagal tanpa exception`() = runTest {
        val api = FakeGateApi(okData("AABBCCDD"))

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = testSharedKeyHex,
        )

        assertFalse(outcome.isSuccess)
        assertTrue(
            "pesan harus menyebut dekripsi",
            outcome.errorMessage.contains("dekripsi", ignoreCase = true),
        )
        assertEquals("tidak boleh ada runtime key", 0, outcome.runtimeKey.size)
    }

    @Test
    fun `shared key salah - dekripsi gagal, tidak ada key yang bocor`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))

        // Shared key 48 hex yang SALAH (beda dari golden vector).
        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = "ffffffffffffffffffffffffffffffffffffffffffffffff",
        )

        assertFalse(outcome.isSuccess)
        assertEquals("tidak boleh ada runtime key", 0, outcome.runtimeKey.size)
    }

    @Test
    fun `kegagalan jaringan tidak melempar exception`() = runTest {
        val api = object : GateApi {
            override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> =
                throw java.io.IOException("koneksi gagal")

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

        val outcome = ceremony(api).perform(
            debugToken = "T",
            sn = "S",
            sharedKeyHex = testSharedKeyHex,
        )

        assertFalse(outcome.isSuccess)
        assertTrue(
            "pesan harus menyebut server",
            outcome.errorMessage.contains("server", ignoreCase = true),
        )
    }
}
