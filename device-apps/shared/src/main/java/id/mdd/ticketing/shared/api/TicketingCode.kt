package id.mdd.ticketing.shared.api

/**
 * ⭐ Kode error resmi prepaid/loket — 33 kode.
 *
 * SUMBER: enum `id.mdd.mifare_mdd_lib.model.TicketingCode` (TicketingResult.kt)
 * di-decompile dari APK loket `com.mdd.dolan_tablet` v2.0.54.
 * Nilai int diambil PERSIS dari deklarasi enum.
 *
 * ⚠️ BEDA dengan kode gate (200/401/404/600/601/602).
 */
object TicketingCode {
    const val NO_ERROR = 0
    const val ERROR_INVALID_CARD = 5
    const val ERROR_CARD_INFO = 514
    const val ERROR_GET_TICKET_LIST = 515
    const val ERROR_GET_TICKET_QUOTA = 516
    const val ERROR_GET_REG_DB = 517
    const val ERROR_POST_PERSO = 518
    const val ERROR_GET_CARD_TYPE = 519
    const val ERROR_TOPUP_TICKET = 520
    const val ERROR_TOPUP_BALANCE = 521
    const val ERROR_REDEEM_TICKET = 522
    const val ERROR_DEDUCT_BALANCE = 523
    const val ERROR_REFUND_CARD = 524
    const val ERROR_REFUND_DEPOSIT_BALANCE_CARD = 525
    const val ERROR_MULTIBINDING = 526
    const val ERROR_VOID_BALANCE = 527
    const val ERROR_HOST_VALIDATION_FAILED = 1025
    const val ERROR_CARD_NOT_FOUND = 65488
    // ⭐ 28 Des 2026 — 3 kode baru untuk kegagalan lapisan reader.
    // Dipakai agar operator melihat PENYEBAB sebenarnya, bukan kode
    // generik "kartu tidak valid" (5) yang menyesatkan.
    const val ERROR_READER_NOT_READY = 65485
    const val ERROR_READER_TIMEOUT = 65486
    const val ERROR_READER_BUSY = 65487
    const val ERROR_UNKNOWN = 65535
    const val ERROR_INSUFFICIENT_FUND = 4099
    const val ERROR_INSUFFICIENT_FUND1 = 4107
    const val ERROR_CARD_EXPIRED = 4111
    const val ERROR_TICKET_NOT_FOUND = 4112
    const val ERROR_TICKET_EXPIRED = 4113
    const val ERROR_HOST_VALIDATION = 4114
    const val ERROR_DAILY_VALIDATION = 4115
    const val ERROR_CRC_ERROR = 4135
    const val ERROR_MIFARE_AUTH = 20481
    const val ERROR_WRONG_CARD_TYPE = 20482
    const val ERROR_MIFARE_READ = 20485
    const val ERROR_MIFARE_WRITE = 20486
    const val ERROR_BROKEN_CARD = 20489
    const val ERROR_MIFARE_SUSPECT_EXP_DATE = 20489

    /**
     * ⭐⭐⭐ Kunci perangkat belum terverifikasi (fail-closed).
     *
     * Kesalahan **lokal** — tidak pernah dikirim ke server. Dipakai
     * gerbang/loket untuk menolak operasi saat parity device↔server
     * belum terbukti.
     *
     * ⭐ Sengaja ditaruh di sini (bukan di `CardReader.kt`) supaya berkas
     * logika kartu yang **terverifikasi** (di-pin checksum oleh
     * `SharedCodeIntegrityTest`) tidak ikut berubah.
     */
    const val DEVICE_KEY_NOT_READY = 20490

    /**
     * ⭐⭐⭐ Harga gerbang belum diketahui (fail-closed).
     *
     * ⭐ Kesalahan **lokal** — tidak pernah dikirim ke server. Dipakai
     * gerbang untuk menolak tap saat harga gate belum diketahui
     * (`GateFeeCache.fee == 0` ⇒ "harga belum diketahui", BUKAN "gratis").
     *
     * ⭐ Tanpa penjaga ini: potong 0 ⇒ saldo tidak berkurang tapi palang
     * tetap terbuka ⇒ pelanggan masuk gratis & pendapatan hilang.
     */
    const val GATE_FEE_NOT_READY = 20491

    private val MESSAGES: Map<Int, String> = mapOf(
        NO_ERROR to "OK",
        ERROR_INVALID_CARD to "Invalid card",
        ERROR_CARD_INFO to "Card info error",
        ERROR_GET_TICKET_LIST to "Get ticket list error",
        ERROR_GET_TICKET_QUOTA to "Get ticket quota error",
        ERROR_GET_REG_DB to "Get register db error",
        ERROR_POST_PERSO to "Post perso error",
        ERROR_GET_CARD_TYPE to "Get card type error",
        ERROR_TOPUP_TICKET to "Topup ticket error",
        ERROR_TOPUP_BALANCE to "Topup balance error",
        ERROR_REDEEM_TICKET to "Redeem ticket error",
        ERROR_DEDUCT_BALANCE to "Deduct balance error",
        ERROR_REFUND_CARD to "Refund card error",
        ERROR_REFUND_DEPOSIT_BALANCE_CARD to "Refund deposit balance card error",
        ERROR_MULTIBINDING to "Multibinding error",
        ERROR_VOID_BALANCE to "Void balance error",
        ERROR_HOST_VALIDATION_FAILED to "Host validation failed",
        ERROR_CARD_NOT_FOUND to "Card not found",
        ERROR_UNKNOWN to "Unknown error",
        ERROR_INSUFFICIENT_FUND to "Insufficient fund",
        ERROR_INSUFFICIENT_FUND1 to "Insufficient fund",
        ERROR_CARD_EXPIRED to "Card expired",
        ERROR_TICKET_NOT_FOUND to "Ticket not found",
        ERROR_TICKET_EXPIRED to "Ticket expired",
        ERROR_HOST_VALIDATION to "Host validation error",
        ERROR_DAILY_VALIDATION to "Daily validation error",
        ERROR_CRC_ERROR to "CRC error",
        ERROR_MIFARE_AUTH to "Mifare auth error",
        ERROR_WRONG_CARD_TYPE to "Wrong card type",
        ERROR_MIFARE_READ to "Mifare read error",
        ERROR_MIFARE_WRITE to "Mifare write error",
        ERROR_BROKEN_CARD to "Broken card",
        ERROR_MIFARE_SUSPECT_EXP_DATE to "Mifare suspect expire date",
    )

    fun message(code: Int): String = MESSAGES[code] ?: "Unknown error"
}
