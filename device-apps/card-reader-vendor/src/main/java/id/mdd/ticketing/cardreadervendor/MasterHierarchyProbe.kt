package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32

/**
 * ⭐⭐⭐ FASE 3 — PROBE HIERARKI KEY MASTER (READ-ONLY, tanpa write apa pun).
 *
 * ⚠️ Master card `CB77F59F` **read-only**. Probe ini tidak pernah menulis.
 *
 * Latar belakang (hasil dump master 16 Des 2026):
 * - Kartu master `CB77F59F` terbaca 32/64 blok dengan Key A `FF`x6; sektor
 *   8-15 **tidak** bisa diautentikasi dengan Key A ⇒ punya hierarki key sendiri.
 * - Kartu venue `54082C39` terbaca 64/64 blok (Key B turunan venue-triple).
 * - Kartu stock `CBD9049F` terbaca 64/64 blok (Key A `FF`x6) tetapi Key B
 *   turunan venue **gagal** ⇒ kartu stock punya hierarki key yang berbeda.
 *
 * Hipotesis yang diuji probe ini:
 * > Key B sebuah kartu = `generate_sam_key(MK+MC+WK, sector, uid)` — persis
 * > rumus vendor (`_SecurityLib.generate_sam_key`).
 * > Yang membedakan kartu stock dari kartu venue adalah **material triple**
 * > yang dipakai: untuk kartu stock triple-nya berasal dari **kartu master**
 * > (blok 4/5/6), bukan dari venue triple.
 *
 * Jadi probe ini mencoba beberapa kandidat triple 48-byte:
 * 1. venue triple  (`venue.triple` → MK+MC+WK)
 * 2. master triple (`master.triple48` → blok 4+5+6 kartu master, apa adanya)
 * 3. MCK          (`mck16` → 16 byte "master card key")
 *
 * Kandidat diuji **satu per power-cycle** (auth counter MIFARE Classic mengunci
 * setelah beberapa kegagalan ⇒ tiap percobaan wajib reset).
 */
object MasterHierarchyProbe {

    private const val TAG = "MasterHier"

    private const val VENUE_TRIPLE_FILE = "venue.triple"
    private const val MASTER_TRIPLE_FILE = "master.triple48"
    private const val MCK_FILE = "mck16"

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"
    private const val OPEN_RETRY = 5

    /** Kartu yang WAJIB read-only (master + target venue). */
    private val READ_ONLY_UIDS = setOf("CB77F59F", "54082C39")

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            Thread { run(context.applicationContext) }.start()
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
        if (!runCatching { BasicOper.loadLibrary() }.getOrDefault(false)) {
            Log.e(TAG, "probe: library native tidak termuat")
            return
        }
        runCatching { BasicOper.dc_setLanguageEnv(1) }
        val opened = openReader(app)
        if (opened <= 0) {
            Log.e(TAG, "probe: reader tidak bisa dibuka")
            return
        }
        Log.i(TAG, "probe: dc_open=$opened")

        // ── Kandidat triple 48 byte ────────────────────────────────────
        val candidates = ArrayList<Pair<String, ByteArray>>()
        readHexTriple(File(app.filesDir, VENUE_TRIPLE_FILE))?.let {
            candidates.add("venue" to it)
        }
        readHexTriple(File(app.filesDir, MASTER_TRIPLE_FILE))?.let {
            candidates.add("master" to it)
        }
        readRaw(File(app.filesDir, MCK_FILE))?.let {
            // MCK 16 byte → sambung 3× menjadi triple 48 byte (uji hipotes
            // bahwa kunci venue = MCK diulang).
            candidates.add("mck3x" to it + it + it)
        }
        if (candidates.isEmpty()) {
            Log.e(TAG, "probe: tidak ada kandidat material di files/ — STOP")
            return
        }
        for ((label, triple) in candidates) {
            Log.i(TAG, "probe: kandidat $label len=${triple.size} fp=${fp(triple)}")
        }

        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uid")
        val readOnly = uid in READ_ONLY_UIDS
        if (readOnly) Log.i(TAG, "probe: mode READ-ONLY (kartu master/venue) — tanpa write")

        val uid8 = uid.take(8)
        val hits = ArrayList<String>()

        for ((label, triple) in candidates) {
            for (sector in 0 until 16) {
                val kb = generateSamKey(triple, sector, uid8)
                powerCycle()
                if (pollForCardQuiet() == null) {
                    Log.w(TAG, "probe: kartu hilang setelah power-cycle — STOP")
                    return
                }
                val ok = authSector(kb, sector)
                Log.i(
                    TAG,
                    "probe: Key B turunan %-6s sektor %02d fp=%s → %s".format(
                        label, sector, fp(kb), if (ok) "AUTH OK" else "gagal",
                    ),
                )
                if (ok) {
                    hits.add("$label#$sector")
                    Log.i(TAG, "probe: HIT $label sektor $sector — baca blok sektor")
                    readSectorBlocks(sector)
                }
            }
        }

        Log.i(TAG, "probe: RINGKASAN hit=${hits.size} → $hits")
        if (hits.isEmpty()) {
            Log.w(TAG, "probe: TIDAK ADA triple yang cocok dengan hierarki key kartu ini")
        }
    }

    /** Baca 4 blok sebuah sektor (read-only) dan laporkan sidik jarinya. */
    private fun readSectorBlocks(sector: Int) {
        for (b in sector * 4..sector * 4 + 3) {
            val raw = runCatching { BasicOper.dc_read_hex(b) }.getOrElse { "" }
            if (!raw.startsWith("0000")) {
                Log.w(TAG, "probe:   blok $b tidak terbaca")
                continue
            }
            val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.uppercase()
            if (hex.length < 32) {
                Log.w(TAG, "probe:   blok $b data pendek")
                continue
            }
            val bytes = ByteArray(16) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            Log.i(TAG, "probe:   blok $b fp=${fp(bytes)}")
        }
    }

    // ── reader ops ─────────────────────────────────────────────────────

    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..OPEN_RETRY) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            Log.i(TAG, "probe: dc_open=$result (percobaan $attempt)")
            if (result > 0) break
            Thread.sleep(500)
        }
        return result
    }

    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(1000)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(400)
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith("0000")) {
                val hex = raw.substringAfter('|', "").trim()
                    .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                    .uppercase()
                if (hex.length >= 8) return hex.take(8)
            }
            Thread.sleep(200)
        }
        return null
    }

    private fun pollForCardQuiet(): String? {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith("0000")) {
                val hex = raw.substringAfter('|', "").trim()
                    .filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                    .uppercase()
                if (hex.length >= 8) return hex.take(8)
            }
            Thread.sleep(150)
        }
        return null
    }

    /** Power-cycle kartu: reset auth counter MIFARE Classic. */
    private fun powerCycle() {
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(900)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(350)
    }

    private fun authSector(key: ByteArray, sector: Int): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_B
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse { return false }
        if (!loaded.startsWith("0000")) return false
        return runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse { false }
    }

    // ── material parsing ───────────────────────────────────────────────

    /** Baca file `KEY=HEX` (hex ASCII, 32 char per key) → 48 byte (MK+MC+WK). */
    private fun readHexTriple(file: File): ByteArray? {
        if (!file.exists()) return null
        val out = StringBuilder()
        for (raw in file.readLines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val sep = if (line.contains('=')) '=' else ':'
            if (!line.contains(sep)) continue
            val v = line.substringAfter(sep).trim().uppercase()
            if (v.length >= 32 && v.all { it.isDigit() || it in 'A'..'F' }) {
                out.append(v.take(32))
            }
        }
        if (out.length < 96) return null
        return hexToBytes(out.substring(0, 96))
    }

    /** Baca file binary mentah → ByteArray. */
    private fun readRaw(file: File): ByteArray? {
        if (!file.exists()) return null
        val b = file.readBytes()
        return if (b.isEmpty()) null else b
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * ⭐ Reimplementasi persis `generate_sam_key` vendor:
     * `crc32(MK+MC+WK, seed=sector)` → 4 byte little-endian + `FF FF`,
     * lalu 4 byte pertama di-XOR dengan 4 byte pertama UID.
     */
    private fun generateSamKey(triple: ByteArray, sector: Int, uid8: String): ByteArray {
        val c = crc32WithInit(triple, sector)
        val key = ByteArray(6)
        key[0] = (c and 0xFF).toByte()
        key[1] = ((c shr 8) and 0xFF).toByte()
        key[2] = ((c shr 16) and 0xFF).toByte()
        key[3] = ((c shr 24) and 0xFF).toByte()
        key[4] = 0xFF.toByte()
        key[5] = 0xFF.toByte()
        val uid = hexToBytes(uid8)
        val out = ByteArray(6)
        for (i in 0 until 4) out[i] = (uid[i].toInt() xor key[i].toInt()).toByte()
        out[4] = key[4]
        out[5] = key[5]
        return out
    }

    /** CRC32 dengan nilai awal = seed (setara `binascii.crc32(data, seed)`). */
    private fun crc32WithInit(data: ByteArray, seed: Int): Int {
        val crc = CRC32()
        crc.update(data)
        var c = crc.value.toInt()
        // Terapkan seed sebagai nilai awal: hitung CRC32(data) lalu XOR-seed
        // tidak valid, jadi hitung manual dengan tabel CRC32 standar.
        return seededCrc32(data, seed)
    }

    private val CRC_TABLE = IntArray(256) {
        var c = it
        repeat(8) {
            c = if (c and 1 != 0) (0xEDB88320.toInt() xor (c ushr 1)) else (c ushr 1)
        }
        c
    }

    /** CRC32 (poly 0xEDB88320) dengan nilai awal `seed`. */
    private fun seededCrc32(data: ByteArray, seed: Int): Int {
        var crc = seed xor 0xFFFFFFFF.toInt()
        for (b in data) {
            crc = CRC_TABLE[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        }
        return crc xor 0xFFFFFFFF.toInt()
    }

    /** Sidik jari non-secret 8 hex. */
    private fun fp(data: ByteArray): String = runCatching {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(data)
        md.digest().take(4).joinToString("") { "%02X".format(it) }
    }.getOrElse { "ERR" }
}
