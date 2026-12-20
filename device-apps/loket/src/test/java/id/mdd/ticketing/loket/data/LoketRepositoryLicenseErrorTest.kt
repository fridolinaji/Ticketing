package id.mdd.ticketing.loket.data

import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.PrepaidBlockListRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationRequest
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/**
 * ⭐ F8.3 — RED test jalur repository: pesan lisensi harus terlihat.
 *
 * ⭐ Server menolak monetary dengan HTTP 403 + envelope berisi pesan lisensi.
 *   SEBELUM perbaikan, `LoketRepository.call{}` menangkap semua exception ⇒
 *   operator melihat "Tidak bisa menghubungi server" — MENYESATTKAN, karena
 *   server sebenarnya hidup dan masalahnya lisensi kedaluwarsa.
 *
 * ⭐ Test ini memakai `PrepaidApi` fake ⇒ menguji jalur produksi sungguhan
 *   (LoketRepository.call), bukan replika logikanya.
 */
class LoketRepositoryLicenseErrorTest {

    private fun httpException(code: Int, body: String?): HttpException {
        val raw = body.orEmpty().toResponseBody("application/json".toMediaType())
        val response = Response.error<Any>(
            raw,
            okhttp3.Response.Builder()
                .code(code)
                .message("HTTP $code")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .request(okhttp3.Request.Builder().url("http://localhost/").build())
                .build(),
        )
        return HttpException(response)
    }

    /** Fake API: setiap endpoint melempar error yang diberikan. */
    private class ThrowingApi(private val error: Throwable) : PrepaidApi {
        override suspend fun topupAmountList(body: TopupAmountListRequest): Nothing = throw error
        override suspend fun topupInquiry(body: TopupInquiryRequest): Nothing = throw error
        override suspend fun topupConfirm(body: TopupConfirmRequest): Nothing = throw error
        override suspend fun deduct(body: DeductPrepaidRequest): Nothing = throw error
        override suspend fun refund(body: RefundPrepaidRequest): Nothing = throw error
        override suspend fun blockList(body: PrepaidBlockListRequest): Nothing = throw error
        override suspend fun cardValidation(body: ValidationRequest): Nothing = throw error
        override suspend fun registerCard(body: RegisterCardRequest): Nothing = throw error
        override suspend fun cardInquiry(body: GateCardInquiryRequest): Nothing = throw error
        override suspend fun cardDeduct(body: GateCardDeductRequest): Nothing = throw error
        override suspend fun cardRollback(body: GateCardRollbackRequest): Nothing = throw error
    }

    @Test
    fun `topup inquiry dengan 403 lisensi menampilkan pesan lisensi`() = runTest {
        val body = """
            {"data":null,"response":{"code":403,"message":"Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan."}}
        """.trimIndent()
        val repo = LoketRepository(ThrowingApi(httpException(403, body)))

        val result = repo.topupInquiry(
            TopupInquiryRequest(
                amount = "50000",
                cardNumber = "DBA7FD9F",
                tid = "TID-1",
                username = "MID-1",
            ),
        )

        assertTrue("harus Failure, bukan sukses: $result", result is LoketResult.Failure)
        val message = (result as LoketResult.Failure).message
        assertTrue("pesan harus menyebut lisensi: $message", message.contains("lisensi", ignoreCase = true))
        assertFalse(
            "tidak boleh menjadi 'tidak bisa menghubungi server': $message",
            message.contains("tidak bisa menghubungi server", ignoreCase = true),
        )
    }

    @Test
    fun `topup confirm dengan 403 tanpa body tetap informatif`() = runTest {
        val repo = LoketRepository(ThrowingApi(httpException(403, null)))

        val result = repo.topupConfirm(
            TopupConfirmRequest(
                approvalCode = "APPROVAL-1",
                cardNumber = "DBA7FD9F",
                tid = "TID-1",
            ),
        )

        assertTrue(result is LoketResult.Failure)
        val message = (result as LoketResult.Failure).message
        assertTrue("pesan harus menyebut 403: $message", message.contains("403"))
        assertFalse(
            "tidak boleh menjadi 'tidak bisa menghubungi server': $message",
            message.contains("tidak bisa menghubungi server", ignoreCase = true),
        )
    }

    @Test
    fun `koneksi mati tetap memakai pesan tidak bisa menghubungi server`() = runTest {
        val repo = LoketRepository(ThrowingApi(java.net.UnknownHostException("host tidak ditemukan")))

        val result = repo.topupInquiry(
            TopupInquiryRequest(
                amount = "50000",
                cardNumber = "DBA7FD9F",
                tid = "TID-1",
                username = "MID-1",
            ),
        )

        assertTrue(result is LoketResult.Failure)
        assertTrue(
            "pesan koneksi mati harus tetap 'tidak bisa menghubungi server'",
            (result as LoketResult.Failure).message.contains("Tidak bisa menghubungi server"),
        )
    }
}
