package id.mdd.ticketing.loket.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.loket.data.LoketResult
import id.mdd.ticketing.loket.domain.LoketFlow
import id.mdd.ticketing.loket.domain.LoketState
import id.mdd.ticketing.loket.domain.Operation
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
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
) : ViewModel() {

    private val _state = MutableStateFlow<LoketState>(LoketState.Idle)
    val state: StateFlow<LoketState> = _state.asStateFlow()

    /** Kartu yang sedang dibaca kasir. */
    var cardNumber: String = ""
        private set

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
                is LoketResult.Success ->
                    _state.value = LoketFlow.onAmountsLoaded(result.data.amounts)
                is LoketResult.Failure ->
                    _state.value = LoketFlow.onError(
                        Operation.LOAD_AMOUNTS, result.code, result.message,
                    )
            }
        }
    }

    /**
     * ⭐ Kasir tap / ketik kartu.
     */
    fun onCardRead(number: String, uid: String = "") {
        cardNumber = number
        cardUid = uid

        viewModelScope.launch {
            when (val result = repository.validateCard(number, uid)) {
                is LoketResult.Success -> {
                    val v = result.data
                    _state.value = LoketFlow.onCardValidated(
                        cardNumber = v.cardNumber.ifBlank { number },
                        cardUid = v.cardUid.ifBlank { uid },
                        balance = v.cardDepositAmount.toIntOrNull() ?: 0,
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
                cardNumber = cardNumber,
                tid = tid,
                username = username,
                reffNo = reffNo,
            )

            when (val result = repository.topupInquiry(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    _state.value = LoketFlow.onTopupInquiry(
                        approvalCode = d.approvalCode,
                        cardNumber = d.cardNumber.ifBlank { cardNumber },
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
     */
    fun confirmTopup(paymentMethod: String = "cash") {
        val current = _state.value as? LoketState.TopupAwaitingConfirm ?: return
        if (!LoketFlow.canConfirmTopup(current)) return

        viewModelScope.launch {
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
                    _state.value = LoketFlow.onTopupConfirmed(
                        cardNumber = d.cardNumber.ifBlank { current.cardNumber },
                        amount = current.amount,
                        lastBalance = d.lastBalance.toIntOrNull() ?: 0,
                        reffNo = d.reffNo.ifBlank { current.reffNo },
                    )
                }

                is LoketResult.Failure ->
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
                cardNumber = cardNumber,
                mid = mid,
                tid = tid,
                reffNo = reffNo,
            )

            when (val result = repository.deduct(request)) {
                is LoketResult.Success -> {
                    val d = result.data
                    _state.value = LoketFlow.onDeducted(
                        cardNumber = d.cardNumber.ifBlank { cardNumber },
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
                cardNumber = cardNumber,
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
                        cardNumber = cardNumber,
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
        cardNumber = ""
        cardUid = ""
        loadAmounts()
    }
}
