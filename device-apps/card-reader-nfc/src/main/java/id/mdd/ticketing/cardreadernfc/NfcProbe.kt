package id.mdd.ticketing.cardreadernfc

import id.mdd.ticketing.cardreadervendor.SectorKeyProvider
import android.app.Activity
import android.content.Context
import android.nfc.NfcAdapter
import android.util.Log
import id.mdd.ticketing.shared.card.CardKeys
import java.lang.ref.WeakReference

/**
 * ⭐ Probe NFC device-level — dipakai untuk **field work** (Task T3).
 *
 * Menjalankan [NfcProbeLogic] pada tablet sungguhan:
 *  1. aktifkan `NfcAdapter.enableReaderMode` dari activity foreground,
 *  2. tunggu kartu di-tap,
 *  3. auth sektor 0 (`static_key1`) & sektor 3 (`static_key2`),
 *  4. baca blok 12/13/14.
 *
 * Semua hasil ditulis ke logcat dengan tag [NfcProbe] supaya bisa dibaca
 * lewat ADB tanpa UI.
 *
 * ⚠️ **Diagnostik saja** — modul ini tidak mengubah alur produksi.
 * ⚠️ **Nilai kunci tidak pernah ditulis ke log** — hanya nomor sektor,
 *    nomor blok, dan hasil auth.
 */
object NfcProbe {

    private const val TAG = "NfcProbe"

    /** Broadcast action untuk memicu probe dari ADB. */
    const val ACTION_PROBE = "id.mdd.ticketing.cardreadernfc.PROBE"

    /** Extra: timeout menunggu kartu (ms). */
    const val EXTRA_TIMEOUT_MS = "timeoutMs"

    /** Extra: tunggu tanpa batas (untuk operator yang menaruh kartu kapan saja). */
    const val EXTRA_WAIT_FOREVER = "waitForever"

    /**
     * ⭐ Receiver untuk memicu probe on-demand dari ADB.
     *
     * ```bash
     * adb shell am broadcast -a id.mdd.ticketing.cardreadernfc.PROBE
     * adb shell am broadcast -a id.mdd.ticketing.cardreadernfc.PROBE --ez waitForever true
     * ```
     */
    class ProbeReceiver : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            val timeoutMs = intent.getIntExtra(EXTRA_TIMEOUT_MS, 30_000)
            val waitForever = intent.getBooleanExtra(EXTRA_WAIT_FOREVER, false)
            Thread {
                run(
                    context = context,
                    activity = currentActivity?.get(),
                    timeoutMs = timeoutMs,
                    waitForever = waitForever,
                )
            }.start()
        }
    }

    /**
     * ⭐ Activity foreground yang sedang aktif.
     *
     * `enableReaderMode` **wajib** punya activity — reader mode terikat ke
     * siklus hidup activity, dan hanya aktif selama activity di depan.
     * Karena itu probe on-demand lewat ADB hanya bisa jalan kalau app
     * loket sedang terbuka di tablet.
     */
    private var currentActivity: WeakReference<Activity>? = null

    /** Daftarkan activity foreground (dipanggil dari `MainActivity.onCreate`). */
    fun attach(activity: Activity) {
        currentActivity = WeakReference(activity)
    }

    /** Lepaskan activity (dipanggil dari `MainActivity.onDestroy`). */
    fun detach() {
        currentActivity = null
    }

    /**
     * Jalankan probe.
     *
     * @param activity activity foreground yang dipakai untuk `enableReaderMode`.
     *   **WAJIB non-null** — API Android mengikat reader mode ke activity.
     *   Bila null, probe hanya bisa melaporkan "reader mode butuh activity".
     * @param waitForever tunggu tanpa batas waktu (operator menaruh kartu kapan saja).
     */
    @JvmStatic
    fun run(
        context: Context,
        activity: Activity?,
        timeoutMs: Int = 30_000,
        waitForever: Boolean = false,
    ) {
        Log.i(TAG, "=== NFC PROBE START ===")

        val adapter = NfcAdapter.getDefaultAdapter(context)
        if (adapter == null) {
            Log.e(TAG, "GAGAL: perangkat tidak punya NFC adapter")
            return
        }
        Log.i(TAG, "NfcAdapter OK, isEnabled=${adapter.isEnabled}")

        if (!adapter.isEnabled) {
            Log.e(TAG, "GAGAL: NFC dimatikan di pengaturan sistem")
            return
        }

        // ⭐ Cek dukungan reader mode — beberapa OEM/ROM tidak mendukungnya.
        //    (di tablet ini: FALSE ⇒ jatuh ke jalur dispatch)

        // ⭐ Activity opsional: dibutuhkan HANYA untuk reader mode.
        // Jalur dispatch (TAG_DISCOVERED) tetap bisa jalan tanpa activity,
        // selama app loket terbuka (receiver manifest aktif).
        if (activity == null) {
            Log.w(
                TAG,
                "Tanpa Activity foreground → reader mode dilewati; " +
                    "lanjut pakai jalur DISPATCH (pastikan app loket terbuka)",
            )
        }

        // ⭐⭐ DUA JALUR. Tablet ini `isReaderOptionSupported = false` ⇒
        // reader mode tidak tersedia; tapi tag tetap masuk lewat intent
        // `TAG_DISCOVERED` (cara vendor `isodepDriver` bekerja).
        val readerSupported = runCatching { adapter.isReaderOptionSupported }.getOrDefault(false)
        val factory = NfcReaderFactory(adapter = adapter, activity = activity)
        val readerModeEnabled = readerSupported && factory.enable()
        Log.i(TAG, "readerModeSupported=$readerSupported enableReaderMode=$readerModeEnabled")
        Log.i(TAG, "Sumber tag: ${NfcTagSource.describe(context)}")

        if (!readerModeEnabled) {
            Log.w(
                TAG,
                "Reader mode TIDAK dipakai (tidak didukung / ditolak) — " +
                    "pakai jalur DISPATCH (TAG_DISCOVERED). " +
                    "Pastikan app loket TERBUKA dan tech filter mendaftarkan MIFARE Classic.",
            )
        }

        try {
            // ⭐ Ekstrak kunci sektor dari libloket-lib.so (tidak pernah di-log).
            val keys = try {
                val extracted = SectorKeyProvider.loadFromApk(context)
                val k = SectorKeyProvider.venueKeys(extracted)
                Log.i(
                    TAG,
                    "Kunci sektor dimuat dari libloket-lib.so " +
                        "(key1 fingerprint=${fingerprint(extracted.key1)}, " +
                        "key2 fingerprint=${fingerprint(extracted.key2)})",
                )
                k
            } catch (e: Exception) {
                Log.e(TAG, "GAGAL memuat kunci sektor: ${e.javaClass.simpleName}: ${e.message}")
                return
            }

            // ⭐ Gateway: reader mode bila aktif, kalau tidak → dispatch.
            val gateway = if (readerModeEnabled) {
                AndroidMifareGateway.fromFactory(factory)
            } else {
                AndroidMifareGateway(
                    tagProvider = { timeoutMs -> NfcTagSource(context).await(timeoutMs) },
                    // ⭐ Jalur dispatch tidak bisa pakai reader mode ⇒ NFC tidak
                    // dianggap "tersedia" untuk rantai transport.
                    availability = { false },
                )
            }
            val effectiveTimeout = if (waitForever) 300_000 else timeoutMs
            Log.i(
                TAG,
                "Menunggu kartu (timeout ${effectiveTimeout} ms" +
                    (if (waitForever) ", mode tunggu" else "") + ")",
            )

            val result = NfcProbeLogic(gateway).run(keys = keys, timeoutMs = effectiveTimeout)

            Log.i(TAG, "--- hasil probe ---")
            result.messages.forEach { Log.i(TAG, it) }
            Log.i(
                TAG,
                "RINGKASAN: kartu=${result.cardFound} uid=${result.uidHex} " +
                    "sektorOK=${result.authenticatedSectors} blokOK=${result.blocksRead}",
            )
            result.fatal?.let { Log.e(TAG, "FATAL: $it") }
        } catch (t: Throwable) {
            Log.e(TAG, "ERROR: ${t.javaClass.simpleName}: ${t.message}", t)
        } finally {
            if (readerModeEnabled) factory.disable()
            Log.i(TAG, "=== NFC PROBE END ===")
        }
    }

    /** Fingerprint singkat kunci — aman untuk log (bukan nilai kunci). */
    private fun fingerprint(key: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(key)
        return digest.take(4).joinToString("") { "%02X".format(it) }
    }
}