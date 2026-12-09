package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ DUMP KARTU LENGKAP (read-only) — Sesi C Tahap 7, 9 Des 2026
 *
 * Jalur **pure DECARD** (bukan engine MDD) — sama seperti `SectorAuthProbe`
 * yang terbukti bekerja.
 *
 * Untuk tiap sektor 0..15:
 * 1. auth dengan kunci **factory `FF×6`** (kunci sektor kartu venue — dibuktikan
 *    oleh source vendor: `DEFAULT_KEY_A = b'\xff'*6` di `_D8UIDReader.py`);
 * 2. baca 4 blok sektor itu (blok 4*s .. 4*s+3) dan catat hex mentahnya;
 * 3. tandai blok trailer (4*s+3) — byte 0..5 = Key A sektor.
 *
 * Hasilnya: peta kartu lengkap + **backup** isi kartu + lokasi `cardExpirity`.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.CARD_FULL_DUMP
 * ```
 */
object VendorCardFullDumpProbe {

    private const val TAG = "VendorCardDump"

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

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context) {
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing aktif di proses ini (jalankan tanpa UI LOKET)")
            return
        }
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        if (!loaded) {
            Log.e(TAG, "probe: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }
        val openResult = openReader(app)
        if (openResult <= 0) {
            Log.e(TAG, "probe: reader tidak bisa dibuka (dc_open=$openResult)")
            return
        }
        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uid")

        val targetExpiry = 1796342903L // cardExpirity kartu ini
        val targetTicket = 1771457352L  // ticketExpirity
        val hits = mutableListOf<String>()

        for (sector in 0 until 16) {
            ensureCardSelected()
            val authed = tryAuth(FACTORY_KEY, sector, "ff6 s$sector")
            for (b in 0 until 4) {
                val block = sector * 4 + b
                val hex = if (authed) readBlockHex(block) else "NOAUTH"
                val isTrailer = b == 3
                Log.i(
                    TAG,
                    "probe: S%02d B%02d%s %s".format(
                        sector, block,
                        if (isTrailer) "(trailer)" else "        ",
                        hex,
                    ),
                )
                if (hex.length == 32) {
                    val le = targetExpiry.toString(16).padStart(8, '0')
                        .chunked(2).reversed().joinToString("")
                    val leT = targetTicket.toString(16).padStart(8, '0')
                        .chunked(2).reversed().joinToString("")
                    val be = targetExpiry.toString(16).padStart(8, '0').uppercase()
                    val beT = targetTicket.toString(16).padStart(8, '0').uppercase()
                    if (hex.contains(le)) hits += "blok $block berisi cardExpirity (LE $le)"
                    if (hex.contains(be)) hits += "blok $block berisi cardExpirity (BE $be)"
                    if (hex.contains(leT)) hits += "blok $block berisi ticketExpirity (LE $leT)"
                    if (hex.contains(beT)) hits += "blok $block berisi ticketExpirity (BE $beT)"
                }
            }
        }
        Log.i(TAG, "probe: === PENCOCOKAN EXPIRY ===")
        if (hits.isEmpty()) Log.i(TAG, "probe: cardExpirity/ticketExpirity TIDAK ditemukan di blok mana pun")
        else hits.forEach { Log.i(TAG, "probe: $it") }
        runCatching { BasicOper.dc_halt() }
    }

    private fun tryAuth(key: ByteArray, sector: Int, label: String): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse { return false }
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

    private fun readBlockHex(block: Int): String {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return "ERR" }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return if (hex.length >= 32) hex.takeLast(32) else "SHORT:${raw.take(12)}"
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
                Log.i(TAG, "probe: KARTU TERDETEKTI uid=${uid.ifEmpty { "(kosong)" }}")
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
}
