package id.mdd.ticketing.shared.api

import retrofit2.http.Body
import retrofit2.http.POST

/**
 * ⭐ Kontrak API prepaid/loket.
 *
 * Path PERSIS seperti yang dipanggil APK loket existing agar perangkat
 * transisi tetap kompatibel.
 *
 * ⚠️ Semua respons (sukses maupun error bisnis) = HTTP 200.
 *    Pemeriksa error bisnis lewat `envelope.response?.code`.
 */
interface PrepaidApi {

    @POST("api/v1/topup-amount-list")
    suspend fun topupAmountList(@Body body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList>

    /** Fase 1 — server mengembalikan `approval_code`; saldo BELUM berubah. */
    @POST("api/v1/topup-inquiry")
    suspend fun topupInquiry(@Body body: TopupInquiryRequest): ApiEnvelope<DataTopupInquiry>

    /** Fase 2 — baru di sini saldo dikreditkan. */
    @POST("api/v1/topup-confirm")
    suspend fun topupConfirm(@Body body: TopupConfirmRequest): ApiEnvelope<DataTopupConfirm>

    @POST("api/v1/deduct")
    suspend fun deduct(@Body body: DeductPrepaidRequest): ApiEnvelope<DataDeductPrepaid>

    @POST("api/v1/pos/refund")
    suspend fun refund(@Body body: RefundPrepaidRequest): ApiEnvelope<DataRefundPrepaid>

    @POST("api/v1/get-block-list")
    suspend fun blockList(@Body body: PrepaidBlockListRequest): ApiEnvelope<DataBlockList>

    @POST("api/v1/card-validation")
    suspend fun cardValidation(@Body body: ValidationRequest): ApiEnvelope<ValidationCardData>

    /**
     * ⭐ Registrasi kartu (device LOKET).
     *
     * ⛔ Endpoint ini WAJIB device-auth. Token device dikirim sebagai header
     *    `X-Device-Token` oleh `ApiClientFactory` ⇒ server mengunci merchant
     *    ke terminal device (bukan dari payload).
     */
    @POST("api/v1/card/register")
    suspend fun registerCard(@Body body: RegisterCardRequest): ApiEnvelope<RegisterCardData>

    // ── KARTU UNTUK DEVICE GATE (server-authoritative) ────────────────────
    //
    // ⭐⭐⭐ Arsitektur kartu token UID (K-C): device Gate TIDAK menulis
    // kartu lagi. Alur: tap → baca UID → deduct di server → palang.
    //
    // ⭐ Prefix `dolan/v1` (BUKAN `api/v1/`) — path relatif ke base URL
    // device, sama seperti `dolan/v1/edc/card-history` yang sudah dipakai.

    /** ⭐ Baca saldo bucket gate — tidak mengubah apa pun. */
    @POST("dolan/v1/card/inquiry")
    suspend fun cardInquiry(@Body body: GateCardInquiryRequest): ApiEnvelope<GateCardData>

    /** ⭐ Potong saldo SERVER. `may_open_barrier` = izin buka palang. */
    @POST("dolan/v1/card/deduct")
    suspend fun cardDeduct(@Body body: GateCardDeductRequest): ApiEnvelope<GateCardData>

    /** ⭐ Rollback — palang gagal dibuka ⇒ kembalikan saldo ke bucket yang sama. */
    @POST("dolan/v1/card/rollback")
    suspend fun cardRollback(@Body body: GateCardRollbackRequest): ApiEnvelope<GateCardData>
}
