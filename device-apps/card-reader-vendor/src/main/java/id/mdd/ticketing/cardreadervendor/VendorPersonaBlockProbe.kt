package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import id.mdd.ticketing.shared.card.ValueBlockCrc
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PATCH BLOK PERSONA — perpanjangan masa berlaku kartu (WRITE)
 * (Sesi C Tahap 7, 9 Des 2026)
 *
 * ⭐⭐⭐ PETA BLOK (terverifikasi dari dump 64 blok + source vendor)
 * ---------------------------------------------------------------------------
 * ```
 * blok 8 = [4B salt][4B cardExpirity  BE][4B 00010000][4B CRC-LE]
 * blok 9 = [4B salt][4B ticketExpirity BE][4B 00000000][4B CRC-LE]
 * ```
 * - `salt` = 4 byte sama di kedua blok (`639E6F31`) → **tidak diubah**.
 * - expiry disimpan **big-endian** di byte 4..7.
 * - CRC = `crc32(zlib, data[0..11])` → **4 byte little-endian** di byte 12..15
 *   (terbukti ✅ pada blok 8, 9, 10, 12, 13, 14, 16, 17, 18, 38).
 *
 * Yang dilakukan:
 * 1. auth sektor 2 dengan `FF×6` (kunci sektor kartu venue — `DEFAULT_KEY_A`
 *    di source vendor `_D8UIDReader.py`),
 * 2. baca blok 8 & 9, ganti field expiry (byte 4..7) dengan epoch baru,
 * 3. hitung ulang CRC byte 12..15,
 * 4. tulis ulang bloknya, lalu **baca balik** & verifikasi CRC + expiry.
 *
 * ⚠️ WRITE ke kartu fisik — hanya atas izin eksplisit (Aji, 9 Des 2026).
 * Backup penuh 64 blok ada di log probe `CARD_FULL_DUMP`.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.PERSONA_BLOCK_PATCH
 * # opsional: --ei expiry <epoch absolut>   (default: now + 365 hari)
 * #           --es blocks "8,9"             (default: 8,9)
 * ```
 */
object VendorPersonaBlockProbe {

    private const val TAG = "VendorPersona"

    private val running = AtomicBoolean(false)

    private val FACTORY_KEY = ByteArray(6) { 0xFF.toByte() }

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"
    private const val OPEN_RETRY = 3
    private const val OPEN_RETRY_DELAY_MS = 500L
    private const val CARD_POLL_TIMEOUT_MS = 8000L
    private const val CARD_POLL_INTERVAL_MS = 200L
    private const val SELECT_RETRY = 3
    private const val SELECT_RETRY_DELAY_MS = 200L

    /** Default: sekarang + 365 hari. */
    private const val DEFAULT_DELTA_SEC = 31536000L

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context, intent) }.start()
        }
    }

    fun run(context: Context, intent: Intent? = null) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan")
            return
        }
        try {
            runInner(context.applicationContext, intent)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context, intent: Intent?) {
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing aktif di proses ini — jalankan tanpa UI LOKET")
            return
        }
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        if (!loaded) {
            Log.e(TAG, "probe: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }
        if (openReader(app) <= 0) {
            Log.e(TAG, "probe: reader tidak bisa dibuka")
            return
        }
        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uid")

        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        val absoluteOverride = intent?.getLongExtra("expiry", 0L) ?: 0L
        val expiry = if (absoluteOverride > 0L) {
            absoluteOverride.toInt()
        } else {
            (cSessionId.toLong() + DEFAULT_DELTA_SEC).toInt()
        }
        val blocks = (intent?.getStringExtra("blocks") ?: "8,9")
            .split(",").mapNotNull { it.trim().toIntOrNull() }
        Log.i(TAG, "probe: expiry baru=$expiry (${iso(expiry.toLong() and 0xFFFFFFFFL)}) blok=$blocks")

        // ⭐ Mode scan: tulis ulang ISI YANG SAMA (no-op, aman) untuk memetakan
        //   blok mana yang boleh ditulis (permission/access bits).
        if (intent?.getStringExtra("scan") == "1") {
            runWriteScan()
            runCatching { BasicOper.dc_halt() }
            return
        }

        for (block in blocks) {
            val sector = block / 4
            ensureCardSelected()
            val authed = tryAuth(FACTORY_KEY, sector, "ff6 s$sector")
            if (!authed) {
                Log.w(TAG, "probe: auth sektor $sector GAGAL — blok $block dilewati")
                continue
            }
            val before = readBlock(block)
            if (before == null) {
                Log.w(TAG, "probe: blok $block tidak terbaca — dilewati")
                continue
            }
            Log.i(TAG, "probe: blok $block SEBELUM = ${hexOf(before)}")

            val patched = patchExpiry(before, expiry)
            Log.i(TAG, "probe: blok $block SESUDAH = ${hexOf(patched)}")
            val ok = writeBlock(block, patched)
            Log.i(TAG, "probe: tulis blok $block -> ${if (ok) "OK" else "GAGAL"}")

            ensureCardSelected()
            tryAuth(FACTORY_KEY, sector, "ff6 s$sector reauth")
            val after = readBlock(block)
            if (after == null) {
                Log.w(TAG, "probe: blok $block tidak bisa dibaca ulang")
                continue
            }
            val expBack = readExpiry(after)
            val crcOk = crcMatches(after)
            Log.i(
                TAG,
                "probe: blok $block VERIFIKASI: expiry-terbaca=$expBack crc-ok=$crcOk hex=${hexOf(after)}",
            )
        }
        runCatching { BasicOper.dc_halt() }
    }


    /** Byte array → hex uppercase. */
    private fun hexOf(data: ByteArray): String =
        data.joinToString("") { "%02X".format(it) }


    /**
     * ⭐ Scan permission: tulis ulang isi blok yang sama (no-op) & laporkan status.
     *
     * Aman: isi blok tidak berubah, jadi kartu tetap utuh.
     */
    private fun runWriteScan() {
        Log.i(TAG, "probe: === SCAN WRITE NO-OP (blok 0..15) ===")
        for (block in 0 until 16) {
            val sector = block / 4
            ensureCardSelected()
            val authed = tryAuth(FACTORY_KEY, sector, "ff6 s$sector")
            if (!authed) {
                Log.i(TAG, "probe: blok %02d → auth GAGAL".format(block))
                continue
            }
            val cur = readBlock(block)
            if (cur == null) {
                Log.i(TAG, "probe: blok %02d → baca GAGAL".format(block))
                continue
            }
            val raw = runCatching { BasicOper.dc_write_hex(block, hexOf(cur)) }.getOrElse { "ERR" }
            Log.i(
                TAG,
                "probe: blok %02d s%02d → write status=%s %s".format(
                    block, sector, raw.take(8),
                    if (raw.startsWith("0000")) "✅ BISA-TULIS" else "❌ ditolak",
                ),
            )
        }
    }

    /** Ganti field expiry (byte 4..7, big-endian) + hitung ulang CRC (byte 12..15). */
    private fun patchExpiry(block: ByteArray, expiry: Int): ByteArray {
        val out = block.copyOf()
        out[4] = ((expiry ushr 24) and 0xFF).toByte()
        out[5] = ((expiry ushr 16) and 0xFF).toByte()
        out[6] = ((expiry ushr 8) and 0xFF).toByte()
        out[7] = (expiry and 0xFF).toByte()
        val crc = ValueBlockCrc.crc32Seeded(out.copyOfRange(0, 12), 0)
        out[12] = (crc and 0xFF).toByte()
        out[13] = ((crc ushr 8) and 0xFF).toByte()
        out[14] = ((crc ushr 16) and 0xFF).toByte()
        out[15] = ((crc ushr 24) and 0xFF).toByte()
        return out
    }

    /** Baca field expiry (byte 4..7, big-endian). */
    private fun readExpiry(block: ByteArray): Long =
        ((block[4].toLong() and 0xFF) shl 24) or
            ((block[5].toLong() and 0xFF) shl 16) or
            ((block[6].toLong() and 0xFF) shl 8) or
            (block[7].toLong() and 0xFF)

    /** CRC tersimpan little-endian di byte 12..15. */
    private fun crcMatches(block: ByteArray): Boolean {
        val crc = ValueBlockCrc.crc32Seeded(block.copyOfRange(0, 12), 0)
        return (crc and 0xFF) == (block[12].toLong() and 0xFF) &&
            ((crc ushr 8) and 0xFF) == (block[13].toLong() and 0xFF) &&
            ((crc ushr 16) and 0xFF) == (block[14].toLong() and 0xFF) &&
            ((crc ushr 24) and 0xFF) == (block[15].toLong() and 0xFF)
    }

    private fun tryAuth(key: ByteArray, sector: Int, label: String): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }.getOrElse { return false }
        if (!loaded.startsWith("0000")) {
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse { false }
        if (!authed) runCatching { BasicOper.dc_halt() }
        return authed
    }

    private fun readBlock(block: Int): ByteArray? {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return null }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (!raw.startsWith("0000") || hex.length < 32) return null
        val payload = hex.takeLast(32)
        return ByteArray(16) { i -> payload.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun writeBlock(block: Int, data: ByteArray): Boolean {
        val hex = data.joinToString("") { "%02X".format(it) }
        val raw = runCatching { BasicOper.dc_write_hex(block, hex) }.getOrElse { return false }
        return raw.startsWith("0000")
    }

    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..OPEN_RETRY) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }.getOrElse { 0 }
            Log.i(TAG, "probe: dc_open($OPEN_MODE) = $result (percobaan $attempt)")
            if (result > 0) break
            if (attempt < OPEN_RETRY) Thread.sleep(OPEN_RETRY_DELAY_MS)
        }
        return result
    }

    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + CARD_POLL_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            val status = raw.substringBefore('|')
            val uid = raw.substringAfter('|', "").trim()
            if (status.startsWith("0000")) {
                Log.i(TAG, "probe: KARTU TERDETEKSI uid=${uid.ifEmpty { "(kosong)" }}")
                return uid
            }
            Thread.sleep(CARD_POLL_INTERVAL_MS)
        }
        return null
    }

    private fun ensureCardSelected(): Boolean {
        for (attempt in 1..SELECT_RETRY) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
            if (raw.substringBefore('|').startsWith("0000")) return true
            if (attempt < SELECT_RETRY) Thread.sleep(SELECT_RETRY_DELAY_MS)
        }
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
        return raw.substringBefore('|').startsWith("0000")
    }

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
