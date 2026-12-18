package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.TicketingCode

/**
 * ⭐ State machine alur gerbang **mode KARTU**.
 *
 * ⭐ Ini melengkapi [GateFlow] (mode QR) dengan jalur kartu, sesuai aturan
 * §1 `Design-Trial-Kartu-End-to-End.md`:
 * ```
 * 1. kartu ditap
 * 2. device baca kartu (UID, saldo, counter)
 * 3. device cek: saldo >= biaya gate?
 * 4. device POTONG di kartu          ← counter++
 * 5. device buka palang
 * 6. device catat LOKAL
 * 7. device sync ke server            ← async, boleh offline
 * ```
 *
 * Tiga aturan turunan:
 *  - **A** palang TIDAK BOLEH terbuka kalau potong saldo gagal
 *  - **B** potong berhasil tapi palang gagal → refund LANGSUNG KE KARTU
 *  - **C** potong harus idempoten (anti tap ganda)
 *
 * ⭐ Murni (tanpa Android) ⇒ bisa diuji penuh tanpa perangkat.
 */
sealed interface CardGateState {

    /** Menunggu tap kartu. */
    data object Idle : CardGateState

    /** Sedang memproses tap (baca kartu, potong, buka palang). */
    data class Busy(val stage: CardStage) : CardGateState

    /** Kartu dibaca, saldo & biaya diketahui — menunggu konfirmasi potong. */
    data class CardRead(
        val uidHex: String,
        val balanceBefore: Int,
        val fee: Int,
        val counter: Int,
    ) : CardGateState {
        /** Saldo setelah potong. */
        val balanceAfter: Int get() = balanceBefore - fee
    }

    /** ⭐ Saldo TIDAK cukup ⇒ palang tidak boleh dibuka. */
    data class InsufficientFund(
        val uidHex: String,
        val balance: Int,
        val fee: Int,
    ) : CardGateState

    /** Saldo terpotong, palang dibuka. */
    data class Deducted(
        val uidHex: String,
        val balanceBefore: Int,
        val balanceAfter: Int,
        val fee: Int,
        val counter: Int,
    ) : CardGateState

    /** ⭐ Potong berhasil tapi palang GAGAL ⇒ perlu rollback ke kartu. */
    data class BarrierFailed(
        val uidHex: String,
        val balanceBefore: Int,
        val deducted: Int,
    ) : CardGateState

    /** ⭐ Rollback selesai — saldo kembali penuh ke kartu. */
    data class RolledBack(
        val uidHex: String,
        val restoredBalance: Int,
    ) : CardGateState

    /** Error. */
    data class Error(val code: Int, val message: String, val stage: CardStage) : CardGateState
}

/** Tahapan pemrosesan tap kartu. */
enum class CardStage {
    /** Mencari & membaca kartu. */
    READ,

    /** Memotong saldo dari kartu. */
    DEDUCT,

    /** Membuka palang. */
    BARRIER,

    /** Mencatat transaksi lokal. */
    RECORD,

    /**
     * ⭐⭐⭐ Menunggu jawaban server (deduct / inquiry / rollback).
     *
     * ⭐ Mikroskopi arsitektur kartu token UID (K-C): server yang otoritatif
     * atas saldo, jadi device HARUS menunggu jawaban server. Nilai ini
     * menggantikan `RECORD` (mencatat transaksi lokal) yang sudah dihapus
     * karena device tidak lagi mencatat apa pun ke kartu.
     */
    SYNC,

    /** Mengembalikan saldo ke kartu (rollback). */
    ROLLBACK,

    /**
     * ⭐⭐⭐ Gerbang **ditolak** karena kunci perangkat belum terverifikasi.
     *
     * Tahap ini ada **sebelum** kartu disentuh sama sekali — tidak ada
     * baca saldo, tidak ada potong saldo, tidak ada palang.
     */
    DEVICE_KEY,
}

/**
 * ⭐ Mesin alur gerbang mode KARTU — deterministik, tanpa side effect.
 */
object CardGateFlow {

    /**
     * State setelah kartu berhasil dibaca.
     *
     * ⭐ Aturan A terpasang di sini: bila saldo < biaya ⇒ state
     * [CardGateState.InsufficientFund], dan [canOpenBarrier] akan `false`
     * ⇒ palang **tidak bisa** dibuka.
     */
    fun onCardRead(
        uidHex: String,
        balance: Int,
        fee: Int,
        counter: Int,
    ): CardGateState = if (balance < fee) {
        CardGateState.InsufficientFund(uidHex = uidHex, balance = balance, fee = fee)
    } else {
        CardGateState.CardRead(
            uidHex = uidHex,
            balanceBefore = balance,
            fee = fee,
            counter = counter,
        )
    }

    /**
     * State setelah potong saldo di kartu berhasil.
     */
    fun onDeductSuccess(state: CardGateState.CardRead): CardGateState =
        CardGateState.Deducted(
            uidHex = state.uidHex,
            balanceBefore = state.balanceBefore,
            balanceAfter = state.balanceAfter,
            fee = state.fee,
            counter = state.counter + 1,
        )

    /**
     * State setelah palang GAGAL dibuka ⇒ perlu rollback.
     *
     * ⭐ Aturan B.
     */
    fun onBarrierFailed(state: CardGateState.Deducted): CardGateState =
        CardGateState.BarrierFailed(
            uidHex = state.uidHex,
            balanceBefore = state.balanceBefore,
            deducted = state.fee,
        )

    /**
     * State setelah rollback (saldo dikembalikan ke kartu) selesai.
     */
    fun onRollbackSuccess(state: CardGateState.BarrierFailed): CardGateState =
        CardGateState.RolledBack(
            uidHex = state.uidHex,
            restoredBalance = state.balanceBefore,
        )

    /**
     * ⭐ Apakah palang BOLEH dibuka pada state ini?
     *
     * ⭐ **Hanya** setelah potong saldo sukses. Saldo kurang, error, dan
     * rollback ⇒ `false`.
     */
    fun canOpenBarrier(state: CardGateState): Boolean = when (state) {
        is CardGateState.Deducted -> true
        else -> false
    }

    /**
     * ⭐ Apakah perlu rollback (saldo dikembalikan ke kartu)?
     */
    fun needsRollback(state: CardGateState): Boolean = state is CardGateState.BarrierFailed

    /**
     * ⭐ Apakah operator boleh melayani tap berikutnya?
     */
    fun canScanNext(state: CardGateState): Boolean = when (state) {
        is CardGateState.Idle,
        is CardGateState.InsufficientFund,
        is CardGateState.RolledBack,
        is CardGateState.Error,
        -> true

        is CardGateState.Busy -> false
        is CardGateState.CardRead -> false
        is CardGateState.Deducted -> false
        is CardGateState.BarrierFailed -> false
    }

    /**
     * ⭐ Pesan operator.
     */
    fun operatorMessage(state: CardGateState): String = when (state) {
        is CardGateState.Idle -> "Menunggu tap kartu"
        is CardGateState.Busy -> "Memproses kartu..."
        is CardGateState.CardRead ->
            "Saldo ${state.balanceBefore} — biaya ${state.fee}. Lanjut potong?"

        is CardGateState.InsufficientFund ->
            "⭐ Saldo tidak cukup (${state.balance} < ${state.fee}). Gerbang TIDAK dibuka."

        is CardGateState.Deducted ->
            "Saldo ${state.balanceBefore} → ${state.balanceAfter}. Gerbang dibuka."

        is CardGateState.BarrierFailed ->
            "⭐ Gerbang GAGAL dibuka — saldo dikembalikan ke kartu."

        is CardGateState.RolledBack ->
            "Saldo dikembalikan ke kartu: ${state.restoredBalance}. Minta pelanggan tap ulang."

        is CardGateState.Error -> state.message
    }

    /**
     * ⭐ Pesan operator untuk kode error ticketing.
     */
    fun operatorMessage(code: Int): String = when (code) {
        TicketingCode.ERROR_INSUFFICIENT_FUND -> "Saldo tidak cukup"
        TicketingCode.ERROR_CRC_ERROR -> "Kartu rusak (MAC tidak valid)"
        TicketingCode.ERROR_MIFARE_AUTH -> "Kartu tidak terbaca"
        TicketingCode.ERROR_MIFARE_READ -> "Gagal membaca kartu"
        TicketingCode.ERROR_MIFARE_WRITE -> "Gagal menulis kartu"
        TicketingCode.ERROR_CARD_NOT_FOUND -> "Kartu tidak ditemukan"
        TicketingCode.ERROR_WRONG_CARD_TYPE -> "Kartu bukan tipe yang didukung"
        else -> "Gagal (kode $code)"
    }
}
