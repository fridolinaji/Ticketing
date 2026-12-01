package id.mdd.ticketing.gate.data

import id.mdd.ticketing.gate.domain.GateDeductSync
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.TicketingCode

/**
 * ⭐⭐⭐ IMPLEMENTASI SYNC DEDUCT — gerbang melapor potong saldo ke server.
 *
 * ⭐⭐⭐ Kenapa endpoint `api/v1/deduct` (bukan `gate/transaction`)
 * ------------------------------------------------------------------------
 * Backend punya dua endpoint yang bisa dipakai gerbang:
 *
 * | Endpoint | Tabel yang ditulis | `cards.balance_cached` |
 * |:--|:--|:--|
 * | `gate/transaction` | `card_transactions` | ⛔ **TIDAK** diupdate |
 * | `api/v1/deduct` | `card_transactions` + ledger | ✅ **diupdate** |
 *
 * (`GateController::transaction` hanya `DB::table('card_transactions')->insert...`
 * — tidak menyentuh tabel `cards`. `TopupService::deduct` lewat
 * `ledger->debit(...)` yang memperbarui saldo cache.)
 *
 * ⭐ Karena laporan pendapatan membaca saldo cache, gerbang **wajib**
 * memakai `api/v1/deduct` — kalau tidak, `balance_cached` mengapung dan
 * laporan kartu selalu salah.
 *
 * ⭐ Identitas kartu dikirim sebagai **UID hex** di field `card_number`.
 * Server (`TopupService::findCard`) mencari by `card_number` **ATAU**
 * `card_uid` ⇒ UID hex aman & unik.
 */
class PrepaidDeductSync(
    private val api: PrepaidApi,
    /** Merchant id (kode) — mis. `ECOPARK`. Dipakai server untuk scoping tenant. */
    private val mid: String,
    /** Terminal id — mis. `GATE01`. */
    private val tid: String,
) : GateDeductSync {

    override suspend fun syncDeduct(
        cardRef: String,
        amount: Int,
        reffNo: String,
    ): GateResult<String> {
        val envelope = try {
            api.deduct(
                DeductPrepaidRequest(
                    amount = amount.toString(),
                    cardNumber = cardRef,
                    mid = mid,
                    tid = tid,
                    reffNo = reffNo,
                ),
            )
        } catch (e: Exception) {
            return GateResult.Failure(
                TicketingCode.ERROR_UNKNOWN,
                "Tidak bisa menghubungi server: " + (e.message ?: e::class.java.simpleName),
            )
        }

        // ⭐⭐ Kode sukses endpoint prepaid = `0` (`TicketingCode.NO_ERROR`),
        // BUKAN `200` seperti endpoint `dolan/v1/*`.
        //
        // ⚠️ Bukti server (1 Des 2026):
        // `POST /api/v1/topup-amount-list` → `{"response":{"code":0,"message":"OK"}}`
        //
        // Kalau yang dipakai `200`, SETIAP deduct sukses akan dianggap
        // gagal ⇒ saldo server tidak pernah sinkron.
        val code = envelope.response?.code ?: TicketingCode.ERROR_UNKNOWN
        val message = envelope.response?.message.orEmpty()

        if (code != TicketingCode.NO_ERROR) {
            return GateResult.Failure(code, message)
        }

        val data = envelope.data
            ?: return GateResult.Failure(
                TicketingCode.ERROR_UNKNOWN,
                "Respons server tidak memuat data",
            )

        return GateResult.Success(data.lastBalance)
    }

    /**
     * ⭐ Buat `reff_no` idempoten — **unik per tap**.
     *
     * Mengandung timestamp + suffix UID, jadi retry offline→online dengan
     * `reff_no` yang **sama** tidak memotong saldo dua kali (server memakai
     * `idempotency_key = 'deduct:' + reff_no`).
     *
     * ⭐ Penting: `reff_no` harus dihitung **SEBELUM** request pertama,
     * lalu dipakai ulang saat retry — bukan dihitung ulang tiap attempt.
     */
    fun newReffNo(uidHex: String): String {
        val stamp = System.currentTimeMillis()
        val suffix = uidHex.replace(" ", "").replace("-", "").takeLast(6).uppercase()
        return "GATE-$stamp-$suffix"
    }
}
