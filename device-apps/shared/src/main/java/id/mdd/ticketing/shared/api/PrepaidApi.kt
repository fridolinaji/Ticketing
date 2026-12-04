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
}
