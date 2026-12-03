package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper
import com.medicom.dudikov.mybanklibrary.nativeLib

/**
 * ⭐⭐⭐ **Urutan memuat pustaka native vendor — WAJIB DIPERHATIKAN.**
 *
 * ## Bug yang ditemukan di device asli (3 Des 2026, D2 Mini `TN03201E40006`)
 *
 * Aplikasi **crash saat start** dengan:
 *
 * ```
 * JNI DETECTED ERROR IN APPLICATION: JNI NewGlobalRef called with pending exception
 * java.lang.UnsatisfiedLinkError: No implementation found for int
 *   com.decard.NDKMethod.BasicOper.dc_setLanguageEnv(int)
 * ```
 *
 * Rantainya:
 *
 * ```
 * nativeLib(context, 12)            # libnative-lib.so
 *   └─ loadLibraryJNI → halDriver(context, 12)
 *        └─ javaLoadDriver() → new dcard_d8_nDriver(context)
 *             └─ initializeDriver()          # dcard_d8_nDriver.java:156
 *                  └─ BasicOper.dc_setLanguageEnv(1)
 *                       └─ JNI symbol TIDAK ADA karena
 *                          libdc_mobile_mate.so belum ter-load
 *                            → ART membatalkan proses (JNI abort)
 * ```
 *
 * ## Akar masalah
 *
 * Simbol JNI `Java_com_decard_NDKMethod_BasicOper_dc_1setLanguageEnv` berada di
 * **`libdc_mobile_mate.so`** (155 simbol `BasicOper`), **bukan** di
 * `libnative-lib.so` atau `libmdd-lib.so` (0 simbol).
 *
 * `nativeLib(context, driver)` memuat `libnative-lib.so` saja, lalu langsung
 * menginisialisasi driver DECARD yang memanggil `BasicOper.*`. Karena
 * `libdc_mobile_mate.so` belum ter-load, pemanggilan pertama itu **abort
 * seluruh proses** — bukan exception biasa yang bisa ditangkap.
 *
 * ## Aturan
 *
 * ⭐ **`libdc_mobile_mate.so` WAJIB ter-load SEBELUM `nativeLib(...)`.**
 *
 * Jalur yang sudah benar sejak awal ada di
 * [DecardBasicOperReaderBridge] (`BasicOper.loadLibrary()` lebih dulu).
 * Yang bermasalah adalah jalur `nativeLib` yang dipakai engine ticketing.
 *
 * ⚠️ Reader boleh **tidak tersambung** saat bootstrap — `dc_open` yang
 * mengembalikan nilai &le; 0 tidak melempar exception, jadi proses tetap aman.
 */
object VendorLibraryBootstrap {

    private const val TAG = "VendorLibraryBootstrap"

    /**
     * Pemuat `libdc_mobile_mate.so`.
     *
     * Di-override di test JVM untuk memverifikasi **kontrak urutan** tanpa
     * native code.
     */
    internal var decardLoader: () -> Boolean = { BasicOper.loadLibrary() }

    /**
     * ⭐ Buka `nativeLib` dengan urutan pemuatan yang aman.
     *
     * @return instance `nativeLib`, atau `null` kalau pustaka DECARD tidak
     *   termuat (jangan pernah memanggil `nativeLib` dalam kondisi itu —
     *   proses akan dibatalkan oleh ART).
     */
    fun openNative(context: Context, driver: Int): nativeLib? =
        openNativeWith { nativeLib(context, driver) }

    /**
     * Varian yang bisa diuji tanpa native code.
     *
     * Kontrak yang dijaga:
     * 1. kalau pemuat DECARD gagal ⇒ [opener] **TIDAK PERNAH** dipanggil;
     * 2. kalau pemuat DECARD sukses ⇒ [opener] dipanggil tepat satu kali.
     */
    internal fun openNativeWith(opener: () -> nativeLib?): nativeLib? {
        val decardReady = runCatching { decardLoader() }.getOrDefault(false)
        if (!decardReady) {
            Log.e(
                TAG,
                "libdc_mobile_mate.so gagal dimuat — nativeLib() DITOLAK agar " +
                    "proses tidak dibatalkan (JNI abort pada BasicOper.dc_setLanguageEnv)",
            )
            return null
        }
        val lib = runCatching { opener() }.getOrNull()
        if (lib == null) {
            Log.e(TAG, "nativeLib gagal diinisialisasi")
        }
        return lib
    }
}
