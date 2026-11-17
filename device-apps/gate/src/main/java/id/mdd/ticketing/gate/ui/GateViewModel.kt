package id.mdd.ticketing.gate.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.gate.data.GateRepository
import id.mdd.ticketing.gate.data.GateResult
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
}
