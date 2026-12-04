package id.mdd.ticketing.gate.data

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.api.DataBlockList
import id.mdd.ticketing.shared.api.DataDeductPrepaid
import id.mdd.ticketing.shared.api.DataRefundPrepaid
import id.mdd.ticketing.shared.api.DataTopupAmountList
import id.mdd.ticketing.shared.api.DataTopupConfirm
import id.mdd.ticketing.shared.api.DataTopupInquiry
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.PrepaidBlockListRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationCardData
import id.mdd.ticketing.shared.api.ValidationRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST IMPLEMENTASI SYNC DEDUCT — pemanggilan HTTP yang sebenarnya.
 *
 * ⭐⭐⭐ Yang diuji:
 * 1. `PrepaidDeductSync` memanggil endpoint `api/v1/deduct`.
 * 2. Amount dikirim sebagai **string** (kontrak prepaid: `amount` = string).
 * 3. Identitas kartu dikirim di field `card_number` (server lookup by
 *    `card_number` ATAU `card_uid`).
 * 4. `mid` & `tid` diteruskan ⇒ tenant isolation server benar.
 * 5. `reff_no` diteruskan ⇒ idempotensi.
 * 6. Error bisnis (HTTP 200 + `response.code != 0`) → `GateResult.Failure`.
 * 7. Exception jaringan → `GateResult.Failure` (bukan crash).
 */
class PrepaidDeductSyncTest {

    /** Fake API yang merekam request deduct. */
    private class FakePrepaidApi(
        private val code: Int = 0,
        private val message: String = "OK",
        private val lastBalance: String = "25000",
        private val throwNetwork: Boolean = false,
    ) : PrepaidApi {
        var deductCalls = 0
        var lastRequest: DeductPrepaidRequest? = null

        override suspend fun deduct(body: DeductPrepaidRequest): ApiEnvelope<DataDeductPrepaid> {
            deductCalls++
            lastRequest = body
            if (throwNetwork) throw java.io.IOException("koneksi gagal")
            return ApiEnvelope(
                data = DataDeductPrepaid(
                    cardNumber = body.cardNumber,
                    deductAmount = body.amount,
                    lastBalance = lastBalance,
                    prevBalance = "50000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = code, message = message),
            )
        }

        override suspend fun topupAmountList(body: TopupAmountListRequest) =
            throw UnsupportedOperationException()

        override suspend fun topupInquiry(body: TopupInquiryRequest) =
            throw UnsupportedOperationException()

        override suspend fun topupConfirm(body: TopupConfirmRequest) =
            throw UnsupportedOperationException()

        override suspend fun refund(body: RefundPrepaidRequest) =
            throw UnsupportedOperationException()

        override suspend fun blockList(body: PrepaidBlockListRequest) =
            throw UnsupportedOperationException()

        override suspend fun cardValidation(body: ValidationRequest) =
            throw UnsupportedOperationException()

        override suspend fun registerCard(body: RegisterCardRequest) =
            throw UnsupportedOperationException()
    }

    private fun sync(api: PrepaidApi) = PrepaidDeductSync(
        api = api,
        mid = "ECOPARK",
        tid = "GATE01",
    )

    @Test
    fun `memanggil endpoint deduct tepat satu kali`() = runTest {
        val api = FakePrepaidApi()

        sync(api).syncDeduct(cardRef = "4B0502B9112233", amount = 25_000, reffNo = "REFF-1")

        assertEquals(1, api.deductCalls)
    }

    @Test
    fun `amount dikirim sebagai string sesuai kontrak prepaid`() = runTest {
        val api = FakePrepaidApi()

        sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "REFF-1")

        assertEquals("25000", api.lastRequest?.amount)
    }

    @Test
    fun `identitas kartu dikirim di field card_number`() = runTest {
        val api = FakePrepaidApi()

        sync(api).syncDeduct(cardRef = "4B0502B9112233", amount = 25_000, reffNo = "REFF-1")

        assertEquals("4B0502B9112233", api.lastRequest?.cardNumber)
    }

    @Test
    fun `mid dan tid diteruskan supaya tenant isolation benar`() = runTest {
        val api = FakePrepaidApi()

        sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "REFF-1")

        assertEquals("ECOPARK", api.lastRequest?.mid)
        assertEquals("GATE01", api.lastRequest?.tid)
    }

    @Test
    fun `reff_no diteruskan untuk idempotensi`() = runTest {
        val api = FakePrepaidApi()

        sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "REFF-UNIK-9")

        assertEquals("REFF-UNIK-9", api.lastRequest?.reffNo)
    }

    @Test
    fun `sukses mengembalikan saldo terakhir dari server`() = runTest {
        val api = FakePrepaidApi(lastBalance = "17500")

        val result = sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "R1")

        assertTrue("harus sukses", result is GateResult.Success)
        assertEquals("17500", (result as GateResult.Success).data)
    }

    @Test
    fun `error bisnis jadi Failure bukan Success`() = runTest {
        val api = FakePrepaidApi(code = 4099, message = "Kartu tidak ditemukan")

        val result = sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "R1")

        assertTrue("error bisnis harus Failure", result is GateResult.Failure)
        assertEquals(4099, (result as GateResult.Failure).code)
    }

    @Test
    fun `kegagalan jaringan jadi Failure bukan crash`() = runTest {
        val api = FakePrepaidApi(throwNetwork = true)

        val result = sync(api).syncDeduct(cardRef = "UID-1", amount = 25_000, reffNo = "R1")

        assertTrue("jaringan gagal harus Failure", result is GateResult.Failure)
    }

    @Test
    fun `reff_no baru unik per tap dan mengandung suffix UID`() {
        val api = FakePrepaidApi()
        val s = sync(api)

        val a = s.newReffNo("4B0502B9112233")
        val b = s.newReffNo("4B0502B9112233")

        assertTrue("reff_no harus mengandung UID suffix", a.endsWith("112233"))
        assertTrue("reff_no harus unik per tap", a != b)
    }
}
