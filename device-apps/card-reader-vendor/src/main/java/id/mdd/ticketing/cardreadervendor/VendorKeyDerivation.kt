package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ DERIVASI KUNCI SEKTOR MIFARE — algoritme vendor MDD
 * (Sesi C Tahap 7, 9 Des 2026)
 *
 * ⭐⭐⭐ SUMBER: source Python vendor `PersoMCardApp.exe` → `_SecurityLib.py`
 * (decompile dari PyInstaller; fungsi `generate_sam_key`, baris 281-310).
 *
 * ```python
 * def generate_sam_key(sector, uid):
 *     uid = bytes.fromhex(uid[0:8]).decode('utf-8')
 *     key = bytes.fromhex(MK_KEY + MC_KEY + WK_KEY)      # 48 hex = 24 byte
 *     data = binascii.crc32(key, sector)                  # ⭐ CRC32 dengan initial = sector
 *     crc = data.to_bytes(4, 'little')
 *     key = crc + b'\xff\xff'
 *     key_b = b''
 *     key_b += (uid[0] ^ key[0]).to_bytes(1, 'big')
 *     key_b += (uid[1] ^ key[1]).to_bytes(1, 'big')
 *     key_b += (uid[2] ^ key[2]).to_bytes(1, 'big')
 *     key_b += (uid[3] ^ key[3]).to_bytes(1, 'big')
 *     key_b += key[4].to_bytes(1, 'big')
 *     key_b += key[5].to_bytes(1, 'big')
 *     return key_b                                        # 6 byte = kunci sektor (key A)
 * ```
 *
 * ⭐ Arti:
 * - `MK_KEY`/`MC_KEY` = `MDD_MK`/`MDD_MC` (master & MAC key venue).
 * - `WK_KEY` = `MDD_WK` (working key venue).
 * - Kunci sektor **tidak** statis: diturunkan dari UID kartu ⇒ setiap kartu
 *   punya kunci sektor berbeda (diversifikasi MIFARE).
 *
 * ⭐⭐⭐ KONSEKUENSI PENTING
 * - Kartu yang **sector key-nya FF×6** (blank / belum di-aktivasi) TIDAK bisa
 *   diautentikasi oleh native vendor memakai triple venue ⇒ `ERROR_MIFARE_AUTH`.
 * - kartu harus di-*aktivasi* dulu (vendor: `ActivationMCardApp`,
 *   "INJECT KEY → Master Card") ⇒ tulis kunci sektor turunan ke trailer sektor.
 *
 * ⭐ CRC-32 dengan nilai awal diverifikasi identik dengan `binascii.crc32(data, init)`
 * (Python) — dibuktikan pada 4 nilai awal (0/1/5/15) saat penyusunan file ini.
 */
object VendorKeyDerivation {

    /** Tabel CRC-32 terbalik (poly 0xEDB88320) — sama dengan zlib/binascii. */
    private val CRC_TABLE = IntArray(256) { i ->
        var c = i
        repeat(8) {
            c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1
        }
        c
    }

    /**
     * CRC-32 dengan **nilai awal** — identik dengan `binascii.crc32(data, init)`.
     *
     * @param data byte yang dihitung.
     * @param init nilai awal (pada algoritme vendor = nomor sektor).
     */
    fun crc32WithInit(data: ByteArray, init: Int): Int {
        var crc = init xor 0xFFFFFFFF.toInt()
        for (b in data) {
            crc = CRC_TABLE[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        }
        return crc xor 0xFFFFFFFF.toInt()
    }

    /**
     * KCV vendor: 3 byte terakhir CRC-32 (big-endian) → 6 hex uppercase.
     * Sama dengan `binascii.crc32(data).to_bytes(4,'big')[-3:].hex().upper()`.
     */
    fun kcv(data: ByteArray): String {
        val v = crc32WithInit(data, 0)
        val be = ByteArray(4) { i -> ((v ushr (8 * (3 - i))) and 0xFF).toByte() }
        return be.copyOfRange(1, 4).joinToString("") { "%02X".format(it) }
    }

    /**
     * Turunkan kunci sektor (6 byte) dari triple venue + UID kartu.
     *
     * @param mkHex `MDD_MK` (32 hex).
     * @param mcHex `MDD_MC` (32 hex).
     * @param wkHex `MDD_WK` (32 hex).
     * @param uid byte UID kartu (pakai 4 byte pertama, sama seperti `uid[0:8]`).
     * @param sector nomor sektor (0..15).
     * @return kunci 6 byte (key A).
     */
    fun deriveSectorKey(
        mkHex: String,
        mcHex: String,
        wkHex: String,
        uid: ByteArray,
        sector: Int,
    ): ByteArray {
        require(uid.size >= 4) { "UID minimal 4 byte, bukan ${uid.size}" }
        val key = hexToBytes(mkHex + mcHex + wkHex)
        val crc = crc32WithInit(key, sector)
        // to_bytes(4, 'little')
        val crcLe = ByteArray(4) { i -> ((crc ushr (8 * i)) and 0xFF).toByte() }
        val k = crcLe + byteArrayOf(0xFF.toByte(), 0xFF.toByte())
        val out = ByteArray(6)
        for (i in 0 until 4) out[i] = (uid[i].toInt() xor k[i].toInt()).toByte()
        out[4] = k[4]
        out[5] = k[5]
        return out
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        require(clean.length % 2 == 0) { "hex ganjil: ${clean.length}" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
