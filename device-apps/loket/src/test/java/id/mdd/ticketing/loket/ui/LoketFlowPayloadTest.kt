package id.mdd.ticketing.loket.ui

import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.api.DataBlockList
import id.mdd.ticketing.shared.api.DataDeductPrepaid
import id.mdd.ticketing.shared.api.DataRefundPrepaid
import id.mdd.ticketing.shared.api.DataTopupAmountList
import id.mdd.ticketing.shared.api.DataTopupConfirm
import id.mdd.ticketing.shared.api.DataTopupInquiry
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.PrepaidBlockListRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.RegisterCardData
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationCardData
import id.mdd.ticketing.shared.api.ValidationRequest
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.gate.GateSyncData
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.GateTransactionRequest
import id.mdd.ticketing.shared.gate.KeyCeremonyData
import id.mdd.ticketing.shared.gate.KeyCeremonyRequest
import id.mdd.ticketing.shared.gate.KeyReadinessGate
import id.mdd.ticketing.shared.gate.KeyReadinessState
import id.mdd.ticketing.shared.gate.KeyReadinessStatus
import id.mdd.ticketing.shared.gate.TicketData
import id.mdd.ticketing.shared.gate.TicketRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * ⭐⭐⭐ KONTRAK PAYLOAD FLOW LOKET (fix 22 Des 2026).
 *
 * ⭐⭐⭐ BUKTI KEGAGALAN (22 Des 2026, IIS log `u_ex261221.log`):
 * APK **sudah** bisa connect ke server lokal klien — 27 request
 * `okhttp/4.12.0`, 24× HTTP 200. TAPI flow **registrasi kartu / top-up /
 * deduct TIDAK PERNAH** sukses: di 27 request itu **nol** `card/register`,
 * `topup-confirm`, `deduct`.
 *
 * ⭐⭐⭐ AKAR CAUSE (proven, uji in-process kernel Laravel 22 Des 2026):
 * DTO `TopupConfirmRequest` & `DeductPrepaidRequest` **tidak punya field
 * `username`** ⇒ middleware `vendor.device` (`AuthenticateVendorDevice`)
 * menolak dengan **HTTP 401** "Perangkat tidak dikenali atau tidak aktif".
 * ⇒ top-up dan potong saldo **mustahil** berhasil dari APK.
 *
 * Bukti pembeda (server, in-process):
 * ```
 * topup-confirm TANPA username -> HTTP 401 code=1025
 * topup-confirm DENGAN username -> HTTP 200 code=0
 * deduct        TANPA username -> HTTP 401 code=1025
 * deduct        DENGAN username -> HTTP 200 code=0
 * ```
 *
 * ⭐ Test ini mengunci kontrak itu — kalau `username` hilang lagi dari DTO,
 * test ini gagal ⇒ bug 401 tidak bisa lolos diam-diam.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketFlowPayloadTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ REGRESI BUG-1 — `username` WAJIB di confirm & deduct
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `payload topup confirm membawa username operator`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(KODE_GATE)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.startTopup(50000, "REFF-1")
        advanceUntilIdle()

        vm.confirmTopup()
        advanceUntilIdle()

        assertEquals(
            "username WAJIB di topup-confirm — tanpa ini middleware vendor.device "
                + "menolak 401 ⇒ top-up mustahil sukses (fix 22 Des 2026)",
            "kasir01",
            api.confirmBody?.username,
        )
    }

    @Test
    fun `payload deduct membawa username operator`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(KODE_GATE)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-2")
        advanceUntilIdle()

        assertEquals(
            "username WAJIB di deduct — tanpa ini middleware vendor.device "
                + "menolak 401 ⇒ potong saldo mustahil sukses (fix 22 Des 2026)",
            "kasir01",
            api.deductBody?.username,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ REGRESI BUG-2 — `kode_gate` dikirim eksplisit, dari SERVER
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `payload topup inquiry membawa kode gate dari server`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(KODE_GATE)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.startTopup(50000, "REFF-3")
        advanceUntilIdle()

        assertEquals(
            "topup-inquiry harus membawa kode_gate milik terminal — server hanya "
                + "bisa auto-resolve kalau tepat 1 mapping; >1 ⇒ ditolak 1025 "
                + "(fix 22 Des 2026)",
            KODE_GATE,
            api.inquiryBody?.kodeGate,
        )
    }

    @Test
    fun `payload inquiry tetap membawa username operator`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(KODE_GATE)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.startTopup(50000, "REFF-4")
        advanceUntilIdle()

        assertEquals(
            "topup-inquiry harus membawa username (middleware vendor.device)",
            "kasir01",
            api.inquiryBody?.username,
        )
    }

    /**
     * ⭐⭐⭐ `kode_gate` TIDAK boleh hardcode — harus dari server.
     *
     * Kalau admin memetakan wahana lain ke terminal ini, nilainya berubah.
     * Hardcode ⇒ saldo masuk bucket yang salah ⇒ uang hilang.
     */
    @Test
    fun `kode gate diambil dari server bukan hardcode`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val gateApi = FakeGateApi(kodeGate = 7)
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = gateApi),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.startTopup(50000, "REFF-5")
        advanceUntilIdle()

        assertEquals(
            "kode_gate harus ikut nilai dari server (dolan/v1/gate/sync)",
            7,
            api.inquiryBody?.kodeGate,
        )
        assertEquals(
            "sync gate harus dipanggil dengan terminal ini",
            "LOKET1",
            gateApi.lastTerminal,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Mock API yang MENANGKAP payload
    // ═══════════════════════════════════════════════════════════════════

    private class CapturingPrepaidApi : PrepaidApi {

        var inquiryBody: TopupInquiryRequest? = null
        var confirmBody: TopupConfirmRequest? = null
        var deductBody: DeductPrepaidRequest? = null

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> =
            ApiEnvelope(
                data = ValidationCardData(
                    isExists = true,
                    isSuspect = false,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> =
            ApiEnvelope(
                data = DataTopupAmountList(listOf(50000, 100000)),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupInquiry(body: TopupInquiryRequest): ApiEnvelope<DataTopupInquiry> {
            inquiryBody = body
            return ApiEnvelope(
                data = DataTopupInquiry(
                    approvalCode = "APPROVAL-1",
                    cardNumber = body.cardNumber,
                    prevBalance = "0",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun topupConfirm(body: TopupConfirmRequest): ApiEnvelope<DataTopupConfirm> {
            confirmBody = body
            return ApiEnvelope(
                data = DataTopupConfirm(
                    cardNumber = body.cardNumber,
                    lastBalance = "50000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun deduct(body: DeductPrepaidRequest): ApiEnvelope<DataDeductPrepaid> {
            deductBody = body
            return ApiEnvelope(
                data = DataDeductPrepaid(
                    cardNumber = body.cardNumber,
                    lastBalance = "25000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun refund(body: RefundPrepaidRequest): ApiEnvelope<DataRefundPrepaid> =
            throw UnsupportedOperationException()

        override suspend fun blockList(body: PrepaidBlockListRequest): ApiEnvelope<DataBlockList> =
            throw UnsupportedOperationException()

        override suspend fun registerCard(body: RegisterCardRequest): ApiEnvelope<RegisterCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardInquiry(body: GateCardInquiryRequest): ApiEnvelope<GateCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData> =
            throw UnsupportedOperationException()
    }

    /**
     * ⭐ Fake `GateApi` — hanya `sync` yang dipakai (sumber `kode_gate`).
     */
    private class FakeGateApi(private val kodeGate: Int) : GateApi {
        var lastTerminal: String? = null

        override suspend fun sync(body: GateSyncRequest): ApiEnvelope<GateSyncData> {
            lastTerminal = body.terminal
            return ApiEnvelope(
                data = GateSyncData(
                    terminal = body.terminal,
                    kodeGate = kodeGate,
                ),
                response = ApiResponse(code = 200, message = "OK"),
            )
        }

        override suspend fun inquiry(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun redeem(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun exit(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> =
            throw UnsupportedOperationException()

        override suspend fun transaction(body: GateTransactionRequest): ApiEnvelope<Map<String, String>> =
            throw UnsupportedOperationException()

        // ⭐ Endpoint audit palang (P3.4) — tidak dipakai modul loket,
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

    /**
     * ⭐ Fake kesiapan kunci — selalu VERIFIED.
     *
     * Top-up/deduct di [LoketViewModel] fail-closed kalau kunci belum
     * terverifikasi (`ensureKeyReady`). Tanpa fake ini, request tidak pernah
     * terkirim dan test tidak bisa memeriksa payload-nya.
     */
    private class FakeKeyReadiness : KeyReadinessGate {
        private val _state = MutableStateFlow(
            KeyReadinessState(
                status = KeyReadinessStatus.VERIFIED,
                message = "Kunci perangkat terverifikasi (test)",
                isParityVerified = true,
            )
        )
        override val state: StateFlow<KeyReadinessState> = _state.asStateFlow()
        override val isVerified: Boolean get() = _state.value.isVerified
        override suspend fun verify(settings: DeviceSettings): KeyReadinessState = _state.value
    }

    private companion object {
        /** `kode_gate` milik LOKET1 di server klien (terverifikasi 22 Des 2026). */
        const val KODE_GATE = 2
    }
}
