package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.data.GateResult

/**
 * ⭐⭐⭐ KONTRAK SYNC DEDUCT KE SERVER — gerbang wajib melaporkan potong saldo.
 *
 * ⭐⭐⭐ KENAPA INTERFACE INI ADA
 * ------------------------------------------------------------------------
 * `GateCardCoordinator.processTap()` sengaja **tidak** menyentuh HTTP:
 * palang tidak boleh menunggu server. Tapi kalau tidak ada who's yang
 * melapor ke server, `cards.balance_cached` **tidak pernah sinkron**
 * setelah tap kartu ⇒ laporan pendapatan kartu selalu salah.
 *
 * Bukti gap (hasil grep di repo, 1 Des 2026):
 * - `grep 'deduct(' device-apps/gate/src/main/java/` → 1 hit, itu
 *   `cardService.deduct` (tulis ke kartu fisik), bukan HTTP.
 * - `GateRepository` hanya punya `inquiry` / `redeem` / `exit` / `sync`.
 * - Backend `GateController::transaction` hanya insert ke
 *   `card_transactions` — **tidak** update `cards.balance_cached`.
 * - Endpoint yang BENAR-BENAR updating saldo = `api/v1/deduct`
 *   (`TopupService::deduct` → `ledger->debit`).
 *
 * ⭐ Interface ini dipisah supaya:
 *  1. Coordinator tetap murni (bisa diuji tanpa jaringan).
 *  2. ViewModel yang memutuskan **kapan** & **bagaimana** melapor.
 *  3. Test bisa memalsukan sinkronizer tanpa HTTP.
 */
interface GateDeductSync {

    /**
     * Laporkan potong saldo ke server.
     *
     * @param cardRef identitas kartu — **UID hex** (server mencari by
     *   `card_uid`; `TopupService::findCard` menerima `card_number` ATAU
     *   `card_uid`).
     * @param amount jumlah yang dipotong dari kartu (integer rupiah).
     * @param reffNo kunci idempotensi — **wajib unik per tap**, supaya
     *   retry (offline → online) tidak memotong dua kali.
     */
    suspend fun syncDeduct(
        cardRef: String,
        amount: Int,
        reffNo: String,
    ): GateResult<String>
}

/**
 * ⭐⭐⭐ KEBIJAKAN SYNC DEDUCT — kapan & apa yang dilaporkan ke server.
 *
 * ⭐ Aturan:
 *  1. **Hanya** state [CardGateState.Deducted] yang dilaporkan. Saldo kurang,
 *     rollback (palang gagal), dan error ⇒ **tidak** ada laporan, karena
 *     saldo di kartu tidak benar-benar berkurang.
 *  2. Kegagalan sync **tidak** melempar exception dan **tidak** membatalkan
 *     palang — kartu sudah terpotong, jadi hasilnya harus masuk antrean
 *     offline (bukan error fatal).
 *  3. `reff_no` dipakai apa adanya ⇒ idempotensi ada di sisi server.
 *
 * ⭐ Murni (tanpa Android, tanpa jaringan) ⇒ bisa diuji penuh.
 */
object GateDeductSyncPolicy {

    /**
     * Laporkan hasil tap ke server kalau memang ada potong saldo.
     *
     * @return `true` kalau hasilnya perlu **diantrekan** (sync gagal) —
     *   `false` kalau sukses atau memang tidak ada yang perlu dilaporkan.
     */
    suspend fun reportDeduct(
        sync: GateDeductSync,
        outcome: GateCardCoordinator.TapOutcome,
        reffNo: String,
    ): Boolean {
        val deducted = outcome.state as? CardGateState.Deducted ?: return false

        val uid = deducted.uidHex.ifBlank { outcome.uidHex.orEmpty() }
        if (uid.isBlank()) return false

        val amount = deducted.fee
        if (amount <= 0) return false

        return when (sync.syncDeduct(cardRef = uid, amount = amount, reffNo = reffNo)) {
            is GateResult.Success -> false
            is GateResult.Failure -> true
        }
    }
}
