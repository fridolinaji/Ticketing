package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ CRC-A MIFARE + pembentuk frame/PDU tulis (15 Des 2026, Fase 1).
 *
 * Latar belakang
 * --------------
 * Plan "Buka Blokir Provisioning Kartu Stock" hypothesized jalur tulis lewat
 * raw APDU. Karena `dc_write_hex` selalu mengembalikan `FFFF` (tanpa SW
 * kartu yang bisa dibaca), jalur alternatif perlu SW **eksplisit** supaya
 * bisa membedakan:
 *
 * - `9000` → write diterima
 * - `6300` → kartu menolak (auth/izin/access bits)
 * - `6982` → frame/CRC salah (bukan penolakan write)
 *
 * CRC-A adalah bagian frame itu. Kalau CRC-A salah, kartu menjawab `6982`
 * dan kita akan salah menyimpulkan "kartu menolak write".
 *
 * Referensi: ISO/IEC 14443-3 Type A — CRC_A: polynomial `0x1021`,
 * init `0x6363`, tanpa refleksi, tanpa XOR akhir.
 *
 * Vektor uji (dihitung independen, dua implementasi bitwise vs table-driven):
 * `crcA(16x00) = 0x7649`, `crcA(empty) = 0x6363`, `crcA(12345678) = 0xB419`,
 * `crcA(A2 05 + 16x00) = 0xCAFB`.
 */
object MifareCrcA {

    /**
     * ⭐ Hex WAJIB uppercase.
     *
     * Library native vendor (`utilsLib.ByteArrayToHexString`) memakai tabel
     * `'0'..'9','A'..'F'`. Kotlin `ByteArray.toHex()` memakai huruf KECIL.
     * `dc_load_key_hex` menerima uppercase (auth LOLOS) sementara write/PCSC
     * dengan lowercase ditolak ⇒ indikasi parser library peka huruf besar.
     */
    fun hexUpper(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }


    /** Inisialisasi CRC-A. */
    private const val CRC_A_INIT = 0x6363

    /** Polynomial CRC-A (x^16 + x^12 + x^5 + 1). */
    private const val CRC_A_POLY = 0x1021

    /**
     * Hitung CRC-A atas [data].
     *
     * @return nilai CRC-A 16 bit (0..0xFFFF).
     */
    fun crcA(data: ByteArray): Int {
        var crc = CRC_A_INIT
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) {
                    ((crc shl 1) xor CRC_A_POLY) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc and 0xFFFF
    }

    /**
     * Frame tulis MIFARE Classic mentah: `A2 <block> <16 byte> <CRC-A>`.
     *
     * @param block nomor blok absolut (0..63).
     * @param data isi 16 byte.
     * @return hex string uppercase.
     */
    fun buildMifareWrite(block: Int, data: ByteArray): String {
        require(block in 0..63) { "blok di luar 0..63: $block" }
        require(data.size == 16) { "data harus 16 byte, bukan ${data.size}" }
        val body = byteArrayOf(0xA2.toByte(), block.toByte()) + data
        return hexUpper(body) + "%04X".format(crcA(body))
    }

    /**
     * APDU tulis bergaya PCSC (dipakai script PC `d8_matrix_write.py`):
     * `FF D6 00 <block> 10 <16 byte>`.
     *
     * Bukti: script PC memakai APDU ini dan menghasilkan SW **kartu asli**
     * `6300` di semua blok — jadi ini adalah PDU yang memang sampai ke kartu.
     */
    fun buildPcscWrite(block: Int, data: ByteArray): String {
        require(block in 0..63) { "blok di luar 0..63: $block" }
        require(data.size == 16) { "data harus 16 byte, bukan ${data.size}" }
        return "FFD600" + "%02X".format(block) + "10" + hexUpper(data)
    }

    /**
     * APDU baca bergaya PCSC: `FF B0 00 <block> 10`.
     */
    fun buildPcscRead(block: Int): String {
        require(block in 0..63) { "blok di luar 0..63: $block" }
        return "FFB000" + "%02X".format(block) + "10"
    }

    /**
     * APDU autentikasi bergaya PCSC: `FF 86 00 00 05 01 00 <block> <keyType> 00`.
     *
     * @param keyType `0x60` = Key A, `0x61` = Key B (encoding PCSC MIFARE).
     */
    fun buildPcscAuth(block: Int, keyType: Int): String {
        require(block in 0..63) { "blok di luar 0..63: $block" }
        return "FF860000050100" + "%02X".format(block) + "%02X".format(keyType) + "00"
    }

    /**
     * APDU muat kunci bergaya PCSC: `FF 82 00 00 06 <6 byte kunci>`.
     */
    fun buildPcscLoadKey(key: ByteArray): String {
        require(key.size == 6) { "kunci harus 6 byte, bukan ${key.size}" }
        return "FF82000006" + hexUpper(key)
    }

    /** Byte array ke hex uppercase. */
    fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
