package id.mdd.ticketing.loket.data

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiErrorMapper
import id.mdd.ticketing.shared.api.DataDeductPrepaid
import id.mdd.ticketing.shared.api.DataRefundPrepaid
import id.mdd.ticketing.shared.api.DataTopupAmountList
import id.mdd.ticketing.shared.api.DataTopupConfirm
import id.mdd.ticketing.shared.api.DataTopupInquiry
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.RegisterCardData
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationRequest
import id.mdd.ticketing.shared.api.ValidationCardData

/**
 * ⭐ Hasil pemanggilan API loket.
 */
sealed interface LoketResult<out T> {
    data class Success<T>(val data: T) : LoketResult<T>
    data class Failure(val code: Int, val message: String) : LoketResult<Nothing>
}

/**
 * ⭐ Repository loket — membungkus [PrepaidApi].
 *
 * ⭐⭐ Kode sukses prepaid = `TicketingCode.NO_ERROR` (**0**) — BEDA dari
 * gate (200). Dua kosakata kode yang berbeda; jangan dicampur.
 *
 * ⭐ Semua error bisnis datang sebagai HTTP 200 + `response.code`, jadi
 * pengecekan harus lewat `response.code`, bukan HTTP status.
 */
class LoketRepository(private val api: PrepaidApi) {

    /** Daftar nominal top-up (dari server, TIDAK hardcode). */
    suspend fun topupAmounts(mid: String): LoketResult<DataTopupAmountList> =
        call { api.topupAmountList(TopupAmountListRequest(mid = mid)) }

    /**
     * ⭐ Validasi kartu sebelum transaksi.
     *
     * ⭐⭐⭐ `tid` + `username` WAJIB dikirim (bug 401, 19 Des 2026):
     * endpoint `POST /api/v1/card-validation` dilindungi middleware
     * `vendor.device` yang mewajibkan identitas perangkat. Tanpa keduanya
     * ⇒ HTTP 401 ⇒ kasir tidak bisa validate kartu.
     *
     * ⚠️ `mid`/`bid` SENGAJA tidak dikirim ⇒ merchant ditentukan server
     * dari mapping terminal (anti cross-tenant).
     */
    suspend fun validateCard(
        cardNumber: String,
        cardUid: String,
        tid: String,
        username: String,
    ): LoketResult<ValidationCardData> =
        call {
            api.cardValidation(
                ValidationRequest(
                    cardNumber = cardNumber,
                    cardUid = cardUid,
                    tid = tid,
                    username = username,
                ),
            )
        }

    /**
     * ⭐ Daftarkan kartu ke server.
     *
     * ⚠️ Merchant di server diambil dari terminal device — `mid` sengaja
     *    tidak dikirim (device tidak boleh memilih merchant tujuan).
     */
    suspend fun registerCard(
        tid: String,
        cardUid: String,
        cardNumber: String = "",
        // ⭐⭐⭐ Profil persona (read-back dari kartu fisik) — opsional.
        // Backend menyimpannya ke `cards.reg_db` / `card_type` / `card_expirity`
        // ⇒ proteksi expiry di server (`TopupService::assertUsable`) aktif.
        regDb: String = "",
        cardType: Int? = null,
        cardExpirity: String = "",
    ): LoketResult<RegisterCardData> =
        call {
            api.registerCard(
                RegisterCardRequest(
                    tid = tid,
                    cardUid = cardUid,
                    cardNumber = cardNumber,
                    regDb = regDb,
                    cardType = cardType,
                    cardExpirity = cardExpirity,
                )
            )
        }

    /**
     * ⭐ FASE 1 top-up — saldo BELUM berubah, hanya dapat `approval_code`.
     */
    suspend fun topupInquiry(request: TopupInquiryRequest): LoketResult<DataTopupInquiry> =
        call { api.topupInquiry(request) }

    /**
     * ⭐ FASE 2 top-up — baru di sini saldo dikreditkan.
     */
    suspend fun topupConfirm(request: TopupConfirmRequest): LoketResult<DataTopupConfirm> =
        call { api.topupConfirm(request) }

    suspend fun deduct(request: DeductPrepaidRequest): LoketResult<DataDeductPrepaid> =
        call { api.deduct(request) }

    suspend fun refund(request: RefundPrepaidRequest): LoketResult<DataRefundPrepaid> =
        call { api.refund(request) }

    private suspend fun <T> call(
        block: suspend () -> ApiEnvelope<T>,
    ): LoketResult<T> {
        val envelope = try {
            block()
        } catch (e: Exception) {
            // ⭐ F8.3 — HTTP error (mis. 403 lisensi) harus menampilkan pesan
            //   dari server, BUKAN "Tidak bisa menghubungi server" (menyesatkan:
            //   server-nya hidup, masalahnya lisensi kedaluwarsa).
            return LoketResult.Failure(
                TicketingCode.ERROR_UNKNOWN,
                ApiErrorMapper.messageFor(e),
            )
        }

        val code = envelope.response?.code ?: TicketingCode.ERROR_UNKNOWN
        val message = envelope.response?.message.orEmpty()

        // ⭐ Sukses prepaid = kode 0, bukan 200.
        if (code != TicketingCode.NO_ERROR) {
            return LoketResult.Failure(code, message)
        }

        val data = envelope.data
            ?: return LoketResult.Failure(TicketingCode.ERROR_UNKNOWN, "Respons server tidak memuat data")

        return LoketResult.Success(data)
    }
}
