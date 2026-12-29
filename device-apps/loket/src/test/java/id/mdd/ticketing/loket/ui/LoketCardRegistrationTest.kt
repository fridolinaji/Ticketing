package id.mdd.ticketing.loket.ui

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.loket.domain.LoketCardCoordinator
import id.mdd.ticketing.loket.domain.LoketState
import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.DataBlockList
import id.mdd.ticketing.shared.api.DataDeductPrepaid
import id.mdd.ticketing.shared.api.DataRefundPrepaid
import id.mdd.ticketing.shared.api.DataTopupAmountList
import id.mdd.ticketing.shared.api.DataTopupConfirm
import id.mdd.ticketing.shared.api.DataTopupInquiry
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
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.ValueBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⭐⭐⭐ TEST REGISTRASI KARTU DI LOKET (Sesi C Tahap 2A).
 *
 * Kontrak yang dikunci (Opsi A, disetujui Aji 4 Des 2026):
 *  1. **Aktivasi fisik DULU**, baru daftar ke server.
 *  2. Kalau aktivasi fisik GAGAL ⇒ server **TIDAK** boleh dipanggil
 *     (jangan ada kartu terdaftar di server tanpa kartu aktif).
 *  3. Kalau kunci perangkat belum terverifikasi ⇒ registrasi DITOLAK
 *     (fail-closed) dan server tidak dipanggil.
 *  4. Sukses ⇒ kartu divalidasi ulang ⇒ `isExists = true`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketCardRegistrationTest {

    // ⭐ Dispatcher test — ViewModel memakai `viewModelScope` (Main).
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    // ── fake API ─────────────────────────────────────────────────────

    /**
     * Fake API yang mencatat pemanggilan registrasi.
     *
     * `cardValidation` mengembalikan `isExists` yang bisa dikontrol supaya
     * bisa mensimulasikan "kartu baru terdaftar".
     */
    private class FakeRegisterApi(
        var registered: Boolean = false,
        var registerCode: Int = 0,
        var registerMessage: String = "OK",
    ) : PrepaidApi {
        var registerCalls = 0
        var lastRegisteredUid: String = ""

        override suspend fun registerCard(
            body: RegisterCardRequest,
        ): ApiEnvelope<RegisterCardData> {
            registerCalls++
            lastRegisteredUid = body.cardUid
            // ⭐ Server: setelah registrasi sukses, kartu ITU SUDAH ADA ⇒
            //   validasi berikutnya wajib mengembalikan is_exists = true.
            if (registerCode == 0) registered = true
            return ApiEnvelope(
                data = RegisterCardData(
                    cardNumber = body.cardNumber,
                    cardUid = body.cardUid,
                    isExists = registerCode == 0,
                    status = "active",
                ),
                response = ApiResponse(code = registerCode, message = registerMessage),
            )
        }

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> =
            ApiEnvelope(
                data = ValidationCardData(
                    cardNumber = body.cardNumber,
                    cardUid = "4B0502B9112233",
                    cardDepositAmount = "0",
                    isBlock = false,
                    isSuspect = false,
                    isExists = registered,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupAmountList(body: TopupAmountListRequest) =
            ApiEnvelope(DataTopupAmountList(listOf(50000)), ApiResponse(0, "OK"))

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

    // ── fake reader ───────────────────────────────────────────────

    private class FakeReader(
        /** ⭐ `true` ⇒ `findCard` mengembalikan null (kartu tidak terbaca). */
        var cardAbsent: Boolean = false,
    ) : CardReader {
        var findCalls = 0
        var writeCalls = 0

        override fun findCard(timeoutMs: Int): CardHandle? {
            findCalls++
            return if (cardAbsent) null else CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean = true

        override fun readBlock(handle: CardHandle, block: Int): ByteArray =
            ValueBlock(balance = 0, counter = 0).signedWithCounter(0).toRaw()

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            writeCalls++
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = !cardAbsent
    }

    private companion object {
        val UID = byteArrayOf(
            0x4B.toByte(), 0x05.toByte(), 0x02.toByte(), 0xB9.toByte(),
            0x11.toByte(), 0x22.toByte(), 0x33.toByte(),
        )
    }

    private fun coordinator(
        deviceReady: Boolean = true,
        cardAbsent: Boolean = false,
    ) = LoketCardCoordinator(
        cardService = CardService(
            reader = FakeReader(cardAbsent = cardAbsent),
            keys = CardKeys(),
        ),
        deviceReady = { deviceReady },
    )

    /** Koordinator dengan reader yang dikontrol test. */
    private fun coordinatorWith(
        reader: FakeReader,
        deviceReady: Boolean = true,
    ) = LoketCardCoordinator(
        cardService = CardService(
            reader = reader,
            keys = CardKeys(),
        ),
        deviceReady = { deviceReady },
    )

    private fun viewModel(
        api: PrepaidApi,
        coordinator: LoketCardCoordinator?,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
    ) = LoketViewModel(
        username = "kasir01",
        repository = LoketRepository(api),
        mid = "ECOPARK",
        tid = "GATE01",
        coordinator = coordinator,
    )

    // ── test ─────────────────────────────────────────────────────────

    @Test
    fun `registrasi sukses - aktivasi dulu lalu server lalu validasi ulang`() = runTest(dispatcher) {
        val api = FakeRegisterApi()
        val vm = viewModel(api, coordinator(), dispatcher)

        // Kartu sudah dibaca tapi BELUM terdaftar.
        vm.onCardRead("4B0502B9112233")
        advanceUntilIdle()

        val before = vm.state.value
        assertTrue("kartu harus CardReady", before is LoketState.CardReady)
        assertFalse("kartu belum terdaftar", (before as LoketState.CardReady).isExists)

        // Tekan tombol daftarkan.
        vm.registerCard()
        advanceUntilIdle()

        assertEquals("server harus dipanggil tepat sekali", 1, api.registerCalls)
        assertEquals("UID kartu harus terkirim", "4B0502B9112233", api.lastRegisteredUid)
        assertFalse("flag registering harus dimatikan", vm.registeringCard.value)

        // Validasi ulang ⇒ kartu sekarang terdaftar.
        val after = vm.state.value
        assertTrue("state akhir harus CardReady", after is LoketState.CardReady)
        assertTrue("kartu harus isExists=true", (after as LoketState.CardReady).isExists)
    }

    @Test
    fun `kartu tidak terbaca - server TIDAK boleh dipanggil`() = runTest(dispatcher) {
        val api = FakeRegisterApi()
        // ⭐ Reader mengembalikan null ⇒ `detectCard` melempar
        //   `CardException.notFound()` ⇒ registrasi berhenti SEBELUM server.
        val vm = viewModel(api, coordinator(cardAbsent = true), dispatcher)

        vm.onCardRead("4B0502B9112233")
        advanceUntilIdle()

        vm.registerCard()
        advanceUntilIdle()

        assertEquals("⛔ server TIDAK boleh dipanggil kalau kartu tidak terbaca", 0, api.registerCalls)
        assertFalse("flag registering harus dimatikan", vm.registeringCard.value)

        val state = vm.state.value
        assertTrue("harus error", state is LoketState.Error)
    }

    @Test
    fun `kunci perangkat belum siap - registrasi ditolak dan server tidak dipanggil`() = runTest(dispatcher) {
        val api = FakeRegisterApi()
        val vm = viewModel(
            api,
            coordinator(deviceReady = false),
            dispatcher,
        )

        vm.onCardRead("4B0502B9112233")
        advanceUntilIdle()

        vm.registerCard()
        advanceUntilIdle()

        assertEquals("⛔ server tidak boleh dipanggil", 0, api.registerCalls)
        assertFalse("flag registering harus dimatikan", vm.registeringCard.value)
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐⭐⭐ REGRESI BUG 21 Des 2026 — "Kartu tidak ditemukan" (65488)
    //
    // Skenario lapangan: kasir TAP kartu ⇒ UID terbaca ⇒ operator
    // MELEPAS kartu ⇒ lalu menekan "Daftarkan kartu ini".
    //
    // Versi lama: registrasi membaca kartu LAGI dari reader ⇒ kartu
    // sudah tidak ada ⇒ 65488 ⇒ `card/register` tidak pernah terkirim.
    // Versi baru: pakai UID hasil tap ⇒ registrasi tetap jalan.
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `kartu ditap lalu dilepas - registrasi tetap jalan tanpa baca kartu lagi`() = runTest(dispatcher) {
        val api = FakeRegisterApi()
        // ⭐ Reader sudah KOSONG — kartu dilepas operator setelah tap.
        val reader = FakeReader(cardAbsent = true)
        val vm = viewModel(api, coordinatorWith(reader), dispatcher)

        // Kasir tap kartu ⇒ UID terbaca dari reader.
        vm.onCardRead("4B0502B9112233", uid = "4B0502B9112233")
        advanceUntilIdle()

        vm.registerCard()
        advanceUntilIdle()

        assertEquals(
            "server harus dipanggil: UID sudah diketahui dari tap",
            1,
            api.registerCalls,
        )
        assertEquals("UID hasil tap yang dikirim", "4B0502B9112233", api.lastRegisteredUid)
        assertFalse("flag registering harus dimatikan", vm.registeringCard.value)
    }

    @Test
    fun `nomor diketik manual tanpa tap - registrasi tetap wajib baca kartu fisik`() = runTest(dispatcher) {
        val api = FakeRegisterApi()
        // Reader kosong ⇒ tidak ada UID dari kartu fisik.
        val reader = FakeReader(cardAbsent = true)
        val vm = viewModel(api, coordinatorWith(reader), dispatcher)

        // Kasir mengetik nomor (bukan tap) ⇒ tidak ada UID dari reader.
        vm.onCardTyped("4B0502B9112233")
        advanceUntilIdle()

        vm.registerCard()
        advanceUntilIdle()

        assertEquals(
            "⛔ tanpa UID dari reader, server TIDAK boleh dipanggil",
            0,
            api.registerCalls,
        )
        assertTrue("harus error", vm.state.value is LoketState.Error)
    }

    @Test
    fun `server menolak - flag registering tetap dimatikan dan kartu belum terdaftar`() = runTest(dispatcher) {
        val api = FakeRegisterApi(registerCode = 65488, registerMessage = "Kartu tidak ditemukan")
        val vm = viewModel(api, coordinator(), dispatcher)

        vm.onCardRead("4B0502B9112233")
        advanceUntilIdle()

        vm.registerCard()
        advanceUntilIdle()

        assertEquals("server tetap dipanggil (kartu terbaca)", 1, api.registerCalls)
        assertFalse("flag registering harus dimatikan walau server error", vm.registeringCard.value)
        assertTrue("harus error", vm.state.value is LoketState.Error)
    }
}
