package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ PARAMETER PERSONA NATIVE — dipisah supaya **bisa dites** tanpa native.
 *
 * ⭐⭐⭐ KENAPA HARUS DIPISAH
 * -------------------------
 * Param ke-4 `mddTicketingSetPerso` = **EPOCH ABSOLUT** (detik sejak epoch),
 * BUKAN delta relatif.
 *
 * ⭐ BUKTI HARD (14 Des 2026, kartu `54082C39`) — dua percobaan terkontrol:
 * ```
 * kirim delta 31536000            → tertulis 31536000 → terbaca 1971-01-01 07:00:00 ❌
 * kirim cSessionId + 31536000     → tertulis 1828771178 → terbaca 2027-12-14 14:59:38 ✅
 * ```
 * ⇒ **native TIDAK menjumlahkan `cSessionId`** — nilai yang dikirim = nilai yang ditulis.
 *
 * ⭐ BUKTI KONTRAK VENDOR (`.corpus/mifare_mdd_lib/MifareTicketingV2.java`):
 * ```
 * :548  this.hostCardExpirity = this.cSessionId + Integer.parseInt(split[2]);
 * :861  mddLib.mddTicketingSetPerso(name, hex(regDb), this.cSessionId,
 *                                  this.hostCardExpirity, version, ...)
 * ```
 * ⇒ Java **menghitung sendiri** `cSessionId + delta`, lalu meneruskannya
 * **apa adanya** ke native. Native tidak pernah menambah apa pun.
 *
 * ⚠️ Catatan: `a7da39d` (10 Des 2026) sempat mengubah jalur produksi ke mode
 * "delta" dengan penalaran "native menjumlahkan cSessionId". Penalaran itu
 * **keliru** — kartu venue `CB77F59F` yang jadi bukti saat itu sebenarnya
 * ditulis oleh flow vendor (yang sudah absolut), sehingga ambigu.
 */
object NativePersonaParams {

    /** Default masa berlaku kartu: 365 hari (kontrak vendor). */
    const val DEFAULT_EXPIRY_DELTA_SEC: Int = 31_536_000

    /**
     * ⭐ Param ke-4 `mddTicketingSetPerso` = **EPOCH ABSOLUT** (detik sejak epoch).
     *
     * @param expiryDeltaSec masa berlaku dalam detik (365 hari default).
     * @return epoch absolut `cSessionId + expiryDeltaSec` — inilah yang dikirim ke native.
     */
    fun expiryDeltaSec(expiryDeltaSec: Int = DEFAULT_EXPIRY_DELTA_SEC): Int {
        require(expiryDeltaSec > 0) { "Masa berlaku kartu harus > 0 detik." }
        return expiryDeltaSec
    }

    /**
     * ⭐⭐⭐ Nilai param ke-4 yang **benar-benar** dikirim ke native = epoch ABSOLUT.
     *
     * @param cSessionId epoch detik sesi (issued).
     * @param expiryDeltaSec masa berlaku (detik).
     * @return `cSessionId + expiryDeltaSec` (epoch absolut, dalam rentang int32).
     */
    fun hostCardExpirity(cSessionId: Int, expiryDeltaSec: Int): Int {
        require(cSessionId > 0) { "cSessionId tidak valid." }
        require(expiryDeltaSec > 0) { "Masa berlaku kartu harus > 0 detik." }
        val absolute = cSessionId.toLong() + expiryDeltaSec.toLong()
        require(absolute <= Int.MAX_VALUE) {
            "Epoch absolut meluberi int32: $absolute — cSessionId terlalu besar."
        }
        return absolute.toInt()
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
     * Native menulis **apa yang dikirim** ⇒ hasil = `cSessionId + delta`.
     * Nilai ini = nilai yang harus dikirim (lihat [hostCardExpirity]).
     */
    fun expectedExpiry(cSessionId: Int, expiryDeltaSec: Int): Long =
        (cSessionId.toLong() + expiryDeltaSec.toLong()) and 0xFFFFFFFFL
}
