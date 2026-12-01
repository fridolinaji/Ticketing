package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.card.CardException

/**
 * ⭐⭐⭐ ORKESTRATOR TOP-UP KARTU — LOKET.
 *
 * ⭐⭐⭐ URUTAN WAJIB (terverifikasi dari decompile vendor `2.0.54-D8-TKL`,
 * `Design-Trial-Kartu-End-to-End.md` §2.8 — BUKAN asumsi):
 *
 * ```
 * 1. Validasi kartu di server  → POST /topup-inquiry  → approval_code
 * 2. ⭐ TULIS VALUE BLOCK KARTU → mddTicketingBalanceTopupJNI()
 * 3. ⭐ KONFIRMASI KE SERVER    → POST /topup-confirm
 * ```
 *
 * ⭐ **KARTU DULU, SERVER SUSUL.** Kalau langkah 2 gagal ⇒ jangan panggil
 * langkah 3 (saldo server akan nambah padahal kartu tidak). Kalau langkah 3
 * gagal/offline ⇒ **saldo kartu tetap bertambah** ⇒ wajib ada jalur kirim
 * ulang (`device_sync_batches`) — persis pola vendor
 * (`SyncDataPrepaidTopupNotConfirm`).
 *
 * ⭐⭐ **Kartu = sumber kebenaran saldo.** Ledger server adalah cermin &
 * rekonsiliasi, bukan kebenaran. Maka begitu kartu berhasil ditulis,
 * pelanggan **sudah** punya saldo baru.
 *
 * ⚠️ Class ini **murni aside-effect pada CardService** (reader), tidak
 * menyentuh HTTP — pemanggil yang menangani sisi server.
 */
class LoketCardCoordinator(
    private val cardService: CardService,
) {

    /** Hasil top-up kartu di loket. */
    data class TopUpOutcome(
        /** Saldo kartu setelah top-up. */
        val balance: Int,
        /** Counter anti-replay setelah top-up. */
        val counter: Int,
        /** UID kartu (hex). */
        val uidHex: String,
    )

    /**
     * ⭐⭐ Tulis saldo ke kartu fisik (value block).
     *
     * ⚠️ **Harus dipanggil SEBELUM** `POST /topup-confirm`.
     *
     * @param amount nominal yang dikreditkan (integer, TIDAK float).
     * @param timeoutMs timeout pencarian kartu.
     * @param expectedUidHex UID yang diharapkan (dari validasi server) —
     *   kalau kartu yang ditap berbeda, **ditolak sebelum menulis**
     *   (mencegah top-up salah kartu saat antrean).
     * @throws CardException kalau kartu tidak cocok / MAC invalid / tidak ditemukan.
     */
    fun writeTopUpToCard(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome {
        require(amount > 0) { "Nominal top-up harus lebih dari 0, dapat $amount" }

        val read = cardService.topUp(
            amount = amount,
            timeoutMs = timeoutMs,
            expectedUidHex = expectedUidHex,
        )

        return TopUpOutcome(
            balance = read.balance,
            counter = read.counter,
            uidHex = read.uidHex,
        )
    }

    /**
     * ⭐ Baca saldo kartu (untuk validasi sebelum inquiry).
     *
     * @param expectedUidHex UID yang diharapkan, kalau ada.
     */
    fun readCard(
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): CardService.CardRead = cardService.read(
        expectedUidHex = expectedUidHex,
        timeoutMs = timeoutMs,
    )

    /**
     * ⭐⭐⭐ Kembalikan saldo ke kartu (rollback / refund).
     *
     * ⚠️ Dipakai kalau potong di gate berhasil tapi palang GAGAL —
     * aturan B di `Design-Trial-Kartu-End-to-End.md` §1: refund harus
     * **langsung ke kartu**, bukan ke server, karena kartu = sumber
     * kebenaran saldo.
     */
    fun refundToCard(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome {
        require(amount > 0) { "Nominal refund harus lebih dari 0, dapat $amount" }

        val read = cardService.topUp(
            amount = amount,
            timeoutMs = timeoutMs,
            expectedUidHex = expectedUidHex,
        )

        return TopUpOutcome(
            balance = read.balance,
            counter = read.counter,
            uidHex = read.uidHex,
        )
    }

    /**
     * ⭐ Kembalikan saldo ke kartu setelah deduct gagal.
     *
     * Sama dengan [refundToCard] secarafisik, tapi dipisah supaya
     * pemanggil & log لأ.trace jelas mana yang refund Failure.
     */
    fun restoreAfterFailedDeduct(
        amount: Int,
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TopUpOutcome = refundToCard(amount, timeoutMs, expectedUidHex)
}
