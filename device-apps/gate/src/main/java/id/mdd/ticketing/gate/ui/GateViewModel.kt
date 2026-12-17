package id.mdd.ticketing.gate.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.data.GateResult
import id.mdd.ticketing.gate.domain.CardGateState
import id.mdd.ticketing.gate.domain.GateCardCoordinator
import id.mdd.ticketing.gate.domain.GateDeductSync
import id.mdd.ticketing.gate.domain.GateDeductSyncPolicy
import id.mdd.ticketing.gate.domain.GateFlow
import id.mdd.ticketing.gate.domain.GateState
import id.mdd.ticketing.gate.domain.Operation
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.DeviceKeyReadiness
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.KeyReadinessState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ⭐ ViewModel alur gerbang.
 *
 * Meng-driving [GateFlow] (state machine murni) dengan I/O repository.
 */
class GateViewModel(
    private val repository: GateRepository,
    private val terminal: String,
    /**
     * ⭐⭐⭐ KOORDINATOR KARTU — jalur **tap kartu** di gerbang.
     *
     * Nullable supaya unit test & mode tiket-QR-only tetap jalan.
     * Kalau `null`, tap kartu tidak boleh diklaim berhasil (fail-closed).
     */
    private val cardCoordinator: GateCardCoordinator? = null,
    /**
     * ⭐⭐⭐ PENYINKRON DEDUCT — melapor potong saldo ke server.
     *
     * ⭐ Kenapa wajib: `GateCardCoordinator` hanya memotong di **kartu
     * fisik**. Tanpa penyinkron, `cards.balance_cached` di server tidak
     * pernah sinkron ⇒ laporan pendapatan kartu selalu salah.
     *
     * Nullable supaya unit test & mode tiket-QR-only tetap jalan.
     * Kalau `null`, tap kartu **tetap boleh** memotong di kartu (palang
     * tidak boleh bergantung server) — tapi sync server dilewati.
     */
    private val deductSync: GateDeductSync? = null,
    /**
     * ⭐ Generator `reff_no` idempoten per tap (timestamp + UID).
     * Default: `System.currentTimeMillis()` — cukup unik untuk satu device.
     */
    private val reffNoFactory: (String) -> String = { uid ->
        "GATE-${System.currentTimeMillis()}-${uid.takeLast(6).uppercase()}"
    },
    /**
     * ⭐⭐⭐ PENAGA KUNCI PERANGKAT — fail-closed.
     *
     * Nullable supaya unit test & mode tiket-QR-only tetap jalan.
     * Kalau `null` ⇒ **tap kartu ditolak** (fail-closed), bukan diteruskan.
     */
    private val keyReadiness: DeviceKeyReadiness? = null,
    /**
     * Sumber konfigurasi device (shared key, token, SN) untuk key ceremony.
     * Mengembalikan `null` kalau device belum diprovisioning.
     */
    private val deviceSettingsProvider: () -> DeviceSettings? = { null },
    /**
     * ⭐⭐⭐ PENYIMPAN HARGA GATE — cache lokal device.
     *
     * Harga gerbang diambil dari master server (`gate/sync`) lalu
     * disimpan supaya gerbang **tetap bisa menolak/memotong offline**.
     *
     * Default `{}` ⇒ tidak menyimpan apa pun (aman untuk unit test &
     * mode tiket-QR-only).
     */
    private val feeSaver: (Int) -> Unit = {},
    /**
     * ⭐⭐⭐ FASE 7 — PENYIMPAN FEE **PER GATE**.
     *
     * Server kirim `gate_fees[]` (harga tiap `kode_gate`). Device menyimpan
     * tiap harga di cache lokalnya ⇒ gerbang offline tetap tahu harga
     * wahana yang benar (bukan harga produk pertama).
     */
    private val feePerGateSaver: (Int, Int) -> Unit = { _, _ -> },
    /**
     * ⭐⭐⭐ FASE 7 — pencatat gate aktif device (dari sync `kode_gate`).
     *
     * Dipakai device untuk memilih fee saat potong saldo.
     */
    private val activeGateSetter: (Int) -> Unit = {},
) : ViewModel() {

    private val _state = MutableStateFlow<GateState>(GateState.Idle)
    val state: StateFlow<GateState> = _state.asStateFlow()

    /**
     * ⭐⭐⭐ FASE 7 — gate yang dilayani device ini (`kode_gate`).
     *
     * 0 = belum diketahui / ambigu. Dipakai UI (pita "GATE N") + pemilihan
     * fee saat potong saldo.
     */
    private val _kodeGate = MutableStateFlow(0)
    val kodeGate: StateFlow<Int> = _kodeGate.asStateFlow()

    /**
     * ⭐⭐⭐ Status kesiapan kunci perangkat — ditampilkan di UI.
     *
     * Gate **tidak boleh** membuka palang sebelum status ini
     * [KeyReadinessState.isVerified].
     */
    val keyState: StateFlow<KeyReadinessState> =
        keyReadiness?.state ?: MutableStateFlow(KeyReadinessState())

    /**
     * ⭐⭐⭐ Periksa & (kalau perlu) perbarui kesiapan kunci.
     *
     * - Sudah terverifikasi ⇒ **tidak ada panggilan jaringan** (aman offline).
     * - Belum terverifikasi ⇒ jalankan key ceremony + cek parity.
     *
     * @return true kalau perangkat boleh beroperasi.
     */
    suspend fun ensureKeyReady(): Boolean {
        val readiness = keyReadiness ?: return false
        if (readiness.isVerified) return true

        val settings = deviceSettingsProvider() ?: return false
        return readiness.verify(settings).isVerified
    }

    /**
     * ⭐⭐⭐ Verifikasi kunci saat aplikasi dibuka (status awal untuk UI).
     */
    fun refreshKeyReadiness() {
        viewModelScope.launch {
            ensureKeyReady()
        }
    }

    /**
     * ⭐⭐⭐ SINKRON HARGA GATE DARI MASTER SERVER.
     *
     * Tanpa ini, `GateFeeCache.fee` = 0 forever ⇒ coordinator menolak
     * semua tap (fail-closed fee-0, lihat `GateCardCoordinator`).
     *
     * Aturan:
     * - Harga **> 0** ⇒ disimpan ke cache device.
     * - Harga **0** / server gagal ⇒ **cache lama dipertahankan**
     *   (jangan timpa 0 — harga "belum diketahui" ≠ "gratis").
     *
     * Kegagalan tidak melempar — gerbang tetap jalan dengan harga cache.
     */
    fun refreshMasterFee() {
        viewModelScope.launch {
            when (val result = repository.sync(GateSyncRequest(terminal = terminal))) {
                is GateResult.Success -> {
                    val price = result.data.productPrice
                    if (price > 0) {
                        feeSaver(price)
                    }

                    // ⭐ FASE 7 — simpan harga PER GATE (tiap wahana bedah).
                    result.data.gateFees.forEach { fee ->
                        if (fee.price > 0) {
                            feePerGateSaver(fee.kodeGate, fee.price)
                        }
                    }

                    // ⭐ FASE 7 — gate milik terminal ini (0 = ambigu).
                    _kodeGate.value = result.data.kodeGate
                    activeGateSetter(result.data.kodeGate)
                }
                is GateResult.Failure -> {
                    // Biarkan harga lama — harga 0 akan menolak semua tap.
                }
            }
        }
    }

    /** Tiket terakhir yang sukses redeemed — dipakai untuk `exit`. */
    private var activeTicket: String? = null

    /**
     * ⭐ Tiket di-scan.
     *
     * Flow: inquiry → (kalau ticket punya akses) redeem.
     */
    fun onTicketScanned(ticketNo: String) {
        if (!GateFlow.canScanNext(_state.value)) {
            // ⭐ Masih menunggu exit tiket sebelumnya.
            return
        }

        _state.value = GateState.Busy(Operation.INQUIRY)

        viewModelScope.launch {
            when (val result = repository.inquiry(ticketNo, terminal)) {
                is GateResult.Success -> {
                    val data = result.data
                    _state.value = GateFlow.onInquirySuccess(
                        ticketNo = data.ticketNo.ifBlank { ticketNo },
                        terminal = data.terminal.ifBlank { terminal },
                        expiredAt = data.expiredAt,
                    )

                    // ⭐ Lanjut otomatis ke redeem — flow gate: inquiry lalu redeem.
                    redeem(ticketNo)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /** Tukar tiket (dipanggil otomatis setelah inquiry sukses). */
    private fun redeem(ticketNo: String) {
        _state.value = GateState.Busy(Operation.REDEEM)

        viewModelScope.launch {
            when (val result = repository.redeem(ticketNo, terminal)) {
                is GateResult.Success -> {
                    activeTicket = ticketNo
                    _state.value = GateFlow.onRedeemSuccess(ticketNo, terminal)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /**
     * ⭐ Sensor detect melewati gerbang → catat exit.
     */
    fun onExitDetected() {
        val ticketNo = activeTicket ?: return

        _state.value = GateState.Busy(Operation.EXIT)

        viewModelScope.launch {
            when (val result = repository.exit(ticketNo, terminal)) {
                is GateResult.Success -> {
                    activeTicket = null
                    _state.value = GateFlow.onExitSuccess(ticketNo)
                }

                is GateResult.Failure -> {
                    _state.value = GateFlow.onError(_state.value, result.code, result.message)
                }
            }
        }
    }

    /** ⭐ Kembali ke idle (setelah operator menutup pesan). */
    fun reset() {
        if (GateFlow.canScanNext(_state.value)) {
            _state.value = GateState.Idle
        }
    }

    // ── JALUR KARTU ───────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ TAP KARTU DI GERBANG — alur yang Aji minta.
     *
     * ```
     * 1. kartu ditap
     * 2. baca kartu (UID, saldo, counter)
     * 3. cek saldo >= biaya gate
     * 4. ⭐ POTONG di kartu   ← value block ditulis
     * 5. buka palang
     * 6. catat lokal (antrean)
     * 7. sync ke server (async, boleh offline)
     * ```
     *
     * ⭐ **Palang TIDAK menunggu server** — ditentukan oleh sukses di kartu.
     *
     * @param expectedUidHex UID yang diharapkan (dari server). Null = tanpa cek.
     * @param timeoutMs timeout pencarian & operasi kartu.
     */
    fun onCardTapped(expectedUidHex: String? = null, timeoutMs: Int = 8000) {
        val coordinatorRef = cardCoordinator

        // ⛔ Tanpa coordinator ⇒ tap kartu tidak boleh diklaim berhasil.
        if (coordinatorRef == null) {
            _state.value = GateState.Error(
                code = -1,
                message = "Reader kartu tidak siap — tap kartu tidak diproses.",
                operation = Operation.CARD_TAP,
            )
            return
        }

        viewModelScope.launch {
            // ⭐⭐⭐ FAIL-CLOSED: kunci perangkat harus terverifikasi DULU.
            //
            // Dicek sebelum kartu disentuh — jadi tidak ada baca saldo,
            // tidak ada potong saldo, tidak ada buka palang kalau kunci
            // belum terverifikasi.
            if (!ensureKeyReady()) {
                _state.value = GateState.Error(
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = keyReadiness?.state?.value?.message
                        ?: "Kunci perangkat belum terverifikasi — tap kartu ditolak.",
                    operation = Operation.CARD_TAP,
                )
                return@launch
            }

            val outcome = runCatching {
                coordinatorRef.processTap(
                    timeoutMs = timeoutMs,
                    expectedUidHex = expectedUidHex,
                )
            }

            val tap = outcome.getOrElse { e ->
                _state.value = GateState.Error(
                    code = -1,
                    message = "Gagal memproses kartu: ${e.message}",
                    operation = Operation.CARD_TAP,
                )
                return@launch
            }

            _state.value = when (val s = tap.state) {
                is CardGateState.Deducted -> {
                    // ⭐⭐⭐ LAPOR KE SERVER — setelah potong di kartu sukses.
                    //
                    // ⚠️ Palang sudah terbuka & saldo sudah terpotong ⇒
                    //   kegagalan sync TIDAK boleh membatalkan hasil tap.
                    //   Sync dijalankan di dalam coroutine yang sama tapi
                    //   hasilnya hanya memengaruhi antrean, bukan state UI.
                    syncDeductToServer(tap)

                    GateFlow.onCardTapSuccess(
                        balanceAfter = tap.balanceAfter ?: 0,
                    )
                }

                is CardGateState.RolledBack -> GateState.Error(
                    code = -1,
                    message = "Palang gagal, saldo dikembalikan ke kartu.",
                    operation = Operation.CARD_TAP,
                )

                is CardGateState.Error -> GateState.Error(
                    code = s.code,
                    message = s.message,
                    operation = Operation.CARD_TAP,
                )

                else -> GateState.Error(
                    code = -1,
                    message = "Saldo kartu tidak cukup untuk biaya gate.",
                    operation = Operation.CARD_TAP,
                )
            }
        }
    }

    /**
     * ⭐⭐⭐ Laporkan potong saldo ke server.
     *
     * ⭐ Aturan:
     *  - Hanya state `Deducted` yang dilaporkan (dicek di policy).
     *  - Kegagalan sync **tidak** melempar & **tidak** mengubah state UI —
     *    kartu sudah terpotong, palang sudah terbuka.
     *  - `reff_no` dihitung SEBELUM request lalu dipakai ulang saat retry.
     */
    private suspend fun syncDeductToServer(tap: GateCardCoordinator.TapOutcome) {
        val sync = deductSync ?: return
        val uid = tap.uidHex.orEmpty()
        if (uid.isBlank()) return

        val reffNo = reffNoFactory(uid)

        // ⭐ `runCatching` — kegagalan sync tidak boleh membatalkan tap.
        val queued = runCatching {
            GateDeductSyncPolicy.reportDeduct(sync, tap, reffNo)
        }.getOrElse { e ->
            android.util.Log.w(
                "GateViewModel",
                "Sync deduct ke server gagal: ${e.javaClass.simpleName}: ${e.message}",
            )
            true
        }

        if (queued) {
            android.util.Log.w(
                "GateViewModel",
                "Deduct belum terkirim ke server (antrean offline) — reffNo=$reffNo",
            )
        }
    }

    companion object {
        /** Timeout operasi kartu di gate (ms). */
        const val CARD_TIMEOUT_MS = 8000
    }
}
