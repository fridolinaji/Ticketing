package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ KEBIJAKAN AKTIVASI NATIVE — fungsi murni (bisa dites tanpa native).
 *
 * ⭐⭐⭐ KENAPA `CardInfoJNI` GAGAL TIDAK BOLEH MENGHALANGI WRITE
 * ---------------------------------------------------------------
 * Bukti lapangan (10 Des 2026, kartu persona vendor `2BD2FA9E`):
 * ```
 * mddTicketingCardInfoJNI → err=0x1027 (4135 CRC_ERROR)
 * ```
 * Penyebab: native memvalidasi MAC value block sebagai **little-endian**,
 * sedangkan kartu persona vendor menyimpannya **big-endian**:
 * ```
 * kartu 2BD2FA9E : B12 = 0000000000000000FFFFFFFFA56EE68C
 *   crc32(seed=0, blk[0..11]) = 0xA56EE68C → kartu simpan BIG-endian
 * kartu venue     : B12 = ... crc32(seed=counter, blk[0..11]) → LITTLE-endian
 * ```
 *
 * `CardInfoJNI` itu **READ**. Kegagalannya **tidak boleh** memblokir
 * WRITE persona — kalau diblokir, **tidak ada kartu pun bisa diaktivasi**
 * (semua kartu persona vendor punya MAC big-endian).
 *
 * ⭐⭐⭐ KESELAMATAN: menulis tetap **fail-closed**
 * -----------------------------------------------
 * Melanjutkan ke WRITE **tetap aman** karena:
 * 1. **Native yang menegakkan autentikasi.** Kartu non-venue ⇒ Key B
 *    turunan tidak cocok ⇒ native menolak tulis `0x5001`
 *    (`ERROR_MIFARE_AUTH`) ⇒ tidak ada kredit server.
 * 2. Write-back **wajib** diverifikasi (`CardInfoJNI` harus LOLOS
 *    setelah tulis). Kalau masih gagal ⇒ aktivasi GAGAL (fail-closed).
 * 3. `SetCardType` gagal ⇒ GAGAL.
 */
object NativeActivationPolicy {

    /** Error CRC native (4135 = 0x1027) — MAC value block tidak cocok. */
    const val ERR_CRC: Int = 4135

    /** Error autentikasi MIFARE (20481 = 0x5001) — Key B tidak cocok. */
    const val ERR_MIFARE_AUTH: Int = 20481

    /**
     * ⭐ Apakah kegagalan `CardInfoJNI` boleh diteruskan ke WRITE persona?
     *
     * @param cardInfoError kode error dari `mddTicketingCardInfoJNI`.
     * @return `true` ⇒ lanjut ke write (kegagalan READ bukan blocker).
     */
    fun mayProceedToWrite(cardInfoError: Int): Boolean {
        // Error CRC / AUTH pada READ ⇒ info kartu tidak terbaca, tapi
        // WRITE persona tetap dicoba (native yang menegakkan auth).
        return cardInfoError == ERR_CRC || cardInfoError == ERR_MIFARE_AUTH || cardInfoError != 0
    }

    /**
     * ⭐ Nama persona final.
     *
     * Urutan prioritas:
     * 1. Nama dari `CardInfoJNI` (paling akurat).
     * 2. Nama dari **blok 1** kartu (label vendor) — fallback saat
     *    `CardInfoJNI` gagal.
     * 3. Nama bawaan aplikasi.
     */
    fun personaName(fromCardInfo: String?, fromBlock1: String?, fallback: String): String =
        fromCardInfo?.takeIf { it.isNotBlank() }
            ?: fromBlock1?.takeIf { it.isNotBlank() }
            ?: fallback

    /**
     * ⭐ Default persona saat info kartu tidak terbaca.
     *
     * VenueEcopark: deposit sewa 0 dan minimum saldo 0 (lihat
     * `cards.deposit_amount = 0` untuk kartu venue).
     */
    fun defaultDeposit(): Int = 0

    /** @see defaultDeposit */
    fun defaultMinBalance(): Int = 0
}
