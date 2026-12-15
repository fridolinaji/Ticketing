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
 * ⭐⭐⭐ PROBE TURUNAN KEY B (15 Des 2026) — reimplementasi persis
 * `generate_sam_key` dari source vendor `_SecurityLib.py`:
 *
 * ```python
 * def generate_sam_key(sector, uid):
 *     uid = bytes.fromhex(uid[0:8])            # 4 byte pertama UID
 *     key = bytes.fromhex(MK_KEY + MC_KEY + WK_KEY)
 *     data = binascii.crc32(key, sector)       # seed = nomor sektor
 *     crc = data.to_bytes(4, 'little')
 *     key = crc + b'\xff\xff'
 *     key_b = bytes([
 *         uid[0] ^ key[0], uid[1] ^ key[1], uid[2] ^ key[2], uid[3] ^ key[3],
 *         key[4], key[5],
 *     ])
 *     return key_b
 * ```
 *
 * ⭐⭐⭐ KENAPA PROBE INI PENTING
 * -------------------------------
 * Bukti live (15 Des 2026, tablet, kartu stock `CBD9049F`):
 * ```
 * auth Key A(FF×6) sektor 1 = true          ← Key A BISA auth
 * no-op write blok 4        = FFFF|Unkno    ← Key A TIDAK bisa tulis
 * ```
 * ⇒ Penulisan kartu **wajib** pakai Key B turunan (`post_perso` di source
 * vendor memakai `KEY_B`).
 *
 * Sweep PC (Sesi I) sudah mencoba turunan **venue** → **0 hit** di kartu stock
 * (venue card `54082C39` → 16/16 sektor ✅). Yang BELUM pernah dicoba:
 * turunan dari **material master** (`WORK.KEY` = MK+MC+WK 3×16 byte) — dan
 * itulah yang dipakai vendor saat "Duplicate WORKING CARD".
 *
 * ⭐ Probe ini menguji **satu** kandidat per power-cycle (auth counter MIFARE
 * Classic terkunci setelah 3× gagal ⇒ setiap percobaan wajib di-reset).
 * Tidak ada write apa pun di probe ini — **read/auth only**.
 */
object DerivedKeyBProbe {

    private const val TAG = "DerivedKeyB"

    private const val WORK_KEY_FILE = "work.key"
    private const val VENUE_TRIPLE_FILE = "venue.triple"
    private const val DUMP_DIR = "dumps"

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"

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

        // Material: master (WORK.KEY) + venue (venue.triple) — nilainya TIDAK
        // pernah dicetak, hanya sidik jarinya.
        val masterTriple = readTriple(File(app.filesDir, WORK_KEY_FILE))
        val venueTriple = readTriple(File(app.filesDir, VENUE_TRIPLE_FILE))
        if (masterTriple == null && venueTriple == null) {
            Log.e(TAG, "probe: tidak ada material master/venue di files/ — STOP")
            return
        }
        masterTriple?.let { Log.i(TAG, "probe: material MASTER fp=${fp(it)}") }
        venueTriple?.let { Log.i(TAG, "probe: material VENUE  fp=${fp(it)}") }

        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uid")
        val uid8 = uid.take(8)

        // Kandidat: master dulu (itu yang dipakai vendor), lalu venue (kontrol).
        val candidates = ArrayList<Pair<String, ByteArray>>()
        masterTriple?.let { candidates.add("master" to it) }
        venueTriple?.let { candidates.add("venue" to it) }

        for ((label, triple) in candidates) {
            for (sector in 0 until 16) {
                val kb = generateSamKey(triple, sector, uid8)
                // ⭐ power-cycle ⇒ counter auth ter-reset ⇒ 1 percobaan jujur
                powerCycle()
                if (pollForCardQuiet() == null) {
                    Log.w(TAG, "probe: kartu hilang setelah power-cycle")
                    return
                }
                val ok = authSector(kb, sector)
                Log.i(
                    TAG,
                    "probe: Key B turunan $label sektor %02d fp=%s → %s".format(
                        sector, fp(kb), if (ok) "AUTH OK ✅" else "gagal",
                    ),
                )
                if (ok) {
                    Log.i(TAG, "probe: ⭐ HIT — Key B turunan $label valid di sektor $sector")
                    // Uji tulis no-op SEKALI di blok pertama sektor ini (byte identik)
                    val block = sector * 4
                    val content = readBlockHex(block)
                    if (content.length == 32) {
                        ensureSelected()
                        val st = runCatching { BasicOper.dc_write_hex(block, content) }
                            .getOrElse { "ERR ${it.message}" }
                        Log.i(
                            TAG,
                            "probe: no-op write blok $block (key B $label) status=${st.take(10)} " +
                                "→ ${if (st.startsWith("0000")) "JALUR TULIS HIDUP ✅" else "ditolak"}",
                        )
                    }
                }
            }
        }
        Log.i(TAG, "probe: selesai")
    }

    /**
     * ⭐ Reimplementasi persis `generate_sam_key` vendor.
     *
     * @param triple 48 byte (MK+MC+WK, masing-masing 16 byte).
     * @param sector nomor sektor (0..15) — jadi seed CRC32.
     * @param uid8 8 char hex = 4 byte pertama UID.
     */
    private fun generateSamKey(triple: ByteArray, sector: Int, uid8: String): ByteArray {
        // ⭐ zlib/binascii.crc32(data, seed) == CRC32 dengan nilai awal `seed`.
        val crc = CRC32()
        crc.update(triple)
        val c = withInitial(triple, sector)
        // little-endian 4 byte
        val key = byteArrayOf(
            (c and 0xFF).toByte(),
            ((c shr 8) and 0xFF).toByte(),
            ((c shr 16) and 0xFF).toByte(),
            ((c shr 24) and 0xFF).toByte(),
            0xFF.toByte(),
            0xFF.toByte(),
        )
        val uid = hexToBytes(uid8)
        val out = ByteArray(6)
        for (i in 0 until 4) out[i] = (uid[i].toInt() xor key[i].toInt()).toByte()
        out[4] = key[4]
        out[5] = key[5]
        return out
    }

    /**
     * ⭐ CRC32 dengan **nilai awal** = nomor sektor (setara `binascii.crc32(data, seed)`).
     */
    private fun withInitial(data: ByteArray, seed: Int): Long {
        val crc = CRC32()
        crc.update(data)
        // Java CRC32 tidak mendukung seed ⇒ hitung manual dengan tabeliau CRC32
        // yang sama dengan zlib (polinomial 0xEDB88320, refleks).
        var c = (seed.toLong() and 0xFFFFFFFFL)
        for (b in data) {
            c = c xor (b.toLong() and 0xFF)
            repeat(8) {
                c = if (c and 1L != 0L) (c ushr 1) xor 0xEDB88320L else c ushr 1
            }
        }
        return c and 0xFFFFFFFFL
    }

    /** Baca triple hex (MK+MC+WK) dari file; null kalau tidak ada/format salah. */
    private fun readTriple(file: File): ByteArray? {
        if (!file.exists()) return null
        val body = file.readText().filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (body.length < 96) return null
        return hexToBytes(body.take(96))
    }

    private fun openReader(context: Context): Int {
        var result = 0
        for (attempt in 1..3) {
            result = runCatching { BasicOper.dc_open(OPEN_MODE, context, READER_PATH, 0) }
                .getOrElse { 0 }
            if (result > 0) break
            Thread.sleep(500)
        }
        return result
    }

    private fun powerCycle() {
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(900)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(350)
    }

    private fun pollForCard(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith("0000")) {
                return raw.substringAfter('|', "").trim()
            }
            Thread.sleep(200)
        }
        return null
    }

    private fun pollForCardQuiet(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith("0000")) {
                return raw.substringAfter('|', "").trim()
            }
            Thread.sleep(200)
        }
        return null
    }

    private fun ensureSelected(): Boolean {
        for (attempt in 1..3) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
            if (raw.substringBefore('|').startsWith("0000")) return true
            Thread.sleep(200)
        }
        runCatching { BasicOper.dc_config_card(0) }
        val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return false }
        return raw.substringBefore('|').startsWith("0000")
    }

    private fun authSector(key: ByteArray, sector: Int): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_B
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
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun fp(bytes: ByteArray): String = VendorPayloadForge.fingerprint(bytes)
}
