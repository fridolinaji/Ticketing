package id.mdd.ticketing.gate.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.data.GateResult
import id.mdd.ticketing.gate.domain.CardGateState
import id.mdd.ticketing.gate.domain.GateCardCoordinator
import id.mdd.ticketing.gate.domain.GateFlow
import id.mdd.ticketing.gate.domain.GateState
import id.mdd.ticketing.gate.domain.Operation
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
) : ViewModel() {

    private val _state = MutableStateFlow<GateState>(GateState.Idle)
    val state: StateFlow<GateState> = _state.asStateFlow()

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
                is CardGateState.Deducted -> GateFlow.onCardTapSuccess(
                    balanceAfter = tap.balanceAfter ?: 0,
                )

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

    companion object {
        /** Timeout operasi kartu di gate (ms). */
        const val CARD_TIMEOUT_MS = 8000
    }
}
