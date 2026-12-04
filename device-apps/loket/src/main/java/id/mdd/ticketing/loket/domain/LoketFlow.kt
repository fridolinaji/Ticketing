package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.shared.api.TicketingCode

/**
 * ⭐ State machine alur loket (kasir).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * FLOW (dari `Fitur-dan-Alur-Bisnis-Client.md` §4.2):
 * ```
 *   top-up  : inquiry -> amount list -> approval_code -> CONFIRM
 *   deduct  : validasi kartu -> potong saldo
 *   refund  : validasi kartu -> kembalikan saldo
 * ```
 * ─────────────────────────────────────────────────────────────────────────
 *
 * ⭐⭐⭐ ATURAN BISNIS PALING PENTING:
 * **Top-up itu DUA FASE.**
 *  · `inquiry` hanya MENGHITUNG dan mengembalikan `approval_code`.
 *    ⛔ Saldo TIDAK berubah di tahap ini.
 *  · `confirm` baru MENGKREDITKAN saldo.
 *
 * Kalau inquiry ikut kredit, transaksi gagal di tengah akan consequentially
 * menagih pelanggan dua kali. Aturan ini diuji di `LoketFlowTest`.
 */
sealed interface LoketState {

    data object Idle : LoketState

    /** Memuat daftar nominal top-up dari server. */
    data object LoadingAmounts : LoketState

    /** ⭐ Daftar nominal siap — diambil dari server, TIDAK hardcode. */
    data class AmountsLoaded(val amounts: List<Int>) : LoketState

    /** Kartu sudah dibaca & divalidasi. */
    data class CardReady(
        val cardNumber: String,
        val cardUid: String = "",
        val balance: Int = 0,
        val isBlocked: Boolean = false,
        val isSuspect: Boolean = false,
        val isExists: Boolean = true,
    ) : LoketState

    /**
     * ⭐ Fase 1 selesai — ada `approval_code`, saldo BELUM berubah.
     * Menunggu tekan tombol "Konfirmasi".
     */
    data class TopupAwaitingConfirm(
        val approvalCode: String,
        val cardNumber: String,
        val amount: Int,
        val prevBalance: Int,
        val reffNo: String,
    ) : LoketState

    /** ⭐ Fase 2 selesai — saldo SUDAH dikreditkan. */
    data class TopupConfirmed(
        val cardNumber: String,
        val amount: Int,
        val lastBalance: Int,
        val reffNo: String,
    ) : LoketState

    /** Saldo terpotong. */
    data class Deducted(
        val cardNumber: String,
        val amount: Int,
        val lastBalance: Int,
        val reffNo: String,
    ) : LoketState

    /**
     * Saldo dikembalikan.
     *
     * ⭐⭐ Response `refund` dari server hanya berisi `amounts` (list nilai
     * yang dikembalikan) — **TIDAK** ada `last_balance`/`reff_no`.
     * Jadi state ini tidak memuat saldo akhir; kasir perlu validasi ulang
     * kartu untuk melihat saldo baru.
     */
    data class Refunded(
        val cardNumber: String,
        val amount: Int,
        val reffNo: String,
    ) : LoketState

    data class Error(
        val code: Int,
        val message: String,
        val operation: Operation,
    ) : LoketState
}

enum class Operation {
    LOAD_AMOUNTS,
    REGISTER_CARD,
    VALIDATE_CARD,
    TOPUP_INQUIRY,
    TOPUP_CONFIRM,
    DEDUCT,
    REFUND,
}

/**
 * ⭐ Mesin alur loket — deterministik, tanpa side effect.
 */
object LoketFlow {

    // ── daftar nominal ────────────────────────────────────────────────
    fun onAmountsLoaded(amounts: List<Int>): LoketState = LoketState.AmountsLoaded(amounts)

    // ── kartu ─────────────────────────────────────────────────────────
    fun onCardValidated(
        cardNumber: String,
        cardUid: String,
        balance: Int,
        isBlocked: Boolean,
        isSuspect: Boolean,
        isExists: Boolean,
    ): LoketState = LoketState.CardReady(
        cardNumber = cardNumber,
        cardUid = cardUid,
        balance = balance,
        isBlocked = isBlocked,
        isSuspect = isSuspect,
        isExists = isExists,
    )

    /**
     * ⭐⭐⭐ FASE 1 top-up — SALDO BELUM BERUBAH.
     */
    fun onTopupInquiry(
        approvalCode: String,
        cardNumber: String,
        amount: Int,
        prevBalance: Int,
        reffNo: String,
    ): LoketState = LoketState.TopupAwaitingConfirm(
        approvalCode = approvalCode,
        cardNumber = cardNumber,
        amount = amount,
        prevBalance = prevBalance,
        reffNo = reffNo,
    )

    /**
     * ⭐⭐⭐ FASE 2 top-up — SALDO SUDAH BERUBAH.
     */
    fun onTopupConfirmed(
        cardNumber: String,
        amount: Int,
        lastBalance: Int,
        reffNo: String,
    ): LoketState = LoketState.TopupConfirmed(
        cardNumber = cardNumber,
        amount = amount,
        lastBalance = lastBalance,
        reffNo = reffNo,
    )

    fun onDeducted(cardNumber: String, amount: Int, lastBalance: Int, reffNo: String): LoketState =
        LoketState.Deducted(cardNumber, amount, lastBalance, reffNo)

    fun onRefunded(cardNumber: String, amount: Int, reffNo: String): LoketState =
        LoketState.Refunded(cardNumber, amount, reffNo)

    fun onError(operation: Operation, code: Int, message: String): LoketState =
        LoketState.Error(code = code, message = message, operation = operation)

    /**
     * ⭐⭐⭐ APAKAH INQUIRY SUDAH MENGUBAH SALDO?
     *
     * Selalu `false`. Fungsi ini ada supaya aturan "inquiry ≠ kredit"
     * punya SATU sumber kebenaran yang bisa diuji — bukan sekadar
     * diobservasi dari UI.
     */
    fun inquiryCreditsBalance(state: LoketState): Boolean = when (state) {
        is LoketState.TopupAwaitingConfirm -> false
        else -> false
    }

    /**
     * ⭐ Apakah state ini berarti saldo SUDAH berubah?
     */
    fun balanceChanged(state: LoketState): Boolean = when (state) {
        is LoketState.TopupConfirmed, is LoketState.Deducted, is LoketState.Refunded -> true
        else -> false
    }

    /**
     * ⭐ Tombol "Konfirmasi" hanya aktif kalau ada `approval_code`.
     */
    fun canConfirmTopup(state: LoketState): Boolean =
        state is LoketState.TopupAwaitingConfirm && state.approvalCode.isNotBlank()

    /**
     * ⭐ Kartu boleh dipakai untuk transaksi?
     */
    fun isCardUsable(state: LoketState): Boolean {
        val card = state as? LoketState.CardReady ?: return false
        return card.isExists && !card.isBlocked && !card.isSuspect
    }

    /**
     * ⭐ Alasan kartu tidak bisa dipakai (untuk pesan operator).
     */
    fun cardBlockReason(state: LoketState): String {
        val card = state as? LoketState.CardReady ?: return "Kartu belum dibaca"
        return when {
            !card.isExists -> "Kartu tidak terdaftar"
            card.isBlocked -> "Kartu diblokir"
            card.isSuspect -> "Kartu ditandai suspect"
            else -> ""
        }
    }

    /**
     * ⭐ Pesan operator untuk kode bisnis prepaid.
     */
    fun operatorMessage(code: Int): String = when (code) {
        // ⭐⭐ Kode sukses prepaid = `NO_ERROR` (0) — BEDA dari gate (200).
        //    Dua kosakata kode yang berbeda; jangan dicampur.
        TicketingCode.NO_ERROR -> "Berhasil"
        TicketingCode.ERROR_CARD_NOT_FOUND -> "Kartu tidak ditemukan"
        TicketingCode.ERROR_CARD_EXPIRED -> "Kartu kedaluwarsa"
        TicketingCode.ERROR_INSUFFICIENT_FUND -> "Saldo tidak cukup"
        TicketingCode.ERROR_HOST_VALIDATION_FAILED -> "Validasi host gagal"
        TicketingCode.ERROR_CARD_INFO -> "Informasi kartu tidak valid"
        TicketingCode.ERROR_MULTIBINDING -> "Kartu sudah terdaftar di kartu lain"
        TicketingCode.ERROR_BROKEN_CARD -> "Kartu rusak"
        TicketingCode.ERROR_CRC_ERROR -> "Kartu gagal validasi CRC"
        TicketingCode.ERROR_UNKNOWN -> "Terjadi kesalahan di server"
        else -> "Gagal (kode $code)"
    }
}
