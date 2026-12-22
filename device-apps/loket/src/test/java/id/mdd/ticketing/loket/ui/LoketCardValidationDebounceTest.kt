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
import id.mdd.ticketing.shared.api.RegisterCardData
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.PrepaidBlockListRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationCardData
import id.mdd.ticketing.shared.api.ValidationRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⭐⭐⭐ Test debounce validasi kartu.
 *
 * ⭐⭐⭐ REGRESI yang diuji (terbukti di tablet asli):
 * tanpa debounce, `onCardChanged` memicu 1 request validasi ke server **per
 * karakter**. Respons yang datang acak membuat `LoketState.Error` menggantikan
 * tampilan, `cardNumber` jadi kosong, Compose me-wipe `OutlinedTextField`, dan
 * karakter berikutnya mendarat di posisi acak.
 *
 * Bukti di tablet: `DEV-TEST-0001` → `E-EST0010` (huruf hilang & tertukar).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketCardValidationDebounceTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** ⭐ Fake API yang MENGHITUNG jumlah request validasi. */
    private class CountingPrepaidApi : PrepaidApi {
        var validateCalls = 0
        var lastRequested: String? = null
        var amountCalls = 0

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> {
            validateCalls++
            lastRequested = body.cardNumber
            return ApiEnvelope(
                data = ValidationCardData(
                    cardNumber = body.cardNumber,
                    cardUid = "4B0502B9112233",
                    // ⭐ Saldo prepaid. Sengaja `cardDepositAmount` tetap "0"
                    // ⇒ test membuktikan LOKET membaca field yang BENAR.
                    cardBalance = "75000",
                    cardDepositAmount = "0",
                    isBlock = false,
                    isSuspect = false,
                    isExists = true,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> {
            amountCalls++
            return ApiEnvelope(
                data = DataTopupAmountList(listOf(50000, 100000, 150000, 200000)),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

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

        // ⭐⭐ Endpoint kartu Gate (server-authoritative) — TIDAK dipakai LOKET.
        override suspend fun cardInquiry(
            body: GateCardInquiryRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()

        override suspend fun cardDeduct(
            body: GateCardDeductRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()

        override suspend fun cardRollback(
            body: GateCardRollbackRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()
    }

    /**
     * ⭐ Fake API dengan GERBANG pada load nominal — supaya urutan bisa dikontrol:
     * validasi kartu selesai DULU, baru load nominal selesai belakangan.
     */
    private class GatedAmountsPrepaidApi : PrepaidApi {
        val amountsGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var validateCalls = 0

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> {
            validateCalls++
            return ApiEnvelope(
                data = ValidationCardData(
                    cardNumber = body.cardNumber,
                    cardUid = "4B0502B9112233",
                    cardDepositAmount = "0",
                    isBlock = false,
                    isSuspect = false,
                    isExists = true,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> {
            amountsGate.await()
            return ApiEnvelope(
                data = DataTopupAmountList(listOf(50000, 100000)),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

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

        // ⭐⭐ Endpoint kartu Gate (server-authoritative) — TIDAK dipakai LOKET.
        override suspend fun cardInquiry(
            body: GateCardInquiryRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()

        override suspend fun cardDeduct(
            body: GateCardDeductRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()

        override suspend fun cardRollback(
            body: GateCardRollbackRequest,
        ): ApiEnvelope<GateCardData> = throw UnsupportedOperationException()
    }

    @Test
    fun `load nominal yang selesai belakangan tidak menimpa status kartu tervalidasi`() = runTest(dispatcher) {
        // ⭐⭐⭐ REGRESI proven di tablet asli (3 Des 2026): grid/panel nominal
        // baru muncul setelah kartu di-scan KEDUA. Akar: load nominal
        // (saat app start) dan validasi kartu bisa berjalan BERBARUAN; kalau
        // load nominal selesai belakangan ⇒ state `AmountsLoaded` menimpa
        // `CardReady` ⇒ panel "Pilih nominal di atas." hilang ⇒ kasir
        // mengira scan pertama gagal dan scan kartu lagi.
        val api = GatedAmountsPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        // Load nominal masih TERTAHAN di gerbang.
        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()
        assertTrue(
            "kartu harus sudah tervalidasi (CardReady)",
            vm.state.value is id.mdd.ticketing.loket.domain.LoketState.CardReady,
        )

        // ⭐ Baru load nominal selesai — SETELAH kartu tervalidasi.
        api.amountsGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(
            "state TIDAK boleh berubah dari CardReady setelah load nominal selesai, dapat: ${vm.state.value}",
            vm.state.value is id.mdd.ticketing.loket.domain.LoketState.CardReady,
        )
        assertEquals(
            "nominal tetap tersedia",
            listOf(50000, 100000),
            vm.amounts.value,
        )
    }

    @Test
    fun `ketik 13 karakter hanya memicu satu request validasi`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        val target = "DEV-TEST-0001"
        for (i in 1..target.length) {
            vm.onCardTyped(target.substring(0, i))
        }
        advanceUntilIdle()

        assertEquals(
            "harus tepat 1 request validasi untuk 13 ketikan, bukan 13",
            1,
            api.validateCalls,
        )
        assertEquals(target, api.lastRequested)
    }

    @Test
    fun `validasi belum jalan sebelum debounce lewat`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV-TEST-0001")
        advanceTimeBy(LoketViewModel.CARD_VALIDATE_DEBOUNCE_MS - 100)

        assertEquals("belum boleh request sebelum debounce selesai", 0, api.validateCalls)
    }

    @Test
    fun `request memakai nomor lengkap terakhir bukan prefix`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV")
        advanceTimeBy(300)
        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()

        assertEquals("DEV-TEST-0001", api.lastRequested)
    }

    @Test
    fun `nomor kartu kosong tidak memicu request`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("")
        advanceUntilIdle()

        assertEquals(0, api.validateCalls)
        assertNull(api.lastRequested)
    }

    /**
     * ⭐⭐⭐ REGRESI — panel "Saldo:" di LOKET harus menampilkan SALDO PREPAID.
     *
     * Bukti (10 Des 2026, tablet T2mini): top-up Rp50.000 sukses (server
     * `balance_cached` = 75000, kartu fisik = 75000) tapi panel "Saldo:"
     * tetap **Rp0**.
     *
     * Akar: LOKET memakai `cardDepositAmount` (= `cards.deposit_amount`,
     * kolom **deposit sewa** yang selalu 0) sebagai saldo. Field yang benar
     * adalah `cardBalance` (= `cards.balance_cached`).
     *
     * ⭐ Fake API sengaja mengembalikan `cardDepositAmount = "0"` dan
     * `cardBalance = "75000"` ⇒ test ini membuktikan LOKET membaca field
     * yang benar, bukan sekadar "saldo tidak nol".
     */
    @Test
    fun `saldo di state CardReady diambil dari card_balance bukan card_deposit_amount`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "harus CardReady, dapat: $state",
            state is id.mdd.ticketing.loket.domain.LoketState.CardReady,
        )
        assertEquals(
            "saldo UI harus dari card_balance (75000), bukan card_deposit_amount (0)",
            75000,
            (state as id.mdd.ticketing.loket.domain.LoketState.CardReady).balance,
        )
    }

    @Test
    fun `state CardReady tercapai setelah debounce`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue("harus CardReady, dapat: $state", state is id.mdd.ticketing.loket.domain.LoketState.CardReady)
    }

    @Test
    fun `ketik lanjutan setelah validasi tidak menambah request`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()
        val afterFirst = api.validateCalls

        vm.onCardTyped("DEV-TEST-00012")
        advanceUntilIdle()

        assertEquals("hanya boleh 1 request tambahan", afterFirst + 1, api.validateCalls)
    }

    @Test
    fun `cardNumber observable dan langsung mengikuti ketikan`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        // ⚠️ Ini yang dulu SALAH: `cardNumber` cuma `var` biasa ⇒ Compose
        // tidak observing-nya ⇒ text field di tablet hanya menampilkan
        // karakter terakhir, bukan teks lengkap.
        vm.onCardTyped("DEV")
        assertEquals("DEV", vm.cardNumber.value)

        vm.onCardTyped("DEV-TEST-0001")
        assertEquals("DEV-TEST-0001", vm.cardNumber.value)
    }

    @Test
    fun `reset mengembalikan cardNumber ke kosong`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()
        vm.reset()

        assertEquals("", vm.cardNumber.value)
    }

    @Test
    fun `nomor ternormalisasi dari server disinkronkan ke field`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        vm.onCardTyped("dev-test-0001")
        advanceUntilIdle()

        assertEquals(
            "server mengembalikan nomor sama ⇒ field tetap sama",
            "dev-test-0001",
            vm.cardNumber.value,
        )
    }

    @Test
    fun `nominal tetap tersedia setelah kartu tervalidasi`() = runTest(dispatcher) {
        // ⚠️ REGRESI proven di tablet asli: grid nominal (Rp50.000 dst)
        // hilang begitu kartu tervalidasi ⇒ kasir terjebak. Nominal harus
        // tetap ada di StateFlow terpisah.
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        advanceUntilIdle()
        assertEquals(
            "nominal harus termuat saat app start",
            listOf(50000, 100000, 150000, 200000),
            vm.amounts.value,
        )

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()

        assertTrue("state harus CardReady", vm.state.value is id.mdd.ticketing.loket.domain.LoketState.CardReady)
        assertEquals(
            "nominal TIDAK boleh hilang setelah kartu tervalidasi",
            listOf(50000, 100000, 150000, 200000),
            vm.amounts.value,
        )
    }

    @Test
    fun `nominal tidak dimuat ulang berulang saat kartu diketik`() = runTest(dispatcher) {
        val api = CountingPrepaidApi()
        val vm = LoketViewModel(LoketRepository(api), mid = "ECOPARK", tid = "GATE01", username = "kasir01")

        advanceUntilIdle()
        val afterInit = api.amountCalls

        vm.onCardTyped("DEV-TEST-0001")
        advanceUntilIdle()
        vm.onCardTyped("DEV-TEST-00012")
        advanceUntilIdle()

        assertEquals(
            "request nominal tidak boleh diulang tiap ketikan",
            afterInit,
            api.amountCalls,
        )
    }
}
