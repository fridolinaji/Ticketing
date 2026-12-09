package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE DUMP KARTU (read-only) — Sesi C Tahap 6B, 9 Des 2026
 *
 * Dump **64 blok** kartu ticketing (hex) supaya kita punya peta definitif:
 * - di blok mana `cardExpirity` & `ticketExpirity` disimpan,
 * - di blok mana persona (signature / card_number / card_name1 / card_name2),
 * - kunci sektor asli (blok 4, 8, 12, …) sehingga ketahuan apakah kartu
 *   memakai **factory key `FF×6`** atau key turunan `MDD_MK`.
 *
 * 100% READ-ONLY — tidak ada write blok.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.CARD_DUMP_PROBE
 * ```
 */
object VendorCardDumpProbe {

    private const val TAG = "VendorCardDump"

    private val running = AtomicBoolean(false)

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
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }

        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "probe: tidak ada kartu di reader")
            return
        }
        Log.i(TAG, "probe: kartu terdeteksi, mulai dump 64 blok")

        val dump = StringBuilder()
        for (block in 0 until 64) {
            val hex = runCatching { engine.readBlock(block) }
                .getOrNull()
                ?.let { bytes ->
                    bytes.joinToString("") { "%02X".format(it) }
                }
                ?: "ERR"
            val sector = block / 4
            val isTrailer = (block + 1) % 4 == 0
            val tag = if (isTrailer) "TRAILER" else "data   "
            val line = "blok %02d  s%d %s  %s".format(block, sector, tag, hex)
            Log.i(TAG, "probe: $line")
            dump.append(line).append('\n')
        }

        // Ringkasan: cari nilai epoch yang dikenal di dalam blok mana saja.
        val targets = mapOf(
            "cardExpirity=1796342903" to 1796342903.toInt(),
            "ticketExpirity=1771457352" to 1771457352.toInt(),
        )
        for ((label, value) in targets) {
            val needle = "%08X".format(value)
            val hits = dump.toString().lines()
                .filter { it.contains(needle) }
                .map { it.substringAfter("  ").substringBefore("  ") }
            Log.i(TAG, "probe: cari $label (0x$needle) → ${if (hits.isEmpty()) "TIDAK DITEMUKAN" else hits.joinToString(", ")}")
        }

        // Kunci sektor (blok kunci tiap sektor: 4, 8, 12, …) — 6 byte pertama = key A.
        Log.i(TAG, "probe: === RINGKASAN KUNCI SEKTOR (6 byte key A) ===")
        for (sector in 0 until 16) {
            val keyBlock = sector * 4
            val hex = runCatching { engine.readBlock(keyBlock) }
                .getOrNull()
                ?.joinToString("") { "%02X".format(it) }
                ?: "ERR"
            val keyA = if (hex.length >= 12) hex.substring(0, 12) else hex
            Log.i(TAG, "probe: sektor %2d keyBlock %02d keyA=%s %s".format(sector, keyBlock, keyA, if (keyA == "FFFFFFFFFFFF") "(FACTORY)" else ""))
        }

        engine.releaseCard()
    }
}
