package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper

/**
 * ⭐⭐⭐ Probe diagnostik reader DECARD (F8.2b E2E).
 *
 * Dijalankan dari app `loket` saat start (dev flag) untuk membuktikan:
 *  1. `.so` vendor benar-benar termuat.
 *  2. Reader USB bisa dibuka **tanpa** vendor app (tanpa login).
 *  3. Serial number reader terbaca.
 *  4. UID kartu yang di-tap terbaca.
 *
 * Semua hasil ditulis ke logcat dengan tag [CardProbe] supaya bisa dibaca
 * lewat ADB tanpa UI.
 *
 * ⚠️ **Diagnostik saja** — modul ini tidak mengubah alur produksi.
 */
object CardProbe {

    private const val TAG = "CardProbe"

    /** VID reader DECARD (hex, tanpa "0x"). */
    private const val VID_HEX = "257b"

    /** PID reader DECARD (hex, tanpa "0x"). */
    private const val PID_HEX = "a001"

    /** Jumlah percobaan buka reader. */
    private const val OPEN_RETRY = 5

    /** Jeda antar percobaan (ms). */
    private const val OPEN_RETRY_DELAY_MS = 1500L

    /**
     * Jalankan probe lengkap.
     *
     * @param context context aplikasi.
     * @param timeoutMs batas waktu mencari kartu.
     */
    fun run(context: Context, timeoutMs: Int = 8000) {
        try {
            Log.i(TAG, "=== PROBE START ===")

            val loaded = BasicOper.loadLibrary()
            Log.i(TAG, "loadLibrary(dc_mobile_mate) = $loaded")
            if (!loaded) {
                Log.e(TAG, "PROBE GAGAL: library native tidak termuat")
                return
            }

            BasicOper.dc_setLanguageEnv(1)
            Log.i(TAG, "dc_setLanguageEnv(1) OK")

            // ⭐ Format parameter `path` ke `dc_open`:
            //   "VID:PID:endpointIn:endpointOut" (hex, tanpa "0x")
            // Nama endpoint harus PERSIS salah satu dari:
            //   bulk | interrupt | control | none
            //
            // Bukti (D2 Mini 26 Nov 2026, log `debug_driver_genius_pro_java`):
            //   compareVidPid : table vid =257b pid= 3111   ← default .so
            //   compareVidPid : device vid =257b pid= a001 ← reader kita
            //   compareVidPid : failed                      ← PID tidak cocok
            //
            // Reader DECARD 257B:A001 punya endpoint (dumpsys usb):
            //   bulk IN 0x83 (32B), bulk OUT 0x03 (32B), interrupt 0x87 (8B)
            //   ⇒ pilih "bulk" untuk IN dan OUT.
            val path = "$VID_HEX:$PID_HEX:bulk:bulk"

            // ⭐ Retry: permission USB mungkin belum diberikan saat app start.
            // `.so` butuh `usbManager.hasPermission(device)` == true.
            var openResult = 0
            repeat(OPEN_RETRY) { attempt ->
                openResult = BasicOper.dc_open("AUSB", context, path, 0)
                Log.i(TAG, "dc_open(AUSB, path=$path) = $openResult (percobaan ${attempt + 1})")
                if (openResult > 0) return@repeat
                Thread.sleep(OPEN_RETRY_DELAY_MS)
            }
            if (openResult <= 0) {
                Log.e(TAG, "PROBE GAGAL: reader tidak bisa dibuka (=$openResult)")
                return
            }

            val ver = BasicOper.dc_getver()
            Log.i(TAG, "dc_getver() = $ver")
            val sn = if (ver.startsWith("0000")) ver.substring(4) else ""
            Log.i(TAG, "SN_READER = $sn")

            val reset = BasicOper.dc_reset()
            Log.i(TAG, "dc_reset() = $reset")

            val cfg = BasicOper.dc_config_card(0)
            Log.i(TAG, "dc_config_card(0) = $cfg")

            // Poll UID sampai timeout.
            val deadline = System.currentTimeMillis() + timeoutMs
            var uidHex = ""
            while (System.currentTimeMillis() < deadline) {
                val card = BasicOper.dc_card_n_hex(1)
                Log.i(TAG, "dc_card_n_hex(1) = $card")
                val parts = card.split("|")
                if (parts.size > 1 && parts[0].startsWith("0000")) {
                    val candidate = parts[1].trim()
                    if (candidate.isNotEmpty()) {
                        uidHex = candidate
                        break
                    }
                }
                Thread.sleep(300)
            }

            if (uidHex.isNotEmpty()) {
                Log.i(TAG, "UID_CARD = $uidHex")
                Log.i(TAG, "PROBE OK: reader + kartu terbaca")
            } else {
                Log.w(TAG, "UID_CARD = (kosong) — tidak ada kartu terdeteksi")
                Log.i(TAG, "PROBE OK: reader terbaca, kartu belum")
            }

            BasicOper.dc_exit()
            Log.i(TAG, "=== PROBE END ===")
        } catch (t: Throwable) {
            Log.e(TAG, "PROBE ERROR: ${t.javaClass.simpleName}: ${t.message}", t)
        }
    }
}
