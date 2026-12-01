package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.gate.GateCode

/**
 * ⭐ State machine alur gerbang QR.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * FLOW (dari `Fitur-dan-Alur-Bisnis-Client.md` §4.1 — WAJIB dipertahankan):
 * ```
 *   scan QR -> inquiry -> redeem -> validasi -> buka barrier -> sensor -> exit
 * ```
 * ─────────────────────────────────────────────────────────────────────────
 *
 * ⭐ STATE MACHINE INI MURNI (tanpa Android) ⇒ bisa diuji penuh tanpa
 * perangkat. ViewModel hanya meng bridging state + I/O.
 *
 * Aturan penting:
 *  - `inquiry` SELALU mendahului `redeem` (validasi tiket sebelum ditukar)
 *  - `redeem` harus sukses sebelum barrier boleh dibuka
 *  - `exit` menutup siklus
 *  - Tiket yang dipakai / kedaluwarsa / tidak ada ⇒ kembali ke IDLE dengan
 *    kode bisnis yang bisa ditampilkan operator
 */
sealed interface GateState {

    /** Menunggu scan QR. */
    data object Idle : GateState

    /** Sedang memanggil server (inquiry / redeem / exit). */
    data class Busy(val operation: Operation) : GateState

    /** Tiket valid, siap ditukar. */
    data class TicketFound(
        val ticketNo: String,
        val terminal: String,
        val expiredAt: String,
    ) : GateState

    /** Tiket berhasil ditukar — barrier boleh dibuka. */
    data class Redeemed(
        val ticketNo: String,
        val terminal: String,
        /** ⭐ ticket ini WAJIB di-exit sebelum tiket berikutnya dilayani. */
        val awaitingExit: Boolean = true,
    ) : GateState

    /** Gate dibuka, menunggu sensor/keluar. */
    data class GateOpen(val ticketNo: String) : GateState

    /**
     * ⭐⭐⭐ Gate dibuka lewat **TAP KARTU** — saldo sudah terpotong di kartu.
     *
     * @param ticketNo penanda ("KARTU").
     * @param balanceAfter saldo kartu setelah dipotong.
     */
    data class CardGateOpen(
        val ticketNo: String = "KARTU",
        val balanceAfter: Int = 0,
    ) : GateState

    /** Siklus selesai (tahun keluar). */
    data class Completed(val ticketNo: String) : GateState

    /** Error — `code` = GateCode (601 expired, 602 used, 404 not found, ...). */
    data class Error(val code: Int, val message: String, val operation: Operation) : GateState
}

/** Operasi yang sedang berjalan. */
enum class Operation {
    INQUIRY,
    REDEEM,
    EXIT,

    /** ⭐ Tap kartu di gerbang (baca → potong → palang). */
    CARD_TAP,
}

/**
 * ⭐ Mesin alur gerbang — deterministik, tanpa side effect.
 *
 * Dipakai `GateViewModel` untuk menentukan state berikutnya dari
 * (state saat ini + hasil server).
 */
object GateFlow {

    /**
     * State setelah `inquiry` sukses.
     */
    fun onInquirySuccess(
        ticketNo: String,
        terminal: String,
        expiredAt: String,
    ): GateState = GateState.TicketFound(ticketNo = ticketNo, terminal = terminal, expiredAt = expiredAt)

    /**
     * State setelah `redeem` sukses.
     */
    fun onRedeemSuccess(ticketNo: String, terminal: String): GateState =
        GateState.Redeemed(ticketNo = ticketNo, terminal = terminal)

    /**
     * State setelah `exit` sukses.
     */
    fun onExitSuccess(ticketNo: String): GateState = GateState.Completed(ticketNo = ticketNo)

    /**
     * State setelah server mengembalikan kode bisnis.
     *
     * ⭐ `current` dipakai agar error tahu operasi mana yang gagal.
     */
    fun onError(current: GateState, code: Int, message: String): GateState {
        val operation = when (current) {
            is GateState.Busy -> current.operation
            else -> Operation.INQUIRY
        }

        return GateState.Error(code = code, message = message, operation = operation)
    }

    /**
     * ⭐ State setelah **tap kartu sukses** — saldo sudah terpotong di kartu
     * dan palang sudah terbuka.
     *
     * @param balanceAfter saldo kartu setelah dipotong.
     */
    fun onCardTapSuccess(balanceAfter: Int): GateState =
        GateState.CardGateOpen(ticketNo = "KARTU", balanceAfter = balanceAfter)

    /**
     * ⭐ Apakah barrier boleh dibuka pada state ini?
     */
    fun canOpenBarrier(state: GateState): Boolean = state is GateState.Redeemed

    /**
     * ⭐ Apakah operator boleh scan tiket berikutnya?
     *
     * FALSE saat masih menunggu `exit` — supaya satu tiket tidak dipakai
     * untuk dua kali masuk.
     */
    fun canScanNext(state: GateState): Boolean = when (state) {
        is GateState.Idle, is GateState.Completed, is GateState.Error -> true
        is GateState.TicketFound -> true
        is GateState.Redeemed, is GateState.GateOpen -> false
        // ⭐ Kartu: setelah palang terbuka, operator boleh tap berikutnya.
        is GateState.CardGateOpen -> true
        is GateState.Busy -> false
    }

    /**
     * ⭐ Pesan operator untuk kode bisnis gerbang.
     */
    fun operatorMessage(code: Int): String = when (code) {
        GateCode.OK -> "Berhasil"
        GateCode.UNAUTHORIZED -> "Device tidak terdaftar / token tidak valid"
        GateCode.NOT_FOUND -> "Tiket tidak ditemukan"
        GateCode.GENERAL_ERROR -> "Terjadi kesalahan di server"
        GateCode.TICKET_EXPIRED -> "Tiket sudah kedaluwarsa"
        GateCode.TICKET_ALREADY_USED -> "Tiket sudah pernah dipakai"
        else -> "Gagal (kode $code)"
    }

    /**
     * ⭐ Apakah kode ini berarti "coba lagi dengan tiket lain"?
     *
     * `TICKET_ALREADY_USED` ⇒ operator harus scan tiket berikutnya.
     */
    fun shouldScanNext(code: Int): Boolean = code == GateCode.TICKET_ALREADY_USED
}
