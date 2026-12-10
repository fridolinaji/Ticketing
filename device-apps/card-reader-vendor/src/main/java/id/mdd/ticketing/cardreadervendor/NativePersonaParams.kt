package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ PARAMETER PERSONA NATIVE — dipisah supaya **bisa dites** tanpa native.
 *
 * ⭐⭐⭐ KENAPA HARUS DIPISAH
 * -------------------------
 * bugsatz param ke-4 `mddTicketingSetPerso` = **DELTA RELATIF (detik)**,
 * bukan epoch absolut. Bug ini hampir lolos karena:
 * - vendor (`MifareTicketingV2:546`) menulis
 *   `hostCardExpirity = cSessionId + Integer.parseInt(split[2])`,
 * - jadi kalau `split[2]` = delta ⇒ nilai akhirnya sudah absolut,
 * - ⇒ aman mengirim **delta** ke native (native menjumlahkan `cSessionId`),
 * - ⇒ mengirim `cSessionId + delta` (absolut) akan **overflow int32** dan
 *   menghasilkan expiry acak.
 *
 * Bukti keras (kartu venue `CB77F59F`, re-persona 9 Des 2026):
 * ```
 * cSessionId (issued) = 1796799777   ← regDb = 1796799777000000
 * expiry terpakai     = 1828335777   ← 2027-12-09
 * 1828335777 - 1796799777 = 31536000 ← TEPAT 365 hari
 * ```
 */
object NativePersonaParams {

    /** Default masa berlaku kartu: 365 hari (kontrak vendor). */
    const val DEFAULT_EXPIRY_DELTA_SEC: Int = 31_536_000

    /**
     * ⭐ Param ke-4 `mddTicketingSetPerso` = **DELTA relatif** (detik).
     *
     * @param expiryDeltaSec masa berlaku dalam detik (bukan epoch absolut).
     */
    fun expiryDeltaSec(expiryDeltaSec: Int = DEFAULT_EXPIRY_DELTA_SEC): Int {
        require(expiryDeltaSec > 0) { "Masa berlaku kartu harus > 0 detik." }
        return expiryDeltaSec
    }

    /**
     * ⭐ `regDb` = 16 digit: epoch detik (issued) + 6 nol.
     *
     * Kontrak vendor: `HexStringToByteArray(regDb)` ⇒ harus **hex**.
     * Epoch detik 10 digit + "000000" = 16 karakter hex valid.
     */
    fun regDb(cSessionId: Int): String {
        require(cSessionId > 0) { "cSessionId tidak valid." }
        val s = cSessionId.toLong().toString() + "000000"
        require(s.length == 16) { "regDb harus 16 digit, dapat ${s.length}." }
        require(s.all { it in "0123456789ABCDEF" }) { "regDb bukan hex: $s" }
        return s
    }

    /**
     * ⭐ Prediksi expiry hasil native (untuk verifikasi read-back).
     *
     * Native menulis `expiry = cSessionId + delta`. Fungsi ini dipakai
     * sebagai **nilai harapan** saat memverifikasi hasil tulis.
     */
    fun expectedExpiry(cSessionId: Int, expiryDeltaSec: Int): Long =
        (cSessionId.toLong() + expiryDeltaSec.toLong()) and 0xFFFFFFFFL
}
