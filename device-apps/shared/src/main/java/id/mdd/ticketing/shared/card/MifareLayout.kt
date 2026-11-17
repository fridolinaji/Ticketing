package id.mdd.ticketing.shared.card

/**
 * ⭐ Layout MIFARE Classic yang dipakai kartu ticketing.
 *
 * - **Blok 12** = value block utama (sector 3, blok 0) — dipakai untuk
 *   saldo + MAC.
 * - **Blok 13, 14** = value block tambahan (sector 3, blok 1 & 2).
 * - **Blok 15** = block trailer (sesi & key A & access bits) — **jangan ditulis**.
 */
object MifareLayout {

    /** Value block utama. */
    const val MAIN_VALUE_BLOCK = 12

    /** Semua value block yang dipakai aplikasi. */
    val VALUE_BLOCKS = intArrayOf(12, 13, 14)

    /** Block trailer — TIDAK BOLEH ditulis. */
    val TRAILER_BLOCKS = intArrayOf(15, 31, 47, 63)

    /** Sector dari sebuah nomor blok (blok 0..3 → sector 0, dst). */
    fun sectorOf(block: Int): Int = block / 4

    /** Nomor blok pertama (offset 0) dari sebuah sector. */
    fun firstBlockOf(sector: Int): Int = sector * 4

    /** True kalau blok adalah value block yang boleh ditulis aplikasi. */
    fun isWritableValueBlock(block: Int): Boolean = block in VALUE_BLOCKS

    /** True kalau blok adalah trailer (tidak boleh ditulis). */
    fun isTrailer(block: Int): Boolean = block in TRAILER_BLOCKS
}
