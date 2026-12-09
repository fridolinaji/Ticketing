package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE URUTAN TULIS MIFARE (Sesi C Tahap 7, 9 Des 2026)
 *
 * ⭐⭐⭐ LATAR BELAKANG
 * -------------------
 * Semua percobaan tulis pada kartu venue ditolak `FFFF`:
 * - `dc_write_hex` pada blok 0..15 → `FFFF`
 * - `dc_increment`/`dc_decrement` pada value block (blok 12) → `FFFF`
 *
 * padahal auth sektor dengan `FF×6` **berhasil** (`0000`).
 *
 * Hipotesis: **MIFARE Classic punya "write counter" per sektor** — setiap
 * perintah tulis hanya diterima untuk blok tertentu, dan urutan tulis
 * (biasanya **descending per sektor**) WAJIB diikuti. Menulis blok 8
 * langsung setelah auth ⇒ ditolak.
 *
 * ⭐⭐⭐ PROBE INI AMAN
 * --------------------
 * Semua percobaan awal menulis **isi blok yang SAMA** (no-op) supaya
 * isi kartu tidak berubah kalau ternyata urutan benar. Konten hanya
 * berubah di blok terakhir (blok 8 = expiry), dan itupun dibaca ulang
 * untuk verifikasi.
 *
 * ⭐ RENCANA
 * ---------
 * 1. Auth sektor 2 dengan `FF×6`.
 * 2. Coba urutan tulis: `[11]`, `[11,10,9]`, `[15,14,13,12,11,10,9]`,
 *    `[9]`, `[10,9]` — tiap tulis diverifikasi (isi + status).
 * 3. Kalau ada urutan yang berhasil → tulis blok 8 dengan expiry baru
 *    + CRC dihitung ulang, lalu verifikasi baca ulang.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.WRITE_ORDER_PROBE
 * # opsional: --es stage order|patch   (default: order lalu patch)
 * ```
 */
object VendorWriteOrderProbe {

    private const val TAG = "WriteOrder"

    private val running = AtomicBoolean(false)

    private val FACTORY_KEY = ByteArray(6) { 0xFF.toByte() }

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"

    /** Delta default: sekarang + 365 hari. */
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
            Log.w(TAG, "probe: dilewati — engine ticketing aktif di proses ini")
            return
        }
        if (!runCatching { BasicOper.loadLibrary() }.getOrDefault(false)) {
            Log.e(TAG, "probe: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }
        val opened = runCatching { BasicOper.dc_open(OPEN_MODE, app, READER_PATH, 0) }.getOrDefault(0)
        Log.i(TAG, "probe: dc_open = $opened")
        if (opened <= 0) return
        selectCard()

        // ── Kumpulkan isi blok yang relevan ──────────────────────────
        val content = HashMap<Int, ByteArray>()
        for (b in intArrayOf(8, 9, 10, 11, 12, 13, 14, 15)) {
            authSector(b / 4)
            val data = readBlock(b)
            if (data != null) content[b] = data
        }
        Log.i(TAG, "probe: isi terbaca = ${content.keys.sorted()}")

        // ── Uji kandidat urutan tulis (no-op) ─────────────────────────
        val orders = listOf(
            intArrayOf(11),
            intArrayOf(9),
            intArrayOf(10, 9),
            intArrayOf(11, 10, 9),
            intArrayOf(15, 14, 13, 12, 11, 10, 9),
        )
        var winningOrder: IntArray? = null
        for (order in orders) {
            selectCard()
            var okAll = true
            val detail = StringBuilder()
            for (b in order) {
                val data = content[b]
                if (data == null) {
                    okAll = false
                    detail.append(" b$b=?").toString()
                    break
                }
                authSector(b / 4)
                val status = writeBlock(b, data)
                detail.append(" b$b=").append(status.take(4))
                if (!status.startsWith("0000")) {
                    okAll = false
                    break
                }
            }
            Log.i(TAG, "probe: urutan ${order.joinToString(",")} → $detail ${if (okAll) "✅ BERHASIL" else "❌"}")
            if (okAll) {
                winningOrder = order
                break
            }
        }

        if (winningOrder == null) {
            Log.w(TAG, "probe: tidak ada urutan tulis yang diterima")
            runCatching { BasicOper.dc_halt() }
            return
        }

        // ── Patch blok 8 (expiry) memakai urutan yang berhasil ───────
        val cSessionId = (System.currentTimeMillis() / 1000L).toInt()
        val absoluteOverride = intent?.getLongExtra("expiry", 0L) ?: 0L
        val expiry = if (absoluteOverride > 0L) {
            absoluteOverride.toInt()
        } else {
            (cSessionId.toLong() + DEFAULT_DELTA_SEC).toInt()
        }
        val block8 = content[8] ?: run {
            Log.e(TAG, "probe: isi blok 8 tidak terbaca")
            return
        }
        val patched = patchExpiry(block8, expiry)
        Log.i(TAG, "probe: blok 8 SEBELUM = ${hexOf(block8)}")
        Log.i(TAG, "probe: blok 8 SESUDAH = ${hexOf(patched)}  expiry=${iso(expiry.toLong())}")

        selectCard()
        var written = false
        for (b in winningOrder) {
            authSector(b / 4)
            val data = if (b == 8) patched else content[b]
            val status = writeBlock(b, data!!)
            if (!status.startsWith("0000")) {
                Log.w(TAG, "probe: tulis blok $b GAGAL (${status.take(8)})")
                break
            }
            if (b == 8) written = true
        }
        Log.i(TAG, "probe: tulis blok 8 = ${if (written) "BERHASIL" else "GAGAL"}")

        // Verifikasi baca ulang
        authSector(2)
        val back = readBlock(8)
        Log.i(
            TAG,
            "probe: VERIFIKASI blok 8 = ${back?.let { hexOf(it) }} " +
                "expiry-terbaca=${back?.let { readExpiry(it) }} crc-ok=${back?.let { crcMatches(it) }}",
        )
        runCatching { BasicOper.dc_halt() }
    }

    // ── util ────────────────────────────────────────────────────────────
    private fun selectCard() {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(400)
        runCatching { BasicOper.dc_card_n_hex(1) }
    }

    private fun authSector(sector: Int): Boolean {
        val loaded = runCatching { BasicOper.dc_load_key_hex(0, sector, hexOf(FACTORY_KEY)) }
            .getOrDefault("")
        if (!loaded.startsWith("0000")) return false
        val authed = runCatching { BasicOper.dc_authentication(0, sector) }.getOrDefault("")
        return authed.startsWith("0000")
    }

    private fun readBlock(block: Int): ByteArray? {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return null }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (!raw.startsWith("0000") || hex.length < 32) return null
        val payload = hex.takeLast(32)
        return ByteArray(16) { i -> payload.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun writeBlock(block: Int, data: ByteArray): String =
        runCatching { BasicOper.dc_write_hex(block, hexOf(data)) }.getOrDefault("ERR")

    /** Ganti expiry (byte 4..7, big-endian) + CRC little-endian (byte 12..15). */
    private fun patchExpiry(block: ByteArray, expiry: Int): ByteArray {
        val out = block.copyOf()
        out[4] = ((expiry ushr 24) and 0xFF).toByte()
        out[5] = ((expiry ushr 16) and 0xFF).toByte()
        out[6] = ((expiry ushr 8) and 0xFF).toByte()
        out[7] = (expiry and 0xFF).toByte()
        val crc = crc32(out.copyOfRange(0, 12))
        out[12] = (crc and 0xFF).toByte()
        out[13] = ((crc ushr 8) and 0xFF).toByte()
        out[14] = ((crc ushr 16) and 0xFF).toByte()
        out[15] = ((crc ushr 24) and 0xFF).toByte()
        return out
    }

    private fun readExpiry(block: ByteArray): Long =
        ((block[4].toLong() and 0xFF) shl 24) or
            ((block[5].toLong() and 0xFF) shl 16) or
            ((block[6].toLong() and 0xFF) shl 8) or
            (block[7].toLong() and 0xFF)

    private fun crcMatches(block: ByteArray): Boolean {
        val crc = crc32(block.copyOfRange(0, 12))
        return (crc and 0xFF) == (block[12].toLong() and 0xFF) &&
            ((crc ushr 8) and 0xFF) == (block[13].toLong() and 0xFF) &&
            ((crc ushr 16) and 0xFF) == (block[14].toLong() and 0xFF) &&
            ((crc ushr 24) and 0xFF) == (block[15].toLong() and 0xFF)
    }

    /** CRC32 (zlib) little-endian. */
    private fun crc32(data: ByteArray): Long {
        val table = IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
            c
        }
        var crc = 0xFFFFFFFF.toInt()
        for (b in data) {
            crc = table[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        }
        return (crc xor 0xFFFFFFFF.toInt()).toLong() and 0xFFFFFFFFL
    }

    private fun hexOf(data: ByteArray): String = data.joinToString("") { "%02X".format(it) }

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
