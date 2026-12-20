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
import kotlinx.coroutines.Dispatchers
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

/**
 * ⭐⭐⭐ REGRESI — validasi kartu WAJIB membawa identitas perangkat.
 *
 * ⭐⭐⭐ Bukti (19 Des 2026, tablet T2mini asli):
 * operator tap kartu → reader membaca UID `DBA7FD9F` dengan sukses, tapi
 * server menjawab **HTTP 401 Unauthorized**:
 *
 * ```
 * okhttp.OkHttpClient: --> POST http://192.168.1.24:8010/api/v1/card-validation (49-byte body)
 * okhttp.OkHttpClient: <-- 401 Unauthorized http://192.168.1.24:8010/api/v1/card-validation
 * ```
 * UI: `GAGAL` / `Kode 65535` / `Tidak bisa menghubungi server: HTTP 401 Unauthorized`.
 *
 * ⭐⭐⭐ AKAR MASALAH — BUKAN jaringan, BUKAN reader:
 * `POST /api/v1/card-validation` dilindungi middleware `vendor.device`
 * (`AuthenticateVendorDevice`) yang mewajibkan:
 *   1. `tid` — kode terminal, terminal terdaftar + aktif;
 *   2. `username` — login vendor (jejak audit).
 *
 * Tapi `ValidationRequest` (DTO wire) **hanya punya** `bin`, `card_number`,
 * `card_uid` ⇒ kedua field itu tidak pernah terkirim ⇒ middleware menolak
 * ⇒ 401 ⇒ kasir tidak bisa validate kartu sama sekali.
 *
 * ⭐ Bukti server (probe middleware, 19 Des 2026):
 * ```
 * payload={"card_number":"DBA7FD9F"}                                          -> HTTP 401
 * payload={"card_number":"DBA7FD9F","tid":"pos-...-0051"}                     -> HTTP 401
 * payload={"card_number":"DBA7FD9F","tid":"pos-...-0051","username":"kasir01"} -> HTTP 200
 * ```
 *
 * ⭐ `TopupInquiryRequest` (top-up) **sudah** membawa `tid` + `username` ⇒
 * pola yang benar sudah ada di DTO yang sama. Test ini mengunci agar
 * `ValidationRequest` tidak lagi tertinggal.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketCardValidationAuthTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** ⭐ Fake API yang MENANGKAP body request validasi. */
    private class CapturingPrepaidApi : PrepaidApi {
        var validateCalls = 0
        var lastBody: ValidationRequest? = null

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> {
            validateCalls++
            lastBody = body
            return ApiEnvelope(
                data = ValidationCardData(
                    cardNumber = body.cardNumber,
                    cardUid = body.cardUid,
                    cardBalance = "75000",
                    cardDepositAmount = "0",
                    isBlock = false,
                    isSuspect = false,
                    isExists = true,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> =
            ApiEnvelope(
                data = DataTopupAmountList(listOf(50000, 100000)),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupInquiry(body: TopupInquiryRequest): ApiEnvelope<DataTopupInquiry> =
            throw UnsupportedOperationException()

        override suspend fun topupConfirm(body: TopupConfirmRequest): ApiEnvelope<DataTopupConfirm> =
            throw UnsupportedOperationException()

        override suspend fun deduct(body: DeductPrepaidRequest): ApiEnvelope<DataDeductPrepaid> =
            throw UnsupportedOperationException()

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
     * ⭐⭐⭐ INI test yang menangkap bug 19 Des 2026.
     *
     * Tanpa `tid` + `username` ⇒ middleware `vendor.device` menolak dengan
     * HTTP 401 ⇒ kartu tidak pernah bisa divalidasi.
     */
    @Test
    fun `request validasi kartu membawa tid terminal`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api),
            mid = "ECOPARK",
            tid = "pos-taman-kyai-langgeng-1-0051",
            username = "kasir01",
        )

        vm.onCardTyped("DBA7FD9F")
        advanceUntilIdle()

        assertEquals("harus tepat 1 request validasi", 1, api.validateCalls)
        assertEquals(
            "tid harus terkirim — middleware vendor.device mewajibkannya (bug 401, 19 Des 2026)",
            "pos-taman-kyai-langgeng-1-0051",
            api.lastBody?.tid,
        )
    }

    /**
     * ⭐⭐⭐ `username` juga wajib — tanpa ini middleware menolak (401).
     */
    @Test
    fun `request validasi kartu membawa username operator`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api),
            mid = "ECOPARK",
            tid = "pos-taman-kyai-langgeng-1-0051",
            username = "kasir01",
        )

        vm.onCardTyped("DBA7FD9F")
        advanceUntilIdle()

        assertEquals(
            "username harus terkirim — middleware vendor.device mewajibkannya (bug 401, 19 Des 2026)",
            "kasir01",
            api.lastBody?.username,
        )
    }

    /**
     * ⭐⭐⭐ KARTU DITAP (bukan diketik) → UID harus ikut terkirim.
     *
     * Arsitektur kartu token UID: identitas kartu = UID hex. Server mencari
     * kartu by `card_number` **ATAU** `card_uid` ⇒ UID wajib dikirim supaya
     * kartu yang UID-nya saja yang terdaftar tetap ditemukan.
     */
    @Test
    fun `tap kartu mengirim card_uid hasil baca reader`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api),
            mid = "ECOPARK",
            tid = "pos-taman-kyai-langgeng-1-0051",
            username = "kasir01",
        )

        vm.onCardRead("DBA7FD9F", "DBA7FD9F")
        advanceUntilIdle()

        assertEquals(
            "card_uid hasil baca reader harus terkirim",
            "DBA7FD9F",
            api.lastBody?.cardUid,
        )
        assertEquals(
            "card_number harus terkirim",
            "DBA7FD9F",
            api.lastBody?.cardNumber,
        )
    }

    /**
     * ⭐⭐⭐ `mid` TIDAK boleh dikirim di validasi.
     *
     * Kalau `mid` ikut payload, middleware akan membandingkan dengan merchant
     * terminal; kalau beda ⇒ `merchant_mismatch` (401). Dan kalau middleware
     * tidak ada, `mid` payload = celah cross-tenant. Jadi: biarkan server
     * yang menentukan merchant dari mapping terminal.
     */
    @Test
    fun `request validasi tidak mengirim mid atau bid`() = runTest(dispatcher) {
        val api = CapturingPrepaidApi()
        val vm = LoketViewModel(
            LoketRepository(api),
            mid = "ECOPARK",
            tid = "pos-taman-kyai-langgeng-1-0051",
            username = "kasir01",
        )

        vm.onCardTyped("DBA7FD9F")
        advanceUntilIdle()

        val body = api.lastBody
        assertTrue("mid tidak boleh ada di payload validasi", "mid" !in body.toString())
        assertTrue("bid tidak boleh ada di payload validasi", "bid" !in body.toString())
    }
}
