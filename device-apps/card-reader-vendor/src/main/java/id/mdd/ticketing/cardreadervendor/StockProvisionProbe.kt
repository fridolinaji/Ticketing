package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE PROVISIONING STOCK (15 Des 2026) — jalur tulis yang **belum pernah
 * diuji fair** sebelumnya.
 *
 * ⭐⭐⭐ KENAPA PROBE INI PERLU ADA
 * --------------------------------
 * Semua uji tulis stock sebelumnya (Sesi I, PC pyscard) menghasilkan `6300`.
 * Tapi urutan percobaannya **terkontaminasi**:
 * ```
 * 1. MATRIKS AUTH    → Key A `FF`×6 LOLOS di 16/16 sektor            (9000)
 * 2. SWEEP TURUNAN  → 15.360 auth Key A + Key B, SEMUA gagal         (6300)
 * 3. UJI WRITE NO-OP → SEMUA ditolak                                  (6300)
 * ```
 * Di MIFARE Classic, **3× auth gagal beruntun dengan Key A yang sama
 * memblokir Key A pada kartu tersebut sampai kartu di-power-cycle** (dicabut
 * dan dipasang lagi). Langkah 2 melakukan ribuan auth gagal ⇒ saat langkah 3
 * berjalan, Key A **sudah terkunci**. Jadi `6300` di langkah 3 **tidak**
 * membuktikan access bits menolak tulis.
 *
 * ⭐ Probe ini mengulang dengan urutan BENAR (jalur DECARD murni, sama seperti
 * `VendorCardFullDumpProbe` yang terbukti menghasilkan dump 64/64):
 * 1. **Power-cycle** (`dc_reset` + `dc_config_card(0)` + select ulang) —
 *    matikan RF ⇒ kartu kehilangan daya ⇒ counter auth ter-reset.
 * 2. **SATU** auth Key A `FF`×6 per sektor (bukan ribuan).
 * 3. Backup 64 blok (auth per sektor) ⇒ file di `files/dumps/`.
 * 4. Write **no-op** (byte identik) ke blok 4 (slot working key) ⇒ read-back.
 * 5. Kalau no-op **berhasil** ⇒ tulis working key venue (MDD_WK) ke blok 4 ⇒
 *    read-back ⇒ diff 64 blok ⇒ sesi native (apakah kartu kini terbaca venue).
 * 6. Kalau no-op **gagal** ⇒ kartu stock menolak tulis dengan Key A ⇒
 *    provisioning stock harus lewat Key B turunan master (jalur tool vendor PC).
 *
 * ⭐⭐⭐ KEAMANAN (fail-closed, tidak merusak kartu)
 * --------------------------------------------------
 * - **Backup 64 blok** ditulis ke `files/dumps/` SEBELUM write apa pun.
 * - No-op write memakai **byte identik** dengan isi kartu ⇒ tidak mengubah isi
 *   kartu walau sukses.
 * - Write working key hanya jalan kalau no-op terbukti sukses.
 * - Tidak pernah mencetak nilai kunci — hanya sidik jari SHA-256 6 hex.
 * - Gagal di tengah ⇒ berhenti, tidak ada write lanjutan.
 */
object StockProvisionProbe {

    private const val TAG = "StockProvision"

    private const val PAYLOAD_VENUE = "vendor_dr.hex"
    private const val DUMP_DIR = "dumps"
    private const val KEY_BLOCK = 4
    private const val TEST_BLOCK = 4   // ⭐ slot working key (vendor tulis blok 4)
    private const val WORKING_KEY_LEN = 16

    private val KEY_A_FACTORY = ByteArray(6) { 0xFF.toByte() }

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"
    private const val OPEN_RETRY = 3
    private const val CARD_POLL_TIMEOUT_MS = 8000L
    private const val CARD_POLL_INTERVAL_MS = 200L
    private const val SELECT_RETRY = 3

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
            Log.e(TAG, "probe: gagal: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context) {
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

        // ── 1) POWER-CYCLE: matikan RF ⇒ kartu kehilangan daya ⇒ counter auth reset ──
        Log.i(TAG, "probe: power-cycle kartu (dc_reset + dc_config_card)")
        powerCycle()
        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader setelah power-cycle")
            return
        }
        Log.i(TAG, "probe: uid=$uid")

        // ── 2) BACKUP 64 blok (auth per sektor) ─────────────────────────
        val backup = dumpAllBlocks()
        if (backup == null) {
            Log.e(TAG, "probe: backup 64 blok GAGAL — STOP (tidak ada write)")
            return
        }
        val dumpDir = File(app.filesDir, DUMP_DIR)
        dumpDir.mkdirs()
        val dumpFile = File(dumpDir, "pre-provision-$uid.txt")
        dumpFile.writeText(
            buildString {
                appendLine("# backup 64 blok SEBELUM provisioning — $uid")
                backup.forEachIndexed { i, d ->
                    appendLine("B%02d %s".format(i, d.joinToString("") { "%02X".format(it) }))
                }
            },
        )
        Log.i(TAG, "probe: backup 64 blok → ${dumpFile.name} (${dumpFile.length()} byte)")

        // ── 3) POWER-CYCLE lagi lalu SATU auth (counter auth masih fresh) ──
        powerCycle()
        if (pollForCard() == null) {
            Log.e(TAG, "probe: kartu hilang setelah power-cycle kedua")
            return
        }
        ensureCardSelected()
        val authed = authSector(KEY_A_FACTORY, 1)
        Log.i(TAG, "probe: auth Key A(FF×6) sektor 1 = $authed")
        if (!authed) {
            Log.e(TAG, "probe: auth gagal → STOP (tidak ada write)")
            return
        }

        // ── 4) WRITE NO-OP (byte identik) ke blok 5 ─────────────────────
        val testContent = backup[TEST_BLOCK]
        val noOpHex = testContent.joinToString("") { "%02X".format(it) }
        val noOpStatus = runCatching { BasicOper.dc_write_hex(TEST_BLOCK, noOpHex) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(
            TAG,
            "probe: no-op write blok $TEST_BLOCK status=${noOpStatus.take(10)} " +
                "→ ${if (noOpStatus.startsWith("0000")) "JALUR TULIS HIDUP" else "JALUR TULIS MATI"}",
        )

        ensureCardSelected()
        authSector(KEY_A_FACTORY, 1)
        val afterNoOp = readBlockHex(TEST_BLOCK)
        val same = afterNoOp == noOpHex
        Log.i(TAG, "probe: read-back no-op = ${if (same) "IDENTIK (tidak merusak)" else "BEDA"}")

        if (!noOpStatus.startsWith("0000")) {
            Log.e(
                TAG,
                "probe: VERDICT = tulis dengan Key A ditolak → provisioning stock butuh " +
                    "Key B turunan master (jalur tool vendor PC)",
            )
            return
        }

        // ── 5) Tulis working key venue ke blok 4 ─────────────────────────
        val payloadFile = File(app.filesDir, PAYLOAD_VENUE)
        if (!payloadFile.exists()) {
            Log.w(TAG, "probe: payload venue tidak ada — probe selesai")
            return
        }
        val payload = payloadFile.readText().trim()
        val wk = runCatching {
            val plain = VendorPayloadForge.decrypt(
                payload,
                VendorPayloadForge.buildKey(android.os.Build.SERIAL.orEmpty()),
            )
            VendorPayloadForge.parseFields(plain)["MDD_WK"].orEmpty()
        }.getOrElse {
            Log.e(TAG, "probe: gagal ambil MDD_WK dari payload")
            return
        }
        if (wk.length != WORKING_KEY_LEN * 2) {
            Log.e(TAG, "probe: panjang MDD_WK tidak wajar (${wk.length})")
            return
        }
        Log.i(TAG, "probe: MDD_WK fp=${fingerprint(hexToBytes(wk))}")

        ensureCardSelected()
        if (!authSector(KEY_A_FACTORY, 1)) {
            Log.e(TAG, "probe: auth ulang gagal → STOP sebelum write working key")
            return
        }
        val wkStatus = runCatching { BasicOper.dc_write_hex(KEY_BLOCK, wk) }
            .getOrElse { "ERR ${it.message}" }
        Log.i(TAG, "probe: write working key blok $KEY_BLOCK status=${wkStatus.take(10)}")

        ensureCardSelected()
        authSector(KEY_A_FACTORY, 1)
        val afterKey = readBlockHex(KEY_BLOCK)
        val keyOk = afterKey == wk
        Log.i(
            TAG,
            "probe: read-back blok $KEY_BLOCK = ${if (keyOk) "COCOK" else "BEDA"} " +
                "fp=${fingerprint(hexToBytes(afterKey))}",
        )

        // ── 6) Diff 64 blok vs backup ───────────────────────────────────
        val after = dumpAllBlocks()
        val changed = if (after == null) {
            listOf("(dump ulang gagal)")
        } else {
            (0 until 64).filter { !after[it].contentEquals(backup[it]) }.map { "B%02d".format(it) }
        }
        Log.i(
            TAG,
            "probe: diff 64 blok = " +
                if (changed.isEmpty()) "TIDAK ADA YANG BERUBAH" else changed.joinToString(","),
        )

        // ── 7) Sesi native: apakah kartu kini terbaca venue? ───────────
        runCatching { BasicOper.dc_halt() }
        val engine = MddNativeEngine.shared(app)
        if (engine.activateLibrary()) {
            val session = engine.openVendorSession(payload)
            Log.i(
                TAG,
                "probe: SESI NATIVE ok=${session.ok} keyValidated=${session.keyValidated} " +
                    "err=${session.error}",
            )
            Log.i(
                TAG,
                "probe: VERDICT = " +
                    if (keyOk && session.ok) "✅ WORKING KEY TERTULIS" else "❌ provisioning gagal",
            )
        } else {
            Log.w(TAG, "probe: engine native gagal aktif — verdict hanya dari write")
        }
    }

    /**
     * ⭐ Dump 64 blok lewat jalur DECARD murni: auth per sektor lalu baca
     * 4 blok sektor itu. Mengembalikan `null` kalau ada blok yang tak terbaca
     * (fail-closed ⇒ tidak ada write).
     */
    private fun dumpAllBlocks(): Array<ByteArray>? {
        val out = arrayOfNulls<ByteArray>(64)
        for (sector in 0 until 16) {
            ensureCardSelected()
            val authed = authSector(KEY_A_FACTORY, sector)
            if (!authed) {
                Log.w(TAG, "probe: auth sektor $sector gagal")
                return null
            }
            for (b in 0 until 4) {
                val block = sector * 4 + b
                val hex = readBlockHex(block)
                if (hex.length != 32) {
                    Log.w(TAG, "probe: blok $block tidak terbaca (${hex.take(12)})")
                    return null
                }
                out[block] = hexToBytes(hex)
            }
        }
        return Array(64) { out[it] ?: ByteArray(16) }
    }

    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..OPEN_RETRY) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            Log.i(TAG, "probe: dc_open = $result (percobaan $attempt)")
            if (result > 0) break
            Thread.sleep(500)
        }
        return result
    }

    /** ⭐ Power-cycle: matikan RF + konfigurasi ulang kartu. */
    private fun powerCycle() {
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(1000)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(400)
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
            Thread.sleep(200)
        }
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
        return raw.substringBefore('|').startsWith("0000")
    }

    private fun authSector(key: ByteArray, sector: Int): Boolean {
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
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return "" }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return if (hex.length >= 32) hex.takeLast(32) else ""
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.length < 2) return ByteArray(0)
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    /** Sidik jari SHA-256 6 hex (tidak pernah mencetak nilai kunci). */
    private fun fingerprint(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "?"
        return VendorPayloadForge.fingerprint(bytes)
    }
}
