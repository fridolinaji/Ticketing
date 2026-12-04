package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ Pemetaan sektor ↔ blok untuk reader DECARD.
 *
 * ⭐⭐⭐ SUMBER: driver vendor `com/medicom/dcard_d8_nlibrary/dcard_d8_nDriver.java`
 * (baris 227-231):
 * ```java
 * public boolean m1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) {
 *     int i  = b2 == 65 ? 0 : 4;   // keyType: 0 = key A, 4 = key B
 *     int i2 = b >> 2;             // ⭐ keyIndex = SECTOR (b = blok pertama sektor)
 *     return BasicOper.dc_load_key_hex(i, i2, utilsLib.ByteArrayToByteArray(bArr))
 *         && BasicOper.dc_authentication(i, i2);
 * }
 * ```
 *
 * ⇒ **Indeks kunci yang dipakai reader adalah SECTOR**, bukan nomor blok.
 * Ini kontrak yang dikunci oleh `DecardSectorAuthContractTest`.
 */
object MifareSectorLayout {

    /** Jumlah sektor MIFARE Classic 1K (blok 0..63). */
    const val SECTOR_COUNT = 16

    /** Jumlah blok MIFARE Classic 1K. */
    const val BLOCK_COUNT = 64

    /** Nomor sektor dari nomor blok (blok 0..3 → sektor 0, dst). */
    fun sectorOfBlock(block: Int): Int = block / 4

    /** Nomor blok pertama (offset 0) dari sebuah sektor. */
    fun firstBlockOfSector(sector: Int): Int = sector * 4

    /** True kalau nomor blok valid untuk MIFARE Classic 1K. */
    fun isValidBlock(block: Int): Boolean = block in 0 until BLOCK_COUNT

    /** True kalau nomor sektor valid. */
    fun isValidSector(sector: Int): Boolean = sector in 0 until SECTOR_COUNT
}

/**
 * ⭐⭐⭐ Konstanta & helper jalur DECARD untuk autentikasi sektor.
 *
 * ⭐⭐⭐ KONSEKUENSI DARI PEMETAAN VENDOR (lihat [MifareSectorLayout]):
 * `dc_load_key_hex` & `dc_authentication` memakai **indeks sektor** —
 * passing nomor blok akan membuat autentikasi selalu gagal.
 */
object DecardSectorAuth {

    /** Key type A — sesuai driver vendor (`b2 == 65 ? 0 : 4`). */
    const val KEY_TYPE_A = 0

    /** Key type B — sesuai driver vendor. */
    const val KEY_TYPE_B = 4

    /** Indeks kunci yang harus dipakai untuk sebuah sektor. */
    fun keyIndexForSector(sector: Int): Int = sector
}
