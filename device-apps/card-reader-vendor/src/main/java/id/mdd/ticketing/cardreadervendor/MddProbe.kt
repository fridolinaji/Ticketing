package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import com.medicom.dudikov.mybanklibrary.mddMoneyLib
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE MDD — menguji **engine ticketing vendor** (`libmdd-lib.so`).
 *
 * ⭐ KENAPA PROBE INI ADA (hasil RE 30 Nov 2026, tablet SUNMI T2mini)
 * ------------------------------------------------------------------------
 * Jalur lama (`findCardJNI` di `libnative-lib.so`) **crash**:
 *
 * ```
 * 'JNI DETECTED ERROR IN APPLICATION: jmethodID was NULL'
 *   #18 findCardJNI              (0x3d37d)
 *   #17 isContactlessAvailable   (0x39cd5)   ← Frame kunci
 *   #16 JNIEnv::CallObjectMethodV (0x39c99)
 * ```
 *
 * `isContactlessAvailable` memanggil method yang **tidak ada** di
 * `halDriver` versi kita ⇒ `GetMethodID` mengembalikan NULL ⇒ crash.
 * Method yang hilang: `getSelectedDriver` / `loadSelectedDriver` /
 * `getMk` / `getMc` / `getWk` (string ada di `.so`, methodnya tidak).
 *
 * ⭐ TAPI: `libmdd-lib.so` menyediakan engine ticketing **mandiri** —
 * tidak ada string `FindClass` ke class aplikasi kita, dan tidak butuh
 * `findCardJNI`. API-nya persis flow yang Aji minta:
 *
 * | Kebutuhan Aji        | API vendor                             |
 * |:---------------------|:---------------------------------------|
 * | baca kartu           | `mddTicketingIsMyCardJNI`              |
 * | top up (loket)       | `mddTicketingBalanceTopupJNI`          |
 * | deduct saldo (gate)  | `mddTicketingDeductJNI`                |
 * | aktivasi/registrasi  | `mddTicketingActivate`                 |
 * | key ceremony         | `mddTicketingLoadKey` / `SetKey`       |
 *
 * Probe ini menguji semuanya **tanpa** menyentuh `findCardJNI`.
 *
 * ⚠️ **Tidak ada nilai kunci/UID yang dicetak.** Hanya status & panjang.
 */
object MddProbe {

    private const val TAG = "MddProbe"

    /** Guard anti-probe-ganda (sama seperti `CardProbe`). */
    private val running = AtomicBoolean(false)

    /** ⭐⭐ Kandidat format path `dc_open`. */
    private data class OpenAttempt(
        val label: String,
        val path: String,
    )

    /**
     * ⭐ Kandidat `dc_open`.
     *
     * 1. `""` — **persis seperti vendor** `dcard_d8_nDriver.initializeDriver`
     *    (`BasicOper.dc_open("AUSB", context, "", 0)`). `.so` autodetect reader.
     * 2. `"257b:a001:bulk:bulk"` — VID:PID:endpoint (format yang dipakai
     *    `CardProbe` sebelumnya, dan **gagal** di device).
     * 3. `"257b:a001:interrupt:interrupt"` — endpoint alternatif reader ini.
     */
    private val openAttempts = listOf(
        OpenAttempt("path kosong (format vendor)", ""),
        OpenAttempt("vid:pid:bulk:bulk", "257b:a001:bulk:bulk"),
        OpenAttempt("vid:pid:interrupt:interrupt", "257b:a001:interrupt:interrupt"),
        OpenAttempt("vid:pid:control:control", "257b:a001:control:control"),
    )

    /**
     * Receiver untuk memicu probe dari ADB.
     *
     * ```
     * adb shell am broadcast -a id.mdd.ticketing.cardreadervendor.MDD_PROBE
     * ```
     */
    class ProbeReceiver : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            run(context)
        }
    }

    /** Jalankan probe. */
    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "MDD PROBE sudah berjalan — request diabaikan")
            return
        }
        try {
            Log.i(TAG, "=== MDD PROBE START ===")
            probeReaderOpen(context)
            probeMddEngine(context)
            Log.i(TAG, "=== MDD PROBE END ===")
        } catch (t: Throwable) {
            Log.e(TAG, "MDD PROBE ERROR: ${t.javaClass.simpleName}: ${t.message}", t)
        } finally {
            running.set(false)
        }
    }

    /** ⭐ Uji semua kandidat `dc_open`. */
    private fun probeReaderOpen(context: Context) {
        // ⭐⭐⭐ Engine app sudah aktif ⇒ reader ter-open & library ticketing
        //   sudah di-instansikan. Probe kedua ⇒ double open + native abort.
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing sudah aktif di proses ini (double open berbahaya)")
            return
        }
        val loaded = BasicOper.loadLibrary()
        Log.i(TAG, "loadLibrary(dc_mobile_mate) = $loaded")
        if (!loaded) {
            Log.e(TAG, "GAGAL: library native tidak termuat")
            return
        }
        BasicOper.dc_setLanguageEnv(1)

        for (attempt in openAttempts) {
            val result = BasicOper.dc_open("AUSB", context, attempt.path, 0)
            Log.i(TAG, "dc_open(AUSB, ${attempt.label}) = $result")
            if (result > 0) {
                Log.i(TAG, "⭐ READER TERBUKA dengan ${attempt.label}")
                val ver = runCatching { BasicOper.dc_getver() }.getOrDefault("")
                Log.i(TAG, "dc_getver() ok, panjang=${ver.length}")
                val reset = runCatching { BasicOper.dc_reset() }.getOrDefault("")
                Log.i(TAG, "dc_reset() ok, panjang=${reset.length}")
                val cfg = runCatching { BasicOper.dc_config_card(0) }.getOrDefault("")
                Log.i(TAG, "dc_config_card(0) ok, panjang=${cfg.length}")
                return
            }
            Log.w(TAG, "dc_open gagal: ${attempt.label}")
        }
        Log.e(TAG, "⭐ Semua kandidat dc_open GAGAL — reader tidak bisa dibuka")
    }

    /** ⭐ Uji engine ticketing vendor (`libmdd-lib.so`). */
    private fun probeMddEngine(context: Context) {
        if (UsbReaderProvider.engineActive) {
            Log.w(TAG, "PROBE dilewati: engine ticketing sudah aktif (mddMoneyLib kedua = native abort)")
            return
        }
        Log.i(TAG, "--- uji engine mdd-lib ---")
        val lib = try {
            mddMoneyLib()
        } catch (t: Throwable) {
            Log.e(TAG, "GAGAL instantiate mddMoneyLib: ${t.message}")
            return
        }
        Log.i(TAG, "mddMoneyLib dibuat OK (libmdd-lib.so termuat)")

        // 1) Aktivasi library (sekali per aplikasi).
        val active = runCatching { lib.mddTicketingActiveLibrary() }.getOrElse {
            Log.e(TAG, "mddTicketingActiveLibrary ERROR: ${it.message}")
            false
        }
        Log.i(TAG, "mddTicketingActiveLibrary() = $active")

        // 2) Generate CRC value block (tanpa reader).
        val blocks = IntArray(16)
        val crc = runCatching { lib.mddTicketingGenerateCrc(blocks) }.getOrElse {
            Log.e(TAG, "mddTicketingGenerateCrc ERROR: ${it.message}")
            false
        }
        Log.i(TAG, "mddTicketingGenerateCrc() = $crc (blok terisi: ${blocks.count { it != 0 }})")

        // 3) Load key (butuh MK/MC/WK dari key ceremony).
        val loadKey = runCatching { lib.mddTicketingLoadKey(); true }.getOrElse {
            Log.e(TAG, "mddTicketingLoadKey ERROR: ${it.message}")
            false
        }
        Log.i(TAG, "mddTicketingLoadKey() dipanggil = $loadKey")

        // 4) Baca kartu — lewat DRIVER DECARD, bukan `mddTicketingIsMyCardJNI`.
        //
        // ⛔ `mddTicketingIsMyCardJNI` memanggil balik ke Java lewat method ID
        //    yang NULL di APK kita ⇒ `JNI DETECTED ERROR IN APPLICATION:
        //    jmethodID was NULL` ⇒ SIGABRT ⇒ **PROSES APP MATI**.
        //    ⛔ `runCatching` TIDAK bisa menangkapnya (bukan exception Java) —
        //    bukti 3 Des 2026: probe membuat app berhenti di tablet.
        // ✅ Resep proven 26 Nov 2026: `dc_card_n_hex(1)` → "0000|<uid hex>".
        val cardRaw = runCatching { BasicOper.dc_card_n_hex(1) }.getOrElse {
            Log.e(TAG, "dc_card_n_hex ERROR: ${it.message}")
            ""
        }
        val status = cardRaw.substringBefore('|')
        Log.i(TAG, "dc_card_n_hex() status=$status")
        // ⚠️ Jangan cetak isi kartu mentah; cukup status + panjang UID.
        Log.i(TAG, "  uidHexLength=${cardRaw.substringAfter('|', "").length}")
    }
}
