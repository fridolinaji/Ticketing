package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE KUNCI SEKTOR TURUNAN (read-only) — Sesi C Tahap 7, 9 Des 2026
 *
 * ⭐⭐⭐ HIPOTESIS YANG DIUJI
 * --------------------------
 * Akar `mddTicketingSetPerso` → `0x5001 (ERROR_MIFARE_AUTH)`:
 * native vendor mengautentikasi sektor persona memakai **kunci sektor turunan**
 * dari `MDD_MK + MDD_MC + MDD_WK` + UID kartu (algoritme vendor
 * `generate_sam_key`, lihat [VendorKeyDerivation]).
 *
 * Kartu uji kita `CB77F59F…` terlihat memakai kunci **factory `FF×6`** di semua
 * sektor ⇒ kartu belum di-*aktivasi* ⇒ native tidak bisa autentikasi.
 *
 * Probe ini **read-only**: hanya mencoba autentikasi, tidak menulis apa pun.
 *
 * ⭐ Jalur **pure DECARD** (`BasicOper.*`) — bukan engine MDD — karena:
 * - engine MDD yang aktif di proses yang sama memegang handle reader,
 *   sehingga jalur kedua akan berebut / gagal;
 * - jalur DECARD murni sudah terbukti bekerja (lihat `SectorAuthProbe`).
 *
 * PEMAKAIAN (tanpa membuka UI LOKET, supaya engine MDD tidak aktif):
 * ```
 * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.DERIVED_KEY_PROBE
 * ```
 */
object VendorDerivedKeyProbe {

    private const val TAG = "VendorDerivedKey"

    private val running = AtomicBoolean(false)

    /** Kunci factory default MIFARE Classic. */
    private val FACTORY_KEY = ByteArray(6) { 0xFF.toByte() }

    // ── Konstanta inisialisasi reader (identik dengan SectorAuthProbe) ──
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
        // ⛔ Jangan buka reader kalau engine MDD sudah aktif di proses ini.
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing aktif di proses ini (double open berbahaya)")
            Log.w(TAG, "PROBE dilewati: jalankan broadcast tanpa membuka UI LOKET")
            return
        }

        // ── 1. Triple kunci venue dari payload (didekripsi di perangkat) ──
        val seed = runCatching { android.os.Build.SERIAL.orEmpty() }.getOrDefault("")
        val payload = VenuePayloadProvider.venueFile(app.filesDir)
        if (payload == null) {
            Log.e(TAG, "probe: payload venue tidak ditemukan")
            return
        }
        val plain = runCatching {
            VendorPayloadForge.decrypt(payload.hex, VendorPayloadForge.buildKey(seed))
        }.getOrNull()
        if (plain == null) {
            Log.e(TAG, "probe: dekripsi payload gagal")
            return
        }
        val fields = VendorPayloadForge.parseFields(plain)
        val mk = fields["MDD_MK"]?.trim()?.uppercase().orEmpty()
        val mc = fields["MDD_MC"]?.trim()?.uppercase().orEmpty()
        val wk = fields["MDD_WK"]?.trim()?.uppercase().orEmpty()
        if (mk.length != 32 || mc.length != 32 || wk.length != 32) {
            Log.e(TAG, "probe: triple venue tidak lengkap (mk=${mk.length} mc=${mc.length} wk=${wk.length})")
            return
        }
        Log.i(TAG, "probe: triple venue kebaca (32 hex masing-masing, tidak dicetak)")

        // ── 2. Buka reader + cari kartu (jalur DECARD murni) ────────────
        val loaded = runCatching { BasicOper.loadLibrary() }.getOrDefault(false)
        Log.i(TAG, "probe: loadLibrary(dc_mobile_mate) = $loaded")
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
        Log.i(TAG, "probe: READER TERBUKA mode=$OPEN_MODE path=$READER_PATH")

        val uidHex = pollForCard()
        if (uidHex == null) {
            Log.w(TAG, "probe: TIDAK ADA KARTU di reader")
            return
        }
        Log.i(TAG, "probe: uid=$uidHex")
        val uidBytes = hexBytes(uidHex.take(8))
        if (uidBytes.size < 4) {
            Log.e(TAG, "probe: UID tidak bisa dipakai")
            return
        }

        // ── 3. Uji auth per sektor: kunci turunan vs factory FF×6 ──────
        var derivedOk = 0
        var factoryOk = 0
        val derivedSectors = mutableListOf<Int>()
        val factorySectors = mutableListOf<Int>()
        for (sector in 0 until 16) {
            val derived = runCatching {
                VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uidBytes, sector)
            }.getOrNull()
            val okDerived = if (derived != null) {
                ensureCardSelected() && tryAuth(derived, sector, "turunan s$sector")
            } else {
                false
            }
            val okFactory = ensureCardSelected() && tryAuth(FACTORY_KEY, sector, "ff6 s$sector")
            if (okDerived) { derivedOk++; derivedSectors += sector }
            if (okFactory) { factoryOk++; factorySectors += sector }
            Log.i(
                TAG,
                "probe: sektor %2d → turunan=%s factoryFF=%s".format(
                    sector,
                    if (okDerived) "AUTH-OK" else "gagal",
                    if (okFactory) "AUTH-OK" else "gagal",
                ),
            )
        }
        Log.i(TAG, "probe: RINGKASAN auth turunan=$derivedOk sektor=$derivedSectors")
        Log.i(TAG, "probe: RINGKASAN auth factoryFF=$factoryOk sektor=$factorySectors")

        // ── 4. Dump blok pada sektor yang bisa diautentikasi ────────────
        val target = derivedSectors.firstOrNull() ?: factorySectors.firstOrNull()
        if (target == null) {
            Log.w(TAG, "probe: tidak ada sektor yang bisa diautentikasi")
            return
        }
        val key = if (derivedSectors.contains(target)) {
            VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uidBytes, target)
        } else {
            FACTORY_KEY
        }
        ensureCardSelected()
        if (!tryAuth(key, target, "dump s$target")) return
        Log.i(TAG, "probe: dump isi kartu (sektor $target)")
        for (block in 0 until 64) {
            val raw = runCatching { BasicOper.dc_read_hex(block) }.getOrElse { "ERR|ERR" }
            val hex = raw.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
            Log.i(TAG, "probe: blok %02d  %s".format(block, hex.takeLast(32).ifEmpty { "ERR" }))
        }
        runCatching { BasicOper.dc_halt() }
    }

    /** ⭐ Autentikasi satu sektor dengan satu kunci (jalur DECARD). */
    private fun tryAuth(key: ByteArray, sector: Int, label: String): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse {
                Log.w(TAG, "probe: dc_load_key_hex ($label) error ${it.message}")
                return false
            }
        if (!loaded.startsWith("0000")) {
            Log.w(TAG, "probe: dc_load_key_hex ($label) ditolak status=${loaded.take(4)}")
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse {
            Log.w(TAG, "probe: dc_authentication ($label) error ${it.message}")
            false
        }
        if (!authed) runCatching { BasicOper.dc_halt() }
        return authed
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
        var lastStatus: String? = null
        while (System.currentTimeMillis() < deadline) {
            val raw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
                Log.e(TAG, "probe: dc_card_n_hex error ${it.message}")
                return null
            }
            val status = raw.substringBefore('|')
            val uid = raw.substringAfter('|', "").trim()
            if (status != lastStatus) {
                lastStatus = status
                Log.i(TAG, "probe: dc_card_n_hex status=$status")
            }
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

    private fun hexBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
