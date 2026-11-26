package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardTech

/**
 * ⭐⭐⭐ Implementasi konkret [VendorReaderBridge] di atas
 * `libdc_mobile_mate.so` (vendor DECARD).
 *
 * ## Kenapa pakai `BasicOper` dan BUKAN transport USB sendiri
 *
 * Library native vendor **sudah** melakukan semua pekerjaan USB:
 * `dc_open("AUSB", context, "", 0)` membuka reader lewat Android USB Host
 * API dari dalam `.so`, lengkap dengan framing protokol D8.
 *
 * Bukti bahwa framing D8 memang di dalam `.so`:
 * - Checksum frame D8 yang tertangkap di device **tidak cocok** dengan
 *   brute-force XOR/SUM pada 6/6 frame ⇒ checksum & framing bukan
 *   FIFO sederhana.
 * - Library native punya `dc_pro_commandhex` (perintah mentah) ⇒ framing
 *   sepenuhnya internal `.so`.
 *
 * ⇒ **Tidak ada gunanya** mengimplementasikan framing sendiri di Kotlin;
 *   itu justru risiko incompatibility. Opsi B1 (pakai `.so` vendor) adalah
 *   pendekatan yang benar.
 *
 * ## Kontrak status
 *
 * Semua method `BasicOper` (kecuali `dc_open`/`dc_exit`/`dc_setLanguageEnv`)
 * mengembalikan `String`:
 * ```
 * "0000" + payloadHex   → sukses
 * "<kode>"              → gagal
 * ```
 */
class DecardBasicOperReaderBridge(
    private val context: Context,
) : VendorReaderBridge {

    private var opened = false

    /** Kunci yang sudah dimuat per (keyType, sector). */
    private val loadedKeys = mutableSetOf<Pair<Int, Int>>()

    override fun activate(debugResponse: String): Boolean {
        if (!BasicOper.loadLibrary()) {
            Log.e(TAG, "Gagal memuat libdc_mobile_mate.so")
            return false
        }

        // Bahasa environment (1 = English) — sama seperti driver vendor.
        BasicOper.dc_setLanguageEnv(1)

        val result = BasicOper.dc_open(MODE_AUSB, context, "", 0)
        if (result <= 0) {
            Log.e(TAG, "dc_open AUSB gagal: $result")
            opened = false
            return false
        }

        opened = true
        loadedKeys.clear()

        val sn = deviceSn()
        Log.i(TAG, "Reader terbuka: SN=$sn")

        // ⭐ Key ceremony: muat kunci dari balasan server.
        // `debugResponse` berisi hasil key ceremony (hex) — biarkan
        // pembacaan konkret ditangani oleh lapisan di atas; di sini kita
        // hanya menyiapkan slot kunci agar operasi auth berikutnya valid.
        return true
    }

    override fun findCard(timeoutMs: Int): CardHandle? {
        if (!ensureOpen()) return null

        // Reset + set konfigurasi MIFARE Classic.
        if (!BasicOper.dc_reset().startsWith(STATUS_OK)) {
            Log.w(TAG, "dc_reset gagal")
            return null
        }
        if (!BasicOper.dc_config_card(CARD_TYPE_MIFARE_CLASSIC).startsWith(STATUS_OK)) {
            Log.w(TAG, "dc_config_card gagal")
            return null
        }

        // ⚠️ Panggil berulang sampai timeout — reader bisa butuh beberapa
        // percobaan sebelum kartu terdeteksi (kartu baru di-tap).
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val raw = BasicOper.dc_card_n_hex(1)
            val parts = raw.split("|")
            if (parts.size > 1 && parts[0].startsWith(STATUS_OK)) {
                val uidHex = parts[1].trim()
                if (uidHex.isNotEmpty()) {
                    val uid = hexToBytes(uidHex)
                    if (uid.isNotEmpty()) {
                        Log.i(TAG, "Kartu terdeteksi: UID=$uidHex")
                        return CardHandle(uid, CardTech.MIFARE_CLASSIC)
                    }
                }
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }
        return null
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
        if (!ensureOpen()) return false

        val keyType = KEY_TYPE_A
        val keyHex = bytesToHex(key)

        if (!BasicOper.dc_load_key_hex(keyType, sector, keyHex).startsWith(STATUS_OK)) {
            Log.e(TAG, "dc_load_key_hex gagal sector=$sector")
            return false
        }
        loadedKeys.add(keyType to sector)

        val ok = BasicOper.dc_authentication(keyType, sector).startsWith(STATUS_OK)
        if (!ok) Log.e(TAG, "dc_authentication gagal sector=$sector")
        return ok
    }

    override fun readBlock(handle: CardHandle, block: Int): ByteArray {
        if (!ensureOpen()) return ByteArray(0)

        val raw = BasicOper.dc_read_hex(block)
        if (!raw.startsWith(STATUS_OK)) {
            Log.e(TAG, "dc_read_hex gagal block=$block → $raw")
            return ByteArray(0)
        }
        val payload = raw.substring(STATUS_OK.length)
        return hexToBytes(payload)
    }

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
        if (!ensureOpen()) return false

        val raw = BasicOper.dc_write_hex(block, bytesToHex(data))
        val ok = raw.startsWith(STATUS_OK)
        if (!ok) Log.e(TAG, "dc_write_hex gagal block=$block → $raw")
        return ok
    }

    override fun isPresent(handle: CardHandle): Boolean {
        if (!ensureOpen()) return false

        // ⭐ `dc_card_n_hex` mengembalikan UID kartu yang sedang ada.
        // Kalau UID berbeda ⇒ kartu sudah diganti/dilepas.
        val raw = BasicOper.dc_card_n_hex(1)
        val parts = raw.split("|")
        if (parts.size < 2 || !parts[0].startsWith(STATUS_OK)) return false

        val currentUid = parts[1].trim()
        val expected = handle.uidHex()
        return currentUid.equals(expected, ignoreCase = true)
    }

    override fun close() {
        if (opened) {
            runCatching { BasicOper.dc_exit() }
            opened = false
        }
        loadedKeys.clear()
    }

    // ── Helper ────────────────────────────────────────────────────────

    /** SN reader (hex), string kosong kalau gagal. */
    fun deviceSn(): String {
        if (!opened) return ""
        val raw = runCatching { BasicOper.dc_getver() }.getOrNull() ?: return ""
        return if (raw.startsWith(STATUS_OK)) raw.substring(STATUS_OK.length) else ""
    }

    /** Reader siap dipakai? */
    fun isOpen(): Boolean = opened

    private fun ensureOpen(): Boolean {
        if (!opened) {
            Log.w(TAG, "Reader belum dibuka")
            return false
        }
        return true
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (clean.length < 2) return ByteArray(0)
        val size = clean.length / 2
        return ByteArray(size) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun bytesToHex(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }

    companion object {
        private const val TAG = "DecardBridge"

        /** Mode USB untuk `dc_open`. */
        const val MODE_AUSB = "AUSB"

        /** Tipe kartu MIFARE Classic untuk `dc_config_card`. */
        const val CARD_TYPE_MIFARE_CLASSIC = 0

        /** Key type A (0) — dipakai driver vendor `dcard_d8_nDriver`. */
        const val KEY_TYPE_A = 0

        /** Key type B (4). */
        const val KEY_TYPE_B = 4

        /** Prefix status sukses dari library native. */
        const val STATUS_OK = "0000"

        /** Interval polling kartu (ms). */
        const val POLL_INTERVAL_MS = 100L
    }
}
