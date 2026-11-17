package id.mdd.ticketing.shared.card

/**
 * ⭐ Kunci sektor untuk autentikasi MIFARE.
 *
 * ⭐ Kunci ini **bukan** dari server ticketing biasa — berasal dari key
 * ceremony (lihat `Arsitektur-Kunci-Reader.md`). `masterKey` adalah kunci
 * yang dipakai untuk load/derivasi kunci sektor.
 *
 * ⚠️ Kunci tidak boleh di-hardcode. Di produksi nilainya berasal dari key
 * ceremony dan disimpan di memori aplikasi hanya selama sesi aktif.
 */
data class CardKeys(
    /** Kunci per sector (nomor sector → kunci 6 byte). */
    val sectorKeys: Map<Int, ByteArray> = emptyMap(),
    /** Kunci fallback bila sector tidak ada di peta. */
    val defaultKey: ByteArray = DEFAULT_KEY,
) {
    fun keyFor(sector: Int): ByteArray = sectorKeys[sector] ?: defaultKey

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardKeys) return false
        return defaultKey.contentEquals(other.defaultKey) &&
            sectorKeys.keys == other.sectorKeys.keys &&
            sectorKeys.all { (k, v) -> other.sectorKeys[k]?.contentEquals(v) == true }
    }

    override fun hashCode(): Int = 31 * defaultKey.contentHashCode() + sectorKeys.keys.hashCode()

    companion object {
        /**
         * Kunci default MIFARE Classic.
         *
         * ⚠️ Nilai ini **asumsi standar**, belum dikonfirmasi terhadap kartu
         * di lapangan. Konfirmasi akhir tetap lewat uji perangkat.
         */
        val DEFAULT_KEY = ByteArray(6) { 0xFF.toByte() }
    }
}
