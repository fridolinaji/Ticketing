package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE AKTIVASI & VALUE-OP (Sesi C Tahap 7, 9 Des 2026)
 *
 * ⭐ KONTEKS (hasil trace instrumentasi driver)
 * ----------------------------------------------
 * ```
 * m1Auth sector 0..4  key A = FF×6 (CE8BEE)          → semua BERHASIL
 * m1ReadBlock 1, 2, 4, 5, 8, 9, 12, 14, 16, 18
 * (TIDAK ada m1WriteBlock / m1ValueOps)
 * ```
 * Native menghitung **kunci per sektor** via `generate_sam_key`:
 * `CRC32(MK+MC+WK, initial=sector) → LE → XOR uid[0..4] → + FF FF`
 * (terverifikasi: sektor 5 → fingerprint `D871F9` = fingerprint native).
 *
 * ⇒ Dua jalur diuji di sini:
 * 1. **VALUE-OP** (DECARD murni) — `dc_increment`/`dc_decrement` pada value
 *    block. Ini **primitive berbeda** dari `dc_write_hex` (yang ditolak
 *    `FFFF` di semua blok). Value-op = jalur yang dipakai native untuk
 *    menulis saldo ⇒ kalau ini berhasil, blok value **bisa** ditulis.
 *    Default increment = 0 (tidak mengubah saldo) — aman.
 * 2. **AKTIVASI NATIVE** — `mddTicketingSetCardType(2)` lalu
 *    `mddTicketingSetPerso(...)`. Vendor hanya meng-persona kartu **tipe 2**
 *    (blank); kartu kita bertipe 4 ⇒ dicoba set ke 2 lebih dulu.
 *
 * PEMAKAIAN:
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.ACTIVATION_PROBE --es mode valueops
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.ACTIVATION_PROBE --es mode native
 * ```
 */
object VendorActivationProbe {

    private const val TAG = "Activation"

    private val running = AtomicBoolean(false)

    private val FACTORY_KEY = ByteArray(6) { 0xFF.toByte() }

    private const val OPEN_MODE = "AUSB"
    private const val READER_PATH = "257b:a001:bulk:bulk"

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
            when (intent?.getStringExtra("mode") ?: "valueops") {
                "native" -> runNative(context.applicationContext)
                "native_raw" -> runNative(context.applicationContext, forceVenue = true, mddOk = false)
                "native_raw_mddok" -> runNative(context.applicationContext, forceVenue = true, mddOk = true)
                else -> runValueOps(context.applicationContext)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    // ── MODE 1: VALUE-OP (DECARD murni, tanpa engine native) ────────────
    private fun runValueOps(app: Context) {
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
        runCatching { BasicOper.dc_reset() }
        runCatching { BasicOper.dc_config_card(0) }
        Thread.sleep(600)
        val card = runCatching { BasicOper.dc_card_n_hex(1) }.getOrDefault("")
        Log.i(TAG, "probe: kartu = ${card.take(40)}")
        if (!card.substringBefore('|').startsWith("0000")) {
            Log.w(TAG, "probe: tidak ada kartu")
            return
        }

        // Auth sektor 3 (blok 12-14 = value block) dengan FF×6
        val loaded = runCatching { BasicOper.dc_load_key_hex(0, 3, "FFFFFFFFFFFF") }.getOrDefault("")
        Log.i(TAG, "probe: load key s3 = ${loaded.take(8)}")
        val authed = runCatching { BasicOper.dc_authentication(0, 3) }.getOrDefault("")
        Log.i(TAG, "probe: auth s3 = ${authed.take(8)}")

        val before = readBlock(12)
        Log.i(TAG, "probe: blok 12 SEBELUM = ${before?.let { hexOf(it) }}")

        // ⭐ Value-op dengan amount 0 → tidak mengubah saldo, hanya menguji izin.
        val inc = runCatching { BasicOper.dc_increment(12, 0) }.getOrDefault("ERR")
        Log.i(TAG, "probe: dc_increment(12, 0) = ${inc.take(12)}")
        val dec = runCatching { BasicOper.dc_decrement(12, 0) }.getOrDefault("ERR")
        Log.i(TAG, "probe: dc_decrement(12, 0) = ${dec.take(12)}")

        val after = readBlock(12)
        Log.i(TAG, "probe: blok 12 SESUDAH = ${after?.let { hexOf(it) }}")
        val after13 = readBlock(13)
        Log.i(TAG, "probe: blok 13 SESUDAH = ${after13?.let { hexOf(it) }}")
        runCatching { BasicOper.dc_halt() }
    }

    // ── MODE 2: AKTIVASI NATIVE ─────────────────────────────────────────
    private fun runNative(app: Context, forceVenue: Boolean = false, mddOk: Boolean = false) {
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        // ⭐ Mode "raw": pakai payload venue ASLI (tanpa forge WK ke kunci kartu).
        //   Hipotesis: native menulis dengan Key B = generate_sam_key(sector) yang
        //   dihitung dari WK **venue asli** — bukan dari WK kartu.
        val payload: String = if (forceVenue) {
            val venue = VenuePayloadProvider.venueFile(app.filesDir)
            if (venue == null) {
                Log.e(TAG, "probe: file payload venue tidak ada")
                return
            }
            var hex = venue.hex
            if (mddOk) {
                val key = VendorPayloadForge.buildKey(seed)
                val plain = runCatching { VendorPayloadForge.decrypt(hex, key) }.getOrNull()
                if (plain == null) {
                    Log.e(TAG, "probe: dekripsi payload venue gagal")
                    return
                }
                val patched = VendorPayloadForge.withTextField(plain, "MDD", "OK")
                hex = VendorPayloadForge.encrypt(patched, key)
                Log.i(TAG, "probe: payload venue di-forge MDD=OK (fingerprint=${VendorPayloadForge.fingerprint(hex.toByteArray())})")
            } else {
                Log.i(TAG, "probe: pakai payload venue ASLI (tanpa forge)")
            }
            hex
        } else {
            VendorPayloadResolver.resolve(app.filesDir, seed, engine) ?: run {
                Log.e(TAG, "probe: payload venue tidak tersedia")
                return
            }
        }
        val session = engine.openVendorSession(payload)
        Log.i(TAG, "probe: sesi ok=${session.ok} error=${session.error} cardKey=${session.cardKey?.let { VendorPayloadForge.fingerprint(it) }}")

        // ⭐ Lanjut walau session tidak "ok": native bisa sudah punya triple
        //   terpasang (activateDebug + setRandom) walau validasi kunci gagal.
        val now = (System.currentTimeMillis() / 1000L).toInt()

        // (a) Set card type → 2 (blank) supaya jalur persona native terbuka
        Log.i(TAG, "probe: mulai native write (mode=${if (forceVenue) "venue" else "forged"}, mddOk=$mddOk)")
        engine.withMddLib { mdd ->
            runCatching {
                val out = IntArray(4)
                val ok = mdd.mddTicketingSetCardType(2, out)
                Log.i(TAG, "probe: SetCardType(2) ok=$ok out=${out.joinToString(",")}")
            }.onFailure { Log.w(TAG, "probe: SetCardType exception ${it.message}") }
        }

        // (b) Set persona dengan regDb baru (issued = sekarang)
        engine.withMddLib { mdd ->
            runCatching {
                val out = IntArray(4)
                val regDb = (now.toLong().toString() + "000000").take(16)
                val ok = mdd.mddTicketingSetPerso(
                    "GUEST",
                    hexToBytes(regDb),
                    now,
                    now + 31536000,
                    1,
                    0,
                    0,
                    out,
                )
                Log.i(TAG, "probe: SetPerso ok=$ok out=${out.joinToString(",")}")
            }.onFailure { Log.w(TAG, "probe: SetPerso exception ${it.message}") }
        }

        // (c) baca balik
        engine.withMddLib { mdd ->
            runCatching {
                val str = arrayOfNulls<String>(1)
                val str2 = arrayOfNulls<String>(1)
                val balance = IntArray(1)
                val point = IntArray(1)
                val ignored = IntArray(1)
                val cardExp = IntArray(1)
                val ticketExp = IntArray(1)
                val deposit = IntArray(1)
                val minBal = IntArray(1)
                val err = IntArray(1)
                val ok = mdd.mddTicketingCardInfoJNI(
                    str, balance, point, ignored,
                    cardExp, ticketExp, str2,
                    deposit, minBal, err,
                )
                Log.i(
                    TAG,
                    "probe: CardInfo ok=$ok cardExp=${cardExp[0]} (${iso(cardExp[0].toLong() and 0xFFFFFFFFL)}) " +
                        "ticketExp=${ticketExp[0]} saldo=${balance[0]} err=${err[0]}",
                )
            }.onFailure { Log.w(TAG, "probe: CardInfo exception ${it.message}") }
        }
        engine.releaseCard()
    }

    // ── helper ──────────────────────────────────────────────────────────
    private fun readBlock(block: Int): ByteArray? {
        val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { return null }
        val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (!raw.startsWith("0000") || hex.length < 32) return null
        val payload = hex.takeLast(32)
        return ByteArray(16) { i -> payload.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun hexOf(data: ByteArray): String = data.joinToString("") { "%02X".format(it) }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun iso(epochSec: Long): String {
        if (epochSec <= 0L) return "tidak valid"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        return fmt.format(java.util.Date(epochSec * 1000L))
    }
}
