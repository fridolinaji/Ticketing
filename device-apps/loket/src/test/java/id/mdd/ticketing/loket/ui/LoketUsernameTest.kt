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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⭐ REGRESI — `username` operator TIDAK boleh lagi hardcode "cashier".
 *
 * Design doc 22 Des 2026 (D5): `username` adalah **jejak audit**.
 * `LoketViewModel.kt:40` masih `= "cashier"` ⇒ semua top-up/deduct tercatat
 * sebagai "cashier" — tidak bisa ditelusuri ke orang.
 *
 * Test ini mengunci dua hal:
 *  1. payload WAJIB memakai username yang supplied (bukan default).
 *  2. username kosong TIDAK PERNAH dikirim ke server (fail-closed di client)
 *     — middleware `vendor.device` akan menolak 401, lebih baik tak terkirim.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketUsernameTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        // ⭐ ViewModel memakai Dispatchers.Main ⇒ harus di-set di unit test.
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `payload deduct memakai username yang supplied bukan cashier`() = runTest(dispatcher) {
        val api = CapturingApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(2)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-U1")
        advanceUntilIdle()

        assertEquals(
            "username harus dari operator, bukan hardcode 'cashier' (D5)",
            "kasir01",
            api.deductBody?.username,
        )
    }

    @Test
    fun `username kosong tidak pernah dikirim ke server`() = runTest(dispatcher) {
        val api = CapturingApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(2)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-U2")
        advanceUntilIdle()

        assertEquals(
            "username kosong harus ditolak di client (fail-closed) — "
                + "middleware vendor.device akan menolak 401, lebih baik tak terkirim",
            null,
            api.deductBody?.username,
        )
    }

    @Test
    fun `username kosong menghasilkan state error yang terbaca`() = runTest(dispatcher) {
        val api = CapturingApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(2)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-U3")
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "state harus Error saat username kosong (bukan diam-diam sukses)",
            state is id.mdd.ticketing.loket.domain.LoketState.Error,
        )
        assertTrue(
            "pesan error harus menyebut nama operator",
            (state as id.mdd.ticketing.loket.domain.LoketState.Error).message
                .contains("operator", ignoreCase = true),
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Mock API yang MENANGKAP payload
    // ═══════════════════════════════════════════════════════════════════

    private class CapturingApi : PrepaidApi {
        var deductBody: DeductPrepaidRequest? = null

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> =
            ApiEnvelope(
                data = ValidationCardData(isExists = true, isSuspect = false),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> =
            ApiEnvelope(
                data = DataTopupAmountList(listOf(50000)),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupInquiry(body: TopupInquiryRequest): ApiEnvelope<DataTopupInquiry> =
            ApiEnvelope(
                data = DataTopupInquiry(
                    approvalCode = "APPROVAL-1",
                    cardNumber = body.cardNumber,
                    prevBalance = "0",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupConfirm(body: TopupConfirmRequest): ApiEnvelope<DataTopupConfirm> =
            ApiEnvelope(
                data = DataTopupConfirm(
                    cardNumber = body.cardNumber,
                    lastBalance = "50000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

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

    private class FakeGateApi(private val kodeGate: Int) : GateApi {
        override suspend fun sync(body: GateSyncRequest): ApiEnvelope<GateSyncData> =
            ApiEnvelope(
                data = GateSyncData(terminal = body.terminal, kodeGate = kodeGate),
                response = ApiResponse(code = 200, message = "OK"),
            )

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
}
