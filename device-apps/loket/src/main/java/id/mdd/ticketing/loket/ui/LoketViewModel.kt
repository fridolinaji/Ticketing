package id.mdd.ticketing.loket.ui

import android.util.Log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.loket.data.LoketResult
import id.mdd.ticketing.loket.domain.LoketCardCoordinator
import id.mdd.ticketing.loket.domain.CardExpiryFormatter
import id.mdd.ticketing.loket.domain.LoketFlow
import id.mdd.ticketing.loket.domain.LoketState
import id.mdd.ticketing.loket.domain.Operation
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardReaderPoller
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.DeviceKeyReadiness
import id.mdd.ticketing.shared.gate.KeyReadinessState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ⭐ ViewModel alur loket (kasir).
 *
 * Meng-driving [LoketFlow] (state machine murni) dengan I/O repository.
 */
class LoketViewModel(
    private val repository: LoketRepository,
    private val mid: String,
    private val tid: String,
    private val username: String = "cashier",
    /**
     * ⭐⭐⭐ KOORDINATOR KARTU — penulis value block ke kartu fisik.
     *
     * Nullable supaya unit test & mode server-only tetap bisa jalan.
     * Kalau `null`, top-up hanya menyentuh server (⚠️ TIDAK sesuai flow
     * produksi — kartu harus ditulis lebih dulu).
     */
    private val coordinator: LoketCardCoordinator? = null,
    /**
     * ⭐⭐⭐ PENAGA KUNCI PERANGKAT — fail-closed.
     *
     * Nullable supaya unit test & mode server-only tetap jalan.
     * Kalau `null` ⇒ **penulisan kartu ditolak** (fail-closed).
     */
    private val keyReadiness: DeviceKeyReadiness? = null,
    /** Sumber konfigurasi device (shared key, token, SN) untuk key ceremony. */
    private val deviceSettingsProvider: () -> DeviceSettings? = { null },
) : ViewModel() {

    /** Poller pembaca kartu (null ⇒ polling belum diaktifkan). */
    private var cardPoller: CardReaderPoller? = null

    /**
     * ⭐⭐⭐ True saat proses registrasi kartu berjalan (aktivasi fisik →
     *    daftar server).
     *
     * ⚠️ Dipisah dari [LoketState] dengan sengaja: kalau jadi state baru,
     *    panel "Kartu" beserta tombol registrasi ikut hilang (dan `when`
     *    di UI jadi eksklusif). Flag ini hanya mematikan tombol.
     */
    private val _registeringCard = MutableStateFlow(false)
    val registeringCard: StateFlow<Boolean> = _registeringCard.asStateFlow()

    private val _state = MutableStateFlow<LoketState>(LoketState.Idle)
    val state: StateFlow<LoketState> = _state.asStateFlow()

    /**
     * ⭐⭐⭐ Status kesiapan kunci perangkat — ditampilkan di UI.
     */
    val keyState: StateFlow<KeyReadinessState> =
        keyReadiness?.state ?: MutableStateFlow(KeyReadinessState())

    /**
     * ⭐⭐⭐ Status reader — `true` = reader terdeteksi & siap dibaca.
     *
     * Diisi oleh [CardReaderPoller] (lihat [startCardPolling]).
     */
    private val _readerReady = MutableStateFlow(false)
    val readerReady: StateFlow<Boolean> = _readerReady.asStateFlow()

    /**
     * ⭐⭐⭐ POLLER PEMBACA KARTU — menghidupkan jalur "tap kartu".
     *
     * ⭐ Kenapa perlu (temuan 3 Des 2026, tablet LOKET): `onCardRead()`
     * ada tapi **tidak ada pemanggil** dan tidak ada loop `findCard()` ⇒
     * kartu yang ditap **tidak pernah** sampai ke app. Adapter reader
     * sudah ada; yang hilang adalah loop-nya.
     *
     * @param reader adapter reader (satu-satunya titik yang memanggil JNI vendor).
     * @param isReady gerbang fail-closed — `false` ⇒ kartu tidak boleh disentuh.
     */
    fun startCardPolling(reader: CardReader, isReady: () -> Boolean) {
        if (cardPoller != null) return
        cardPoller = CardReaderPoller(
            reader = reader,
            isReady = isReady,
            onCard = { number, uid -> onCardRead(number, uid) },
            onReaderState = { ready -> _readerReady.value = ready },
        ).also { it.start(viewModelScope) }
    }

    /**
     * ⭐⭐⭐ Periksa & (kalau perlu) perbarui kesiapan kunci.
     *
     * Sudah terverifikasi ⇒ **tidak ada panggilan jaringan** (aman offline).
     */
    suspend fun ensureKeyReady(): Boolean {
        val readiness = keyReadiness ?: return false
        if (readiness.isVerified) return true

        val settings = deviceSettingsProvider() ?: return false
        return readiness.verify(settings).isVerified
    }

    /** ⭐⭐⭐ Verifikasi kunci saat aplikasi dibuka (status awal untuk UI). */
    fun refreshKeyReadiness() {
        viewModelScope.launch {
            ensureKeyReady()
        }
    }

    /** ⭐ Job validasi kartu (dibatalkan tiap ketikan baru → debounce). */
    private var validateJob: Job? = null

    /**
     * ⭐⭐⭐ Nomor kartu — OBSERVABLE (StateFlow), bukan `var` biasa.
     *
     * ⚠️⚠️ Kenapa wajib StateFlow:
     * `LoketScreen` mengikat `OutlinedTextField(value = cardNumber)`.
     * Kalau `cardNumber` cuma `var` biasa, Compose **tidak** observing-nya
     * ⇒ text field hanya ter-update kalau ada state lain yang berubah
     * (rekomposisi tidak terjadwal).
     *
     * Gejala yang Terbukti di tablet asli:
     * - sebelum ada debounce, field "hidup" hanya karena tiap ketikan
     *   memicu request server (rekomposisi tak sengaja),
     * - setelah debounce aktif ⇒ **tidak ada rekomposisi** ⇒ field
     *   menampilkan karakter terakhir saja, bukan teks lengkap.
     */
    private val _cardNumber = MutableStateFlow("")
    val cardNumber: StateFlow<String> = _cardNumber.asStateFlow()

    /**
     * ⭐⭐⭐ Daftar nominal — STATE FLOW terpisah dari [state].
     *
     * ⚠️ Kenapa dipisah: `LoketState.CardReady` tidak membawa daftar
     * nominal. Kalau nominal hanya ikut di `LoketState.AmountsLoaded`,
     * maka begitu kartu tervalidasi (state → `CardReady`) **grid nominal
     * hilang** ⇒ kasir terjebak (terbukti di tablet asli: setelah kartu
     * dikenali, tombol Rp50.000 dst. lenyap).
     */
    private val _amounts = MutableStateFlow<List<Int>>(emptyList())
    val amounts: StateFlow<List<Int>> = _amounts.asStateFlow()

    /** UID kartu fisik (dipakai saat tulis value block). */
    var cardUid: String = ""
        private set

    init {
        loadAmounts()
    }

    /** ⭐ Muat daftar nominal dari server. */
    fun loadAmounts() {
        _state.value = LoketState.LoadingAmounts

        viewModelScope.launch {
            when (val result = repository.topupAmounts(mid)) {
                is LoketResult.Success -> {
                    _amounts.value = result.data.amounts
                    // ⭐⭐⭐ JANGAN menimpa status kartu yang sudah tervalidasi.
                    //   Load nominal (waktu app start) bisa selesai SETELAH
                    //   validasi kartu ⇒ state `AmountsLoaded` menimpa
                    //   `CardReady` ⇒ panel "Pilih nominal di atas." hilang
                    //   ⇒ kasir harus scan kartu kedua (bukti operator
                    //   3 Des 2026 di tablet asli).
                    if (_state.value !is LoketState.CardReady) {
                        _state.value = LoketFlow.onAmountsLoaded(result.data.amounts)
                    }
                }
                is LoketResult.Failure -> {
                    // ⭐⭐⭐ Error nominal tidak boleh menghapus status kartu.
                    val current = _state.value
                    if (current !is LoketState.CardReady) {
                        _state.value = LoketFlow.onError(
                            Operation.LOAD_AMOUNTS, result.code, result.message,
                        )
                    }
                }
            }
        }
    }

    /**
     * ⭐⭐⭐ Kasir **mengetik** nomor kartu.
     *
     * ⭐⭐⭐ DEBOUNCE WAJIB — tanpa ini:
     * - satu request validasi ke server **per karakter** (13 char = 13 request),
     * - tiap respons error membuat field di-reset ⇒ nomor kartu jadi korup
     *   (terbukti di tablet: `DEV-TEST-0001` → `E-EST0010`),
     * - operator tidak bisa mengetik nomor kartu dengan tenang.
     *
     * ⭐ Validasi baru jalan setelah user **berhenti mengetik** selama
     * [CARD_VALIDATE_DEBOUNCE_MS].
     */
    fun onCardTyped(number: String) {
        _cardNumber.value = number
        cardUid = ""

        validateJob?.cancel()
        if (number.isBlank()) {
            _state.value = LoketState.Idle
            // ⭐⭐⭐ Kasir MENGHAPUS nomor kartu ⇒ tap berikutnya (kartu yang
            //   sama atau kartu lain) harus jalan tanpa restart app.
            //   Bukti field 3 Des 2026: tanpa ini operator harus restart APK.
            cardPoller?.resetLastUid()
            return
        }
        validateJob = viewModelScope.launch {
            delay(CARD_VALIDATE_DEBOUNCE_MS)
            validateCardNow(number)
        }
    }

    /**
     * ⭐ Validasi kartu ke server (dipanggil setelah debounce, atau langsung
     * dari reader NFC yang sudah memberi nomor lengkap).
     */
    private suspend fun validateCardNow(number: String) {
        when (val result = repository.validateCard(number, "")) {
            is LoketResult.Success -> {
                val v = result.data
                // ⭐ Server boleh mengembalikan nomor ternormalisasi
                //   (mis. uppercase) ⇒ sinkronkan ke field supaya yang
                //   dikirim ke inquiry = yang sudah dikenali server.
                val canonical = v.cardNumber.ifBlank { number }
                if (canonical != _cardNumber.value) _cardNumber.value = canonical

                _state.value = LoketFlow.onCardValidated(
                    cardNumber = canonical,
                    cardUid = v.cardUid,
                    // ⭐ Saldo prepaid dari `card_balance` (= `cards.balance_cached`).
                    //
                    // Bukti bug (10 Des 2026, tablet T2mini): panel "Saldo:"
                    // selalu Rp0 padahal kartu berisi 75.000. Akarnya: LOKET
                    // memakai `cardDepositAmount` — yang berisi `cards.deposit_amount`,
                    // kolom DEPOSIT SEWA (rekening, selalu 0 untuk kartu prepaid).
                    //
                    // Fallback ke `cardDepositAmount` supaya APK/server lama
                    // yang belum kirim `card_balance` tetap jalan.
                    balance = (v.cardBalance.ifBlank { v.cardDepositAmount }).toIntOrNull() ?: 0,
                    isBlocked = v.isBlock,
                    isSuspect = v.isSuspect,
                    isExists = v.isExists,
                )
            }

            is LoketResult.Failure ->
                _state.value = LoketFlow.onError(
                    Operation.VALIDATE_CARD, result.code, result.message,
                )
        }
    }

    /**
     * ⭐ Kasir tap / ketik kartu.
     */
    fun onCardRead(number: String, uid: String = "") {
        _cardNumber.value = number
        cardUid = uid
        validateJob?.cancel()

        viewModelScope.launch {
            validateCardNow(number)
        }
    }

    /**
     * ⭐⭐⭐ DAFTARKAN KARTU (device LOKET).
     *
     * ⭐ URUTAN (fail-closed, Opsi A disetujui Aji 4 Des 2026):
     * ```
     * 1) coordinator.registerCard()  → baca UID + AKTIVASI kartu fisik
     * 2) repository.registerCard()    → daftarkan ke server
     * 3) validateCardNow()            → kartu jadi "terdaftar" (isExists=true)
     * ```
     * ⚠️ Kalau aktivasi fisik GAGAL ⇒ **server TIDAK boleh dipanggil**
     *    (jangan sampai ada kartu terdaftar di server tanpa kartu aktif).
     * ⚠️ Registrasi server TIDAK mengaktifkan kartu fisik — itu langkah 1.
     */
    fun registerCard() {
        val current = _state.value as? LoketState.CardReady ?: return
        if (current.isExists) return

        val coord = coordinator
        if (coord == null) {
            _state.value = LoketFlow.onError(
                Operation.REGISTER_CARD,
                TicketingCode.ERROR_UNKNOWN,
                "Koordinator kartu tidak tersedia — registrasi ditolak.",
            )
            return
        }

        _registeringCard.value = true

        viewModelScope.launch {
            // 1) Aktivasi fisik (fail-closed di dalam coordinator).
            val outcome = try {
                coord.registerCard(cardNumber = current.cardNumber)
            } catch (e: CardException) {
                _registeringCard.value = false
                _state.value = LoketFlow.onError(
                    Operation.REGISTER_CARD,
                    e.ticketingCode,
                    e.message ?: "Aktivasi kartu gagal.",
                )
                return@launch
            }

            if (outcome == null) {
                _registeringCard.value = false
                _state.value = LoketFlow.onError(
                    Operation.REGISTER_CARD,
                    TicketingCode.ERROR_UNKNOWN,
                    "Aktivasi kartu fisik gagal — kartu tidak didaftarkan.",
                )
                return@launch
            }

            // 2) Daftar ke server (merchant di server = merchant terminal).
            //
            // ⭐⭐⭐ PROFIL PERSONA ikut dikirim (read-back dari kartu fisik):
            // `reg_db` / `card_type` / `card_expirity` ⇒ backend menyimpannya
            // ke `cards` ⇒ proteksi expiry di server (`TopupService::assertUsable`)
            // AKTIF. Tanpa ini, kartu kedaluwarsa masih bisa di-top-up.
            //
            // ⚠️ `card_expirity` format `Y-m-d` (backend: Carbon::parse → Y-m-d),
            //    sama seperti nilai yang dipakai kartu venue.
            //
            // ⭐⭐⭐ JANGAN pakai `java.time.Instant` — API 26+, sedangkan tablet
            //    ini API 25 (Android 7.1) dan project TANPA core library
            //    desugaring ⇒ `NoClassDefFoundError` ⇒ APP CRASH saat registrasi
            //    (bukti 16 Des 2026 16:24:52, `LoketViewModel.kt:352`).
            //    Pakai [CardExpiryFormatter] (SimpleDateFormat, API 1).
            val persona = outcome.persona
            val personaExpiry = runCatching {
                persona?.cardExpiry?.let { CardExpiryFormatter.format(it) }.orEmpty()
            }.getOrElse { "" }

            // ⭐⭐⭐ FAIL-CLOSED: exception apa pun di tahap ini ⇒ **error bisnis**,
            //    BUKAN crash app. Bukti: 16 Des 2026 `NoClassDefFoundError`
            //    (`java.time.Instant`, API 26+ vs tablet API 25) fatally menutup
            //    app saat registrasi.
            try {
                when (val result = repository.registerCard(
                    tid = tid,
                    cardUid = outcome.cardUidHex,
                    cardNumber = outcome.cardNumber.ifBlank { current.cardNumber },
                    regDb = persona?.regDb.orEmpty(),
                    cardType = persona?.cardType,
                    cardExpirity = personaExpiry,
                )) {
                    is LoketResult.Success -> {
                        // 3) Validasi ulang ⇒ kartu sekarang isExists=true.
                        _cardNumber.value = current.cardNumber
                        validateCardNow(current.cardNumber)
                    }

                    is LoketResult.Failure ->
                        _state.value = LoketFlow.onError(
                            Operation.REGISTER_CARD, result.code, result.message,
                        )
                }
            } catch (e: Throwable) {
                Log.e(TAG, "registrasi GAGAL (exception): ${e.javaClass.simpleName}: ${e.message}")
                _state.value = LoketFlow.onError(
                    Operation.REGISTER_CARD,
                    TicketingCode.ERROR_UNKNOWN,
                    "Pendaftaran kartu gagal: ${e.message ?: e.javaClass.simpleName}",
                )
            }

            // ⭐ Flag ALWAYS dimatikan — baik sukses maupun gagal.
            _registeringCard.value = false
        }
    }

    /**
     * ⭐⭐⭐ FASE 1 top-up — inquiry. ⛔ SALDO BELUM BERUBAH.
     */
    fun startTopup(amount: Int, reffNo: String) {
        _state.value = LoketState.LoadingAmounts

        viewModelScope.launch {
            // ⭐ Kontrak device existing: `topup-inquiry` mengirim `bid`
            //   (bukan `mid`) — lihat DTO PrepaidDtos.kt.
            val request = TopupInquiryRequest(
                amount = amount.toString(),
                bid = mid,
                cardNumber = _cardNumber.value,
                tid = tid,
                username = username,
                reffNo = reffNo,
            )

            when (val result = repository.topupInquiry(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    _state.value = LoketFlow.onTopupInquiry(
                        approvalCode = d.approvalCode,
                        cardNumber = d.cardNumber.ifBlank { _cardNumber.value },
                        amount = amount,
                        prevBalance = d.prevBalance.toIntOrNull() ?: 0,
                        reffNo = d.reffNo,
                    )
                }

                is LoketResult.Failure ->
                    _state.value = LoketFlow.onError(
                        Operation.TOPUP_INQUIRY, result.code, result.message,
                    )
            }
        }
    }

    /**
     * ⭐⭐⭐ FASE 2 top-up — confirm. ⭐ BARU DI SINI SALDO DIKREDITKAN.
     *
     * ⭐⭐⭐ URUTAN WAJIB — **KARTU DULU, SERVER SUSUL**:
     * ```
     * 1. Tulis value block kartu (LoketCardCoordinator.writeTopUpToCard)
     * 2. Konfirmasi ke server (POST /topup-confirm)
     * ```
     *
     * ⚠️ Kalau langkah 1 gagal ⇒ langkah 2 **TIDAK** boleh dipanggil
     *   (server nambah saldo, tapi kartu tidak ⇒ uang hilang).
     *   Kalau langkah 2 gagal ⇒ saldo kartu **sudah** bertambah ⇒
     *   harus ada jalur kirim ulang (sync batch), persis pola vendor.
     *
     * ⭐ **Kartu = sumber kebenaran saldo.** Setelah langkah 1 sukses,
     *   pelanggan sudah punya saldo baru, apa pun yang terjadi di server.
     */
    fun confirmTopup(paymentMethod: String = "cash") {
        val current = _state.value as? LoketState.TopupAwaitingConfirm ?: return
        if (!LoketFlow.canConfirmTopup(current)) return

        viewModelScope.launch {
            // ── ⭐⭐⭐ FAIL-CLOSED: kunci perangkat harus terverifikasi ──
            //
            // Dicek SEBELUM kartu disentuh & sebelum server disentuh.
            if (!ensureKeyReady()) {
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = keyReadiness?.state?.value?.message
                        ?: "Kunci perangkat belum terverifikasi — top-up dibatalkan.",
                )
                return@launch
            }

            // ── Langkah 1: TULIS KARTU (dulu) ────────────────────────────
            //
            // ⛔ Tanpa coordinator ⇒ TIDAK BOLEH menyentuh server.
            //    Kalau diteruskan, server nambah saldo tapi kartu tidak ⇒
            //    uang pelanggan hilang. Fail-closed, bukan fail-open.
            val coordinatorRef = coordinator
            if (coordinatorRef == null) {
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.ERROR_CRC_ERROR,
                    message = "Reader kartu tidak siap — top-up dibatalkan agar saldo " +
                        "tidak tercatat di server tapi hilang di kartu.",
                )
                return@launch
            }

            val cardOutcome = runCatching {
                coordinatorRef.writeTopUpToCard(
                    amount = current.amount,
                    timeoutMs = CARD_TIMEOUT_MS,
                    expectedUidHex = cardUid.ifBlank { null },
                )
            }

            val writeError = cardOutcome.exceptionOrNull()
            if (writeError != null) {
                // ⛔ Kartu gagal ditulis ⇒ jangan sentuh server.
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.ERROR_CRC_ERROR,
                    message = "Gagal menulis ke kartu: ${writeError.message}. " +
                        "Server tidak disentuh agar saldo tidak dobel.",
                )
                return@launch
            }

            // ── Langkah 2: KONFIRMASI SERVER (sesudah kartu-written) ────
            val request = TopupConfirmRequest(
                approvalCode = current.approvalCode,
                cardNumber = current.cardNumber,
                tid = tid,
                reffNo = current.reffNo,
                paymentMethod = paymentMethod,
            )

            when (val result = repository.topupConfirm(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    // ⭐ Saldo kartu = sumber kebenaran. Kalau server kirim
                    //   angka berbeda, tampilkan yang dari KARTU.
                    val cardBalance = cardOutcome.getOrNull()?.balance
                    _state.value = LoketFlow.onTopupConfirmed(
                        cardNumber = d.cardNumber.ifBlank { current.cardNumber },
                        amount = current.amount,
                        lastBalance = cardBalance
                            ?: d.lastBalance.toIntOrNull()
                            ?: 0,
                        reffNo = d.reffNo.ifBlank { current.reffNo },
                    )
                }

                is LoketResult.Failure ->
                    // ⚠️ Kartu SUDAH berisi saldo baru ⇒ server tinggal
                    //   melakukan sinkronisasi ulang (tidak boleh rollback
                    //   kartu di sini).
                    _state.value = LoketFlow.onError(
                        Operation.TOPUP_CONFIRM, result.code, result.message,
                    )
            }
        }
    }

    /** ⭐ Potong saldo (mis. pembelian tiket di loket). */
    fun deduct(amount: Int, reffNo: String) {
        _state.value = LoketState.LoadingAmounts

        viewModelScope.launch {
            val request = DeductPrepaidRequest(
                amount = amount.toString(),
                cardNumber = _cardNumber.value,
                mid = mid,
                tid = tid,
                reffNo = reffNo,
            )

            when (val result = repository.deduct(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    _state.value = LoketFlow.onDeducted(
                        cardNumber = d.cardNumber.ifBlank { _cardNumber.value },
                        amount = amount,
                        lastBalance = d.lastBalance.toIntOrNull() ?: 0,
                        reffNo = d.reffNo,
                    )
                }

                is LoketResult.Failure ->
                    _state.value = LoketFlow.onError(
                        Operation.DEDUCT, result.code, result.message,
                    )
            }
        }
    }

    /** ⭐ Kembalikan saldo. */
    fun refund(amount: Int, reffNo: String) {
        _state.value = LoketState.LoadingAmounts

        viewModelScope.launch {
            val request = RefundPrepaidRequest(
                amount = amount.toString(),
                cardNumber = _cardNumber.value,
                mid = mid,
                tid = tid,
                reffNo = reffNo,
            )

            when (val result = repository.refund(request)) {
                is LoketResult.Success -> {
                    // ⭐ Response refund = `{ "amounts": [...] }` (list nilai
                    //   yang dikembalikan). Tidak ada last_balance/reff_no.
                    val refunded = result.data.amounts.firstOrNull() ?: amount
                    _state.value = LoketFlow.onRefunded(
                        cardNumber = _cardNumber.value,
                        amount = refunded,
                        reffNo = reffNo,
                    )
                }

                is LoketResult.Failure ->
                    _state.value = LoketFlow.onError(
                        Operation.REFUND, result.code, result.message,
                    )
            }
        }
    }

    /** ⭐ Kembali ke daftar nominal (transaksi selesai). */
    fun reset() {
        _cardNumber.value = ""
        cardUid = ""
        loadAmounts()
    }

    companion object {
        /** Tag log untuk ViewModel LOKET. */
        const val TAG = "LoketViewModel"

        /** Timeout pencarian/pembacaan kartu (ms). */
        const val CARD_TIMEOUT_MS = 8000

        /**
         * ⭐⭐⭐ Jeda diam sebelum validasi kartu ke server (ms).
         *
         * ⭐ Tanpa debounce, tiap ketikan memicu 1 request validasi ke server
         * dan respons error bisa me-reset field ⇒ nomor kartu korup.
         */
        const val CARD_VALIDATE_DEBOUNCE_MS = 600L
    }
}
