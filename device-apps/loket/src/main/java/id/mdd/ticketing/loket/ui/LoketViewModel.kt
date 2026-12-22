package id.mdd.ticketing.loket.ui

import android.util.Log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.loket.data.LoketResult
import id.mdd.ticketing.loket.domain.LoketCardCoordinator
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
import id.mdd.ticketing.shared.gate.KeyReadinessGate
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
    // ⭐⭐⭐ WAJIB diisi operator (design doc 22 Des 2026, D5).
    //
    // `username` adalah JEJAK AUDIT — middleware `vendor.device` menolak
    // request tanpa `username` (HTTP 401). Default lama "cashier" membuat
    // SEMUA top-up/deduct tercatat sebagai "cashier" ⇒ tak bisa ditelusuri
    // ke orang.
    //
    // ⭐ Tidak ada default ⇒ WAJIB diisi pemanggil ⇒ bug "lupa kirim
    //   username" ketahuan saat compile, bukan saat produksi.
    private val username: String,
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
    private val keyReadiness: KeyReadinessGate? = null,
    /** Sumber konfigurasi device (shared key, token, SN) untuk key ceremony. */
    private val deviceSettingsProvider: () -> DeviceSettings? = { null },
) : ViewModel() {

    /**
     * ⭐ Fail-closed: `username` wajib ada.
     *
     * Mengembalikan pesan error kalau kosong (null = lanjut).
     */
    private fun usernameGuardError(): String? = when {
        username.isBlank() ->
            "Nama operator wajib diisi — dipakai untuk jejak audit transaksi."
        else -> null
    }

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
     * ⭐⭐⭐ `kode_gate` milik terminal ini (dari server, `dolan/v1/gate/sync`).
     *
     * `0` = belum diketahui (sync belum selesai / gagal) ATAU ambigu.
     * Lihat [_kodeGateKnown] untuk membedakan keduanya.
     */
    private val _kodeGate = MutableStateFlow(0)
    val kodeGate: StateFlow<Int> = _kodeGate.asStateFlow()

    /**
     * ⭐⭐⭐ True kalau sync gate **berhasil** ⇒ `_kodeGate` trustworthy.
     *
     * ⚠️ Kenapa perlu dibedakan:
     *  - sync **berhasil** & `kode_gate` = 0 ⇒ server memang bilang terminal
     *    ini ambigu/tak ada mapping ⇒ **fail-closed** di device, pesan jelas.
     *  - sync **gagal** (jaringan) ⇒ kita tidak tahu apa pun. Memblokir di
     *    sini = membuat mode gagal yang baru, padahal server sudah
     *    fail-closed sendiri (auto-resolve kalau tepat 1 mapping, tolak
     *    1025 kalau ambigu). Jadi **jangan** blokir — biarkan server yang
     *    memutuskan.
     */
    private val _kodeGateKnown = MutableStateFlow(false)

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

    /**
     * ⭐⭐⭐ UID kartu yang **benar-benar terbaca dari reader** (hasil tap).
     *
     * ⭐ **BUG LOKET 21 Des 2026 — "Kartu tidak ditemukan" (65488).**
     * UID hasil tap ini dipakai untuk registrasi **tanpa** membaca kartu
     * lagi. Sebelumnya registrasi selalu baca ulang ⇒ operator sudah
     * melepas kartu ⇒ `findCard()` null ⇒ 65488 (kartu "tidak ditemukan")
     * padahal kartu-nya **baru saja** terbaca.
     *
     * ⭐ Fail-closed tetap terjaga: `scannedUid` **hanya** terisi kalau
     * kartu dibaca dari reader. Nomor kartu yang **diketik** manual ⇒
     * `scannedUid` kosong ⇒ registrasi tetap wajib baca kartu fisik.
     */
    var scannedUid: String = ""
        private set

    init {
        loadAmounts()
        loadKodeGate()
    }

    /**
     * ⭐⭐⭐ MUAT `kode_gate` DARI SERVER (fix 22 Des 2026).
     *
     * `kode_gate` = kode wahana yang dipetakan ke terminal ini. Ambil dari
     * `dolan/v1/gate/sync` (`data.kode_gate`) — **BUKAN hardcode**:
     * kalau admin memetakan wahana ke terminal, nilainya berubah dan
     * hardcode akan salah ⇒ saldo masuk bucket keliru.
     *
     * ⚠️ Nilai `0` = ambigu / belum ada mapping ⇒ **fail-closed**: top-up
     * ditolak dengan pesan jelas, bukan menebak bucket.
     */
    private fun loadKodeGate() {
        viewModelScope.launch {
            when (val result = repository.fetchKodeGate(tid)) {
                is LoketResult.Success -> {
                    _kodeGate.value = result.data
                    _kodeGateKnown.value = true
                }
                is LoketResult.Failure -> {
                    // ⭐ Gagal sync TIDAK memblokir flow — server yang fail-closed.
                    // Log.w("LoketViewModel", "Gagal muat kode_gate: ${result.message}")
                }
            }
        }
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
        // ⭐ Nomor diketik manual ⇒ TIDAK ada UID dari reader ⇒ registrasi
        //   tetap wajib baca kartu fisik (fail-closed).
        scannedUid = ""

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
            validateCardNow(number, "")
        }
    }

    /**
     * ⭐ Validasi kartu ke server (dipanggil setelah debounce, atau langsung
     * dari reader NFC yang sudah memberi nomor lengkap).
     *
     * ⭐⭐⭐ `tid` + `username` ikut dikirim (bug 401, 19 Des 2026): endpoint
     * `POST /api/v1/card-validation` dilindungi middleware `vendor.device`
     * yang mewajibkan identitas perangkat. Tanpa keduanya ⇒ HTTP 401 ⇒
     * kartu tidak pernah bisa divalidasi (bukti di tablet: reader baca UID
     * `DBA7FD9F` dengan sukses, server tetap 401).
     *
     * ⭐ `uid` = UID hex hasil baca reader ("" kalau kasir mengetik nomor).
     * Arsitektur kartu token UID: identitas kartu = UID ⇒ UID ikut dikirim
     * supaya kartu yang terdaftar hanya by UID tetap ditemukan server.
     */
    private suspend fun validateCardNow(number: String, uid: String) {
        // ⭐⭐⭐ FAIL-CLOSED: username wajib ada (jejak audit).
        usernameGuardError()?.let { reason ->
            _state.value = LoketFlow.onError(
                Operation.VALIDATE_CARD,
                code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                message = reason,
            )
            return
        }

        when (val result = repository.validateCard(number, uid, tid, username)) {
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
        // ⭐ UID hasil tap reader ⇒ dipakai registrasi tanpa baca ulang.
        scannedUid = uid
        validateJob?.cancel()

        viewModelScope.launch {
            // ⭐ UID ikut dikirim — identitas kartu di arsitektur token UID.
            validateCardNow(number, uid)
        }
    }

    /**
     * ⭐⭐⭐ DAFTARKAN KARTU (device LOKET).
     *
     * ⭐ URUTAN (arsitektur kartu token UID, K-C):
     * ```
     * 1) coordinator.registerCard()  → BACA UID saja (tanpa aktivasi, tanpa write)
     * 2) repository.registerCard()    → daftarkan UID ke server
     * 3) validateCardNow()            → kartu jadi "terdaftar" (isExists=true)
     * ```
     * ⭐ **Tidak ada aktivasi kartu fisik.** Kartu hanya token identitas
     *   pasif. Persona (`reg_db` / `card_type` / `card_expirity`) diisi
     *   **server** saat registrasi, bukan dibaca dari kartu.
     * ⚠️ Kalau baca UID GAGAL ⇒ **server TIDAK boleh dipanggil**.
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
            // 1) Baca UID (fail-closed di dalam coordinator).
            val outcome = try {
                // ⭐⭐⭐ Pakai UID hasil tap (kalau ada) ⇒ TIDAK baca kartu
                // lagi ⇒ kartu yang sudah dilepas operator tidak bikin
                // gagal 65488. Tanpa UID tap ⇒ tetap baca kartu fisik.
                coord.registerCard(
                    cardNumber = current.cardNumber,
                    knownUidHex = scannedUid,
                )
            } catch (e: CardException) {
                _registeringCard.value = false
                _state.value = LoketFlow.onError(
                    Operation.REGISTER_CARD,
                    e.ticketingCode,
                    e.message ?: "Pembacaan UID kartu gagal.",
                )
                return@launch
            }

            if (outcome == null) {
                _registeringCard.value = false
                _state.value = LoketFlow.onError(
                    Operation.REGISTER_CARD,
                    TicketingCode.ERROR_UNKNOWN,
                    "Kartu tidak terbaca — kartu tidak didaftarkan.",
                )
                return@launch
            }

            // 2) Daftar ke server (merchant di server = merchant terminal).
            //
            // ⭐⭐⭐ PERSONA TIDAK lagi dibaca dari kartu (arsitektur kartu
            // token UID, K-C). `reg_db` / `card_type` / `card_expirity`
            // diisi **server** saat registrasi (lihat backend
            // `CardRegistrationService`) ⇒ proteksi expiry di server tetap
            // AKTIF tanpa perlu baca kartu.
            //
            // ⚠️ kolom persona dikirim kosong ⇒ backend memakai default
            //    server (+1 tahun, card_type 3, reg_db epoch).

            // ⭐⭐⭐ FAIL-CLOSED: exception apa pun di tahap ini ⇒ **error bisnis**,
            //    BUKAN crash app. Bukti: 16 Des 2026 `NoClassDefFoundError`
            //    (`java.time.Instant`, API 26+ vs tablet API 25) fatally menutup
            //    app saat registrasi.
            try {
                when (val result = repository.registerCard(
                    tid = tid,
                    cardUid = outcome.cardUidHex,
                    cardNumber = outcome.cardNumber.ifBlank { current.cardNumber },
                    // ⭐ Kosong ⇒ server yang mengisi default persona (K-C).
                    regDb = "",
                    cardType = null,
                    cardExpirity = "",
                )) {
                    is LoketResult.Success -> {
                        // 3) Validasi ulang ⇒ kartu sekarang isExists=true.
                        _cardNumber.value = current.cardNumber
                        validateCardNow(current.cardNumber, outcome.cardUidHex)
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
                // ⭐ WAJIB — kode wahana milik terminal ini (dari server).
                // Tanpa ini server hanya bisa auto-resolve kalau terminal
                // punya tepat 1 mapping; >1 ⇒ ditolak code 1025.
                kodeGate = _kodeGate.value,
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
     * ⭐⭐⭐ ARSITEKTUR KARTU TOKEN UID (K-C) — **SERVER YANG OTORITATIF**:
     * ```
     * 1. Konfirmasi ke server (POST /topup-confirm)
     * 2. Saldo berubah di SERVER (bucket gate terminal)
     * ```
     *
     * ⭐ **Kartu tidak pernah ditulis.** Tidak ada value block, tidak ada
     *   increment counter, tidak ada top-up fisik. Kartu hanya membawa
     *   UID sebagai pengenal.
     *
     * ⭐ Konsekuensi: kartu **tidak** bisa "kehilangan" saldo — saldo
     *   ada di server. Rollback/refund ⇒ kembali ke server, bukan kartu.
     *
     * ⭐ Fail-closed: kalau server tak terjangkau ⇒ top-up **ditolak**
     *   (tidak ada pencatatan parsial).
     */
    fun confirmTopup(paymentMethod: String = "cash") {
        val current = _state.value as? LoketState.TopupAwaitingConfirm ?: return
        if (!LoketFlow.canConfirmTopup(current)) return

        viewModelScope.launch {
            // ⭐⭐⭐ FAIL-CLOSED: username wajib ada (jejak audit).
            usernameGuardError()?.let { reason ->
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = reason,
                )
                return@launch
            }

            // ── ⭐⭐⭐ FAIL-CLOSED: kode wahana harus pasti ────────────────
            //
            // Hanya berlaku kalau sync gate SUDAH BERHASIL dan hasilnya 0
            // (terminal ambigu / tak ada mapping). Kalau sync GAGAL, kita
            // tidak tahu apa pun — biarkan server yang fail-closed (dia
            // auto-resolve kalau tepat 1 mapping, tolak 1025 kalau ambigu).
            if (_kodeGateKnown.value && _kodeGate.value <= 0) {
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = "Belum ada wahana yang dipetakan untuk terminal ini. "
                        + "Minta admin memetakan wahana di menu Terminal & Gate.",
                )
                return@launch
            }

            // ── ⭐⭐⭐ FAIL-CLOSED: kunci perangkat harus terverifikasi ──
            //
            // Dicek SEBELUM server disentuh.
            if (!ensureKeyReady()) {
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = keyReadiness?.state?.value?.message
                        ?: "Kunci perangkat belum terverifikasi — top-up dibatalkan.",
                )
                return@launch
            }

            // ── ⭐⭐⭐ GUARD `approval_code` (fix 22 Des 2026) ─────────────
            //
            // Server mewajibkan `approval_code` dari inquiry (kontrak berurutan:
            // inquiry → confirm). Tanpa ini server balas code 1025
            // ("approvalCode wajib diisi"). Lebih baik ditolak di device
            // dengan pesan yang bisa dimengerti kasir.
            if (current.approvalCode.isBlank()) {
                _state.value = LoketFlow.onError(
                    Operation.TOPUP_CONFIRM,
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = "Inquiry top-up belum berhasil. Coba ulangi inquiry.",
                )
                return@launch
            }

            // ── Konfirmasi ke SERVER (tidak ada tulis kartu) ────────────
            val request = TopupConfirmRequest(
                approvalCode = current.approvalCode,
                cardNumber = current.cardNumber,
                tid = tid,
                // ⭐⭐⭐ WAJIB — middleware `vendor.device` menolak tanpa
                // `username` dengan HTTP 401 ⇒ top-up mustahil sukses.
                username = username,
                reffNo = current.reffNo,
                paymentMethod = paymentMethod,
            )

            when (val result = repository.topupConfirm(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    // ⭐ Saldo otoritatif = dari server.
                    _state.value = LoketFlow.onTopupConfirmed(
                        cardNumber = d.cardNumber.ifBlank { current.cardNumber },
                        amount = current.amount,
                        lastBalance = d.lastBalance.toIntOrNull() ?: 0,
                        reffNo = d.reffNo.ifBlank { current.reffNo },
                    )
                }

                is LoketResult.Failure ->
                    // ⚠️ Server yang menolak ⇒ saldo TIDAK berubah.
                    //    Tidak ada jalur tulis kartu yang perlu di-rollback.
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
            // ⭐⭐⭐ FAIL-CLOSED: username wajib ada (jejak audit).
            //   Tanpa ini, request ditolak `vendor.device` dengan HTTP 401.
            usernameGuardError()?.let { reason ->
                _state.value = LoketFlow.onError(
                    Operation.DEDUCT,
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = reason,
                )
                return@launch
            }

            // ── ⭐⭐⭐ FAIL-CLOSED: kode wahana harus pasti ────────────────
            //
            // Sama seperti top-up: hanya kalau sync gate SUDAH BERHASIL dan
            // hasilnya 0 (terminal ambigu). Kalau sync GAGAL ⇒ biarkan
            // server yang memutuskan (fail-closed di sisi server).
            if (_kodeGateKnown.value && _kodeGate.value <= 0) {
                _state.value = LoketFlow.onError(
                    Operation.DEDUCT,
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = "Belum ada wahana yang dipetakan untuk terminal ini. "
                        + "Minta admin memetakan wahana di menu Terminal & Gate.",
                )
                return@launch
            }

            val request = DeductPrepaidRequest(
                amount = amount.toString(),
                cardNumber = _cardNumber.value,
                mid = mid,
                tid = tid,
                // ⭐⭐⭐ WAJIB — middleware `vendor.device` menolak tanpa
                // `username` dengan HTTP 401 ⇒ potong saldo mustahil sukses.
                username = username,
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
        scannedUid = ""
        loadAmounts()
    }

    companion object {
        /** Tag log untuk ViewModel LOKET. */
        const val TAG = "LoketViewModel"


        /**
         * ⭐⭐⭐ Jeda diam sebelum validasi kartu ke server (ms).
         *
         * ⭐ Tanpa debounce, tiap ketikan memicu 1 request validasi ke server
         * dan respons error bisa me-reset field ⇒ nomor kartu korup.
         */
        const val CARD_VALIDATE_DEBOUNCE_MS = 600L
    }
}
