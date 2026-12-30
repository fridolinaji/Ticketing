package id.mdd.ticketing.gate.ui

import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.gate.GateCode
import id.mdd.ticketing.shared.gate.GateSyncData
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.KeyCeremonyData
import id.mdd.ticketing.shared.gate.KeyCeremonyRequest
import id.mdd.ticketing.shared.gate.TicketData
import id.mdd.ticketing.shared.gate.TicketRequest
import id.mdd.ticketing.shared.gate.GateTransactionRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * ⭐⭐⭐ TEST SYNC HARGA GATE DI VIEWMODEL.
 *
 * Tanpa sync ini, `GateFeeCache.fee` = 0 forever ⇒ gerbang menolak
 * semua tap (fail-closed fee-0). Test ini memastikan harga benar-benar
 * masuk ke device saat aplikasi dibuka.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GateViewModelFeeTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        kotlinx.coroutines.Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        kotlinx.coroutines.Dispatchers.resetMain()
    }

    /**
     * ⭐ Fake [GateApi] yang hanya menjawab `sync`.
     *
     * Endpoint lain tidak dipakai test ini — tetap diimplementasikan
     * supaya interface-nya lengkap.
     */
    private class FakeGateApi(
        private val syncData: GateSyncData?,
        private val syncCode: Int = GateCode.OK,
    ) : GateApi {
        val syncCalls = AtomicInteger(0)
        var lastRequest: GateSyncRequest? = null

        override suspend fun sync(body: GateSyncRequest): ApiEnvelope<GateSyncData> {
            syncCalls.incrementAndGet()
            lastRequest = body
            return ApiEnvelope(
                data = syncData,
                response = ApiResponse(
                    code = syncCode,
                    message = if (syncCode == GateCode.OK) "OK" else "gagal",
                ),
            )
        }

        override suspend fun inquiry(body: TicketRequest): ApiEnvelope<TicketData> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))

        override suspend fun redeem(body: TicketRequest): ApiEnvelope<TicketData> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))

        override suspend fun exit(body: TicketRequest): ApiEnvelope<TicketData> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))

        override suspend fun transaction(body: GateTransactionRequest): ApiEnvelope<Map<String, String>> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))

        // ⭐ Endpoint audit palang (P3.4) — tidak dipakai test ini, tapi
        //   wajib diimplementasikan supaya interface lengkap.
        override suspend fun barrierEvent(
            body: id.mdd.ticketing.shared.gate.GateBarrierEventRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateBarrierEventData> =
            ApiEnvelope(data = null, response = ApiResponse(code = 0, message = "OK"))
        override suspend fun diagnostics(
            body: id.mdd.ticketing.shared.gate.GateDiagnosticsRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateDiagnosticsData> =
            throw UnsupportedOperationException()
    }

    private fun viewModel(
        api: GateApi,
        saved: MutableList<Int> = mutableListOf(),
    ): GateViewModel = GateViewModel(
        repository = GateRepository(api),
        terminal = "GATE01",
        feeSaver = { saved += it },
    )

    /**
     * ⭐ Harga dari server **harus** masuk ke cache device.
     */
    @Test
    fun `sync sukses - harga disimpan ke cache device`() = runTest(dispatcher) {
        val api = FakeGateApi(
            syncData = GateSyncData(terminal = "GATE01", productPrice = 25_000),
        )
        val saved = mutableListOf<Int>()
        val vm = viewModel(api, saved)

        vm.refreshMasterFee()
        advanceUntilIdle()

        assertEquals("harga harus tersimpan", listOf(25_000), saved)
        assertEquals("endpoint sync harus dipanggil", 1, api.syncCalls.get())
    }

    /**
     * ⭐ Harga 0 = "belum diketahui" ⇒ **TIDAK** boleh menimpa cache.
     *
     * Kalau 0 tersimpan, gerbang menganggap harga gratis-atau-tak-diketahui
     * dan menolak semua tap dengan pesan yang menyesatkan.
     */
    @Test
    fun `sync harga nol - cache TIDAK ditimpa`() = runTest(dispatcher) {
        val api = FakeGateApi(
            syncData = GateSyncData(terminal = "GATE01", productPrice = 0),
        )
        val saved = mutableListOf<Int>()
        val vm = viewModel(api, saved)

        vm.refreshMasterFee()
        advanceUntilIdle()

        assertTrue("harga 0 tidak boleh disimpan", saved.isEmpty())
        assertEquals("endpoint sync tetap dipanggil", 1, api.syncCalls.get())
    }

    /**
     * ⭐ Server error ⇒ harga lama **dipertahankan** (tidak ditimpa 0).
     */
    @Test
    fun `sync gagal - cache tidak berubah`() = runTest(dispatcher) {
        val api = FakeGateApi(
            syncData = null,
            syncCode = GateCode.GENERAL_ERROR,
        )
        val saved = mutableListOf<Int>()
        val vm = viewModel(api, saved)

        vm.refreshMasterFee()
        advanceUntilIdle()

        assertTrue("harga tidak boleh berubah saat server gagal", saved.isEmpty())
    }

    /**
     * ⭐ Terminal yang dikirim harus terminal device yang dipakai.
     */
    @Test
    fun `sync memakai terminal device`() = runTest(dispatcher) {
        val api = FakeGateApi(
            syncData = GateSyncData(terminal = "GATE01", productPrice = 25_000),
        )
        val vm = viewModel(api)

        vm.refreshMasterFee()
        advanceUntilIdle()

        assertEquals("endpoint sync harus dipanggil", 1, api.syncCalls.get())
        assertEquals(
            "terminal yang dikirim harus terminal device",
            "GATE01",
            api.lastRequest?.terminal,
        )
    }
}
