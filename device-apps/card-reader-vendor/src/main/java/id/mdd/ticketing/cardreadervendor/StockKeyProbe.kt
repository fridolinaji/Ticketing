package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE KUNCI SEKTOR KARTU STOCK v2 (15 Des 2026) — PENENTU.
 *
 * ## Hasil probe v1 (sudah dijalankan, live)
 * ```
 * S00..S15  KeyA(FF) auth = OK          ← kartu stock Key A = FF×6 (factory)
 * S00..S15  KeyB(FF) auth = gagal
 * S00..S15  KeyB(turunan venue) auth = gagal
 * ```
 * ⇒ Key B kartu stock **bukan** `FF×6` dan **bukan** turunan triple venue.
 *
 * ## Kesalahan di sweep PC Sesi I (penting!)
 * `keyb_sweep_out.txt` berisi "tried=15360 hits=0", tapi material yang dipakai:
 * ```
 * WKw  len=32 fp=3E4CA04A   → nilainya ABCDEF0123456789ABCDEF0123456789
 * MCK  len=16 fp=CD5ADBA1   → nilainya "GUEST" + 11×00
 * ```
 * ⇒ `wk_workkey.txt` adalah **PLACEHOLDER**, bukan kunci asli. Dan
 * `mck.bin` juga bukan kunci. Selain itu sweep tidak melakukan power-cycle,
 * sedangkan MIFARE Classic mengunci counter auth sektor setelah 3× gagal
 * ⇒ seluruh hasil setelah 3 percobaan pertama otomatis gagal.
 * **Kesimpulan "tidak ada kunci yang cocok" dari sweep itu TIDAK valid.**
 *
 * ## Material yang BELUM pernah dicoba (v2)
 * `WORK.KEY` (file asli vendor, di `PersoMCardApp/WORK.KEY`) berisi
 * `en_work_key.nonce.digest` — AES-256-GCM dengan kunci
 * `SHA3_512(WK_KEY_SERVICE)[:32]`. Nilainya sudah berhasil didecrypt:
 * 16 byte, sidik jari SHA-256 `3E4CA04A`.
 *
 * File itu disalin ke tablet sebagai `files/work.key` (mode 600, di luar
 * version control). Probe ini membacanya dan mencoba:
 *   1. Key A `FF×6`            → kontrol
 *   2. Key B `FF×6`            → hipotesis factory
 *   3. Key B turunan (MK,MC,WK_work) → master + working key asli
 *   4. Key B turunan (MK,MC,WK_venue) → venue (kontrol negatif, sudah
 *      terbukti gagal di v1)
 *
 * Setiap percobaan didahului **power-cycle** (halt + reset reader) supaya
 * counter auth MIFARE Classic tidak mengunci sektor.
 *
 * Broadcasting:
 * `adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.STOCK_KEY_PROBE`
 */
object StockKeyProbe {

    private const val TAG = "StockKeyProbe"

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"
    private const val VENUE_TRIPLE_FILE = "venue.triple"
    private const val WORK_KEY_FILE = "work.key"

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

        val venueTriple = readTriple(File(app.filesDir, VENUE_TRIPLE_FILE))
        if (venueTriple == null) {
            Log.e(TAG, "probe: venue.triple tidak ada di files/ — STOP")
            return
        }
        Log.i(TAG, "probe: triple venue fp=${fp(venueTriple)}")

        // ⭐ WORK.KEY = en_key . nonce . digest (AES-256-GCM).
        // Kunci = SHA3_512(WK_KEY_SERVICE)[:32], WK_KEY_SERVICE hardcoded vendor.
        val wkWork = decryptWorkKey(File(app.filesDir, WORK_KEY_FILE))
        if (wkWork == null) {
            Log.e(TAG, "probe: work.key tidak terbaca/dekrip — STOP")
            return
        }
        Log.i(TAG, "probe: working key fp=${fp(wkWork)}")

        val uid = pollForCard()
        if (uid == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uid")
        val uid8 = uid.take(8)

        // Master key untuk turunan: pakai MK/MC dari triple venue, working key
        // dari WORK.KEY asli. Ini kombinasi yang belum pernah diuji.
        val masterTriple = venueTriple.copyOf()
        System.arraycopy(wkWork, 0, masterTriple, 32, 16)

        val ff = "FFFFFFFFFFFF"

        for (sector in 0 until 16) {
            val block = sector * 4

            // ── 1. Key A FF (kontrol) ─────────────────────────────────────
            powerCycle()
            if (pollForCardQuiet() == null) return
            val aOk = auth(ff, DecardSectorAuth.KEY_TYPE_A, sector)
            Log.i(TAG, "probe: S%02d KeyA(FF) auth=%s".format(sector, if (aOk) "OK" else "gagal"))

            // ── 2. Key B FF ───────────────────────────────────────────────
            powerCycle()
            if (pollForCardQuiet() == null) return
            val bOk = auth(ff, DecardSectorAuth.KEY_TYPE_B, sector)
            Log.i(TAG, "probe: S%02d KeyB(FF) auth=%s".format(sector, if (bOk) "OK ✅" else "gagal"))

            // ── 3. Key B turunan master + working key asli ───────────────
            powerCycle()
            if (pollForCardQuiet() == null) return
            val mKey = deriveSamKey(masterTriple, sector, uid8)
            val mOk = auth(mKey, DecardSectorAuth.KEY_TYPE_B, sector)
            Log.i(
                TAG,
                "probe: S%02d KeyB(turunan master+WK asli) auth=%s".format(
                    sector, if (mOk) "OK ✅✅" else "gagal",
                ),
            )

            // ── 4. Key B turunan venue (kontrol) ──────────────────────────
            powerCycle()
            if (pollForCardQuiet() == null) return
            val vKey = deriveSamKey(venueTriple, sector, uid8)
            val vOk = auth(vKey, DecardSectorAuth.KEY_TYPE_B, sector)
            Log.i(
                TAG,
                "probe: S%02d KeyB(turunan venue) auth=%s".format(
                    sector, if (vOk) "OK ✅" else "gagal",
                ),
            )

            // ── No-op write kalau ada yang berhasil ──────────────────────
            val hit = when {
                mOk -> Pair("turunan master+WK asli", mKey)
                bOk -> Pair("KeyB(FF)", ff)
                vOk -> Pair("turunan venue", vKey)
                else -> null
            }
            if (hit != null) {
                powerCycle()
                if (pollForCardQuiet() == null) return
                if (auth(hit.second, DecardSectorAuth.KEY_TYPE_B, sector)) {
                    val before = readBlockHex(block)
                    if (before.length == 32) {
                        val st = runCatching { BasicOper.dc_write_hex(block, before) }
                            .getOrElse { "ERR ${it.message}" }
                        val after = readBlockHex(block)
                        val same = after.equals(before, ignoreCase = true)
                        Log.i(
                            TAG,
                            "probe: S%02d no-op write B%02d (%s) status=%s readback=%s → %s".format(
                                sector, block, hit.first, st.take(10),
                                if (same) "IDENTIK" else "BERUBAH!",
                                if (st.startsWith("0000") && same) "JALUR TULIS HIDUS ✅" else "ditolak",
                            ),
                        )
                    }
                }
            }
        }
        Log.i(TAG, "probe: selesai")
    }

    /**
     * ⭐ Decrypt `WORK.KEY` = `en_work_key.nonce.digest`.
     *
     * AES-256-GCM, kunci = `SHA3_512(WK_KEY_SERVICE)[:32]`, AAD = null.
     * `WK_KEY_SERVICE` = hex ASCII `thwMys3k6w9z$C&f` (hardcoded vendor).
     */
    private fun decryptWorkKey(file: File): ByteArray? {
        if (!file.exists()) return null
        val parts = file.readText().trim().split('.')
        if (parts.size != 3) return null
        val en = hexToBytes(parts[0]) ?: return null
        val nonce = hexToBytes(parts[1]) ?: return null
        val digest = hexToBytes(parts[2]) ?: return null
        val keyHash = sha3_512(VENOR_WK_KEY_SERVICE)
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            val spec = javax.crypto.spec.GCMParameterSpec(128, nonce)
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(keyHash.copyOf(32), "AES"),
                spec,
            )
            cipher.update(en + digest)
            cipher.doFinal()
        } catch (t: Throwable) {
            Log.e(TAG, "probe: dekrip WORK.KEY gagal: ${t.javaClass.simpleName}")
            null
        }
    }

    /** SHA3-512 (FIPS-202). */
    private fun sha3_512(input: ByteArray): ByteArray {
        val digest = java.security.MessageDigest.getInstance("SHA3-512")
        digest.update(input)
        return digest.digest()
    }

    /** `WK_KEY_SERVICE` vendor: hex ASCII dari "thwMys3k6w9z$C&f". */
    private val VENOR_WK_KEY_SERVICE: ByteArray =
        hexToBytes("7468576D597133743677397A24432666") ?: ByteArray(0)

    /**
     * ⭐ Reimplementasi persis `generate_sam_key` vendor.
     *
     * `binascii.crc32(key, seed)` == CRC-32 dengan nilai awal = seed
     * (zlib semantics: internal = seed ^ 0xFFFFFFFF, update, lalu XOR akhir).
     */
    private fun deriveSamKey(triple: ByteArray, sector: Int, uid8: String): String {
        val crc = crc32Seeded(triple, sector)
        val k = byteArrayOf(
            (crc and 0xFF).toByte(),
            ((crc shr 8) and 0xFF).toByte(),
            ((crc shr 16) and 0xFF).toByte(),
            ((crc shr 24) and 0xFF).toByte(),
            0xFF.toByte(),
            0xFF.toByte(),
        )
        val uid = hexToBytes(uid8) ?: return ""
        if (uid.size < 4) return ""
        val out = ByteArray(6)
        for (i in 0 until 4) out[i] = (uid[i].toInt() xor k[i].toInt()).toByte()
        out[4] = k[4]
        out[5] = k[5]
        return out.joinToString("") { "%02X".format(it) }
    }

    private fun crc32Seeded(data: ByteArray, seed: Int): Long {
        var crc = (seed.toLong() xor 0xFFFFFFFFL) and 0xFFFFFFFFL
        for (b in data) {
            crc = (crc ushr 8) xor TABLE[((crc xor (b.toLong() and 0xFF)).toInt() and 0xFF)].toLong()
        }
        return (crc xor 0xFFFFFFFFL) and 0xFFFFFFFFL
    }

    private val TABLE: IntArray = IntArray(256).also { t ->
        for (n in 0 until 256) {
            var c = n
            repeat(8) {
                c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1
            }
            t[n] = c
        }
    }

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

    /** ⭐ Power-cycle ⇒ counter auth MIFARE Classic ter-reset. */
    private fun powerCycle() {
        runCatching { BasicOper.dc_halt() }
        runCatching { BasicOper.dc_reset() }
        Thread.sleep(700)
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(300)
    }

    private fun pollForCard(): String? = pollForCardQuiet()

    private fun pollForCardQuiet(): String? {
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse { return null }
            if (raw.substringBefore('|').startsWith("0000")) {
                return raw.substringAfter('|', "").trim()
            }
            Thread.sleep(200)
        }
        return null
    }

    private fun auth(keyHex: String, keyType: Int, sector: Int): Boolean {
        val loaded = runCatching {
            BasicOper.dc_load_key_hex(keyType, DecardSectorAuth.keyIndexForSector(sector), keyHex)
        }.getOrElse { return false }
        if (!loaded.startsWith("0000")) {
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val ok = runCatching {
            BasicOper.dc_authentication(keyType, DecardSectorAuth.keyIndexForSector(sector))
                .startsWith("0000")
        }.getOrElse { false }
        if (!ok) runCatching { BasicOper.dc_halt() }
        return ok
    }

    private fun readBlockHex(block: Int): String {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return "" }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return if (hex.length >= 32) hex.takeLast(32) else ""
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        if (!clean.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(clean.length / 2) {
            clean.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
    }

    private fun fp(bytes: ByteArray): String = VendorPayloadForge.fingerprint(bytes)
}
