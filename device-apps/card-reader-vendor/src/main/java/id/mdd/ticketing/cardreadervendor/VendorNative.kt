package id.mdd.ticketing.cardreadervendor

import android.content.Context
import com.medicom.dudikov.mybanklibrary.mddMoneyLib
import com.medicom.dudikov.mybanklibrary.nativeLib

/**
 * ⭐⭐⭐ Lapisan akses pustaka native vendor (Opsi B1).
 *
 * ⭐ **Opsi B1** (keputusan Aji, 25 Nov 2026): pakai pustaka native vendor
 * yang sudah ada di perangkat, **bukan** SDK vendor (jar/aar) yang praktis
 * mustahil diperoleh.
 *
 * ═══════════════════════════════════════════════════════════════════════
 * ⭐⭐⭐ KOREKSI 27 Nov 2026 — PEMETAAN OWNER JNI (K-2 & K-4)
 *
 * Versi lama file ini mendeklarasikan `external fun` di dalam object
 * berpackage `id.mdd.ticketing.cardreadervendor`. JNI mencari simbol dengan
 * pola `Java_<package>_<class>_<method>`, sehingga object itu menghasilkan
 * symbol seperti:
 *
 * ```
 * Java_id_mdd_ticketing_cardreadervendor_VendorNativeLib_findCardJNI
 * Java_id_mdd_ticketing_cardreadervendor_VendorMddLib_mddTicketingDeductJNI
 * ```
 *
 * ⛔ **Symbol seperti itu tidak ada di `.so` mana pun** ⇒ setiap pemanggilan
 * berakhir dengan `UnsatisfiedLinkError`. Owner class yang benar, hasil audit
 * `nm -D --defined-only` atas 26 library native:
 *
 * | Pustaka | Owner class JNI | Jumlah export `Java_*` |
 * |:--|:--|--:|
 * | `libnative-lib.so` | `com.medicom.dudikov.mybanklibrary.nativeLib` | 62 |
 * | `libmdd-lib.so` | `com.medicom.dudikov.mybanklibrary.mddMoneyLib` | 36 |
 * | `libcripto-lib.so` | `com.medicom.dudikov.nativecripto.criptoLib` | 4 |
 * | `libreader-lib.so` | ⛔ **tidak ada** | **0** |
 *
 * ⚠️ `libreader-lib.so` = 5.524 byte, 3 symbol, **nol** export `Java_*`
 * (SHA identik dengan corpus) ⇒ **tidak bisa** dipakai sebagai JNI shim.
 * Operasi reader harus lewat `nativeLib` (libnative-lib.so) atau
 * `BasicOper` (libdc_mobile_mate.so).
 *
 * ⇒ File ini sekarang **tidak mendeklarasikan `external` sama sekali**.
 * Ia hanya **facade**: memuat library, menangani kegagalan dengan
 * [VendorNativeUnavailable], lalu meneruskan ke class owner yang benar.
 * ═══════════════════════════════════════════════════════════════════════
 *
 * ⭐ **Aturan keras (Sesi 54):** modul `card-reader-vendor` = SATU-SATUNYA
 * tempat yang boleh menyentuh `.so` vendor. Modul lain (gate, loket, shared)
 * hanya boleh bicara ke `id.mdd.ticketing.shared.card.CardReader`.
 *
 * ⚠️ **Peringatan kondisi runtime:**
 *  1. `.so` harus ada di `jniLibs/armeabi-v7a/` (ATAU device 32-bit).
 *     Tanpa itu → `UnsatisfiedLinkError` saat `System.loadLibrary`.
 *  2. `nativeLib` butuh `Context` + `loadLibraryJNI(context, mode, phoneStatus, 255)`
 *     di constructor — mode & phone status milik vendor.
 *  3. `activateDebug(context, debugResponse)` wymaga kunci runtime dari
 *     server key ceremony. Tanpa itu, kartu tidak bisa diakses.
 *
 * ⭐ Karena `.so` mungkin tidak ada (mis. unit test / CI), semua pemanggilan
 * dibungkus [VendorNativeUnavailable] agar caller bisa fallback dengan
 * pesan jelas — bukan crash.
 */

/** Pustaka native tidak tersedia di perangkat (mis. test/CI atau ABI salah). */
class VendorNativeUnavailable(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * ⭐ Facade atas `libnative-lib.so` (owner class
 * `com.medicom.dudikov.mybanklibrary.nativeLib`).
 *
 * ⭐ Semua operasi native **tidak** dideklarasikan `external` di sini —
 * pemanggilannya lewat class owner yang benar supaya symbol JNI ketemu.
 */
internal object VendorNativeLib {

    /** Mode native: `USE_NFC_NATIVE` (dari `nativeLib.java:33`). */
    const val USE_NFC_NATIVE = 0

    /** Mode native: `USE_PAX_ENGGINE` (dari `nativeLib.java:34`). */
    const val USE_PAX_ENGGINE = 1

    /** Mode native: `USE_WEPOY_ENGGINE` (dari `nativeLib.java:35`). */
    const val USE_WEPOY_ENGGINE = 2

    /** Mode native: `USE_Z91_ENGGINE` (dari `nativeLib.java:36`). */
    const val USE_Z91_ENGGINE = 3

    /** ⭐ Mode native: `USE_Dcard_D8_N` — reader DECARD USB (device produksi). */
    const val USE_DCARD_D8_N = 12

    @Volatile
    private var loaded = false

    @Volatile
    private var loadError: Throwable? = null

    /**
     * Muat `libnative-lib.so`.
     *
     * @throws VendorNativeUnavailable kalau `.so` tidak ada / ABI tidak cocok.
     */
    fun load() {
        if (loaded) return
        if (loadError != null) throw VendorNativeUnavailable(
            "libnative-lib.so tidak bisa dimuat (percobaan sebelumnya gagal)",
            loadError,
        )

        try {
            System.loadLibrary("native-lib")
            loaded = true
        } catch (e: UnsatisfiedLinkError) {
            loadError = e
            throw VendorNativeUnavailable(
                "libnative-lib.so tidak ditemukan. Pastikan .so ada di jniLibs/armeabi-v7a/ " +
                    "dan device mendukung ABI 32-bit.",
                e,
            )
        }
    }

    /** True kalau pustaka sudah termuat. */
    val isLoaded: Boolean get() = loaded

    /**
     * ⭐ Buka session native reader.
     *
     * @param context context aplikasi.
     * @param driver mode engine (lihat konstanta di atas).
     * @return instance [nativeLib] — owner class JNI yang benar.
     * @throws VendorNativeUnavailable kalau `.so` tidak tersedia.
     */
    fun open(context: Context, driver: Int = USE_DCARD_D8_N): nativeLib {
        load()
        // ⭐ WAJIB lewat VendorLibraryBootstrap: `libdc_mobile_mate.so`
        // harus ter-load dulu, kalau tidak `nativeLib(...)` menyebabkan
        // **crash proses** (JNI abort pada `BasicOper.dc_setLanguageEnv`).
        return VendorLibraryBootstrap.openNative(context, driver)
            ?: throw VendorNativeUnavailable(
                "nativeLib gagal di-init: pustaka DECARD (libdc_mobile_mate.so) " +
                    "tidak termuat atau driver tidak bisa diinisialisasi",
            )
    }
}

/**
 * ⭐ Facade atas `libmdd-lib.so` (owner class
 * `com.medicom.dudikov.mybanklibrary.mddMoneyLib`).
 *
 * ⭐ Di sinilah **inti ticketing** berada: topup/deduct, CRC value block,
 * set/load key. Logika value block + MAC/CRC + counter anti-replay sudah
 * benar di native ⇒ B1 tidak perlu reimplementasi semantik kartu.
 */
internal object VendorMddLib {

    @Volatile
    private var loaded = false

    @Volatile
    private var loadError: Throwable? = null

    /**
     * Muat `libmdd-lib.so`.
     *
     * @throws VendorNativeUnavailable kalau `.so` tidak ada / ABI tidak cocok.
     */
    fun load() {
        if (loaded) return
        if (loadError != null) throw VendorNativeUnavailable(
            "libmdd-lib.so tidak bisa dimuat (percobaan sebelumnya gagal)",
            loadError,
        )

        try {
            System.loadLibrary("mdd-lib")
            loaded = true
        } catch (e: UnsatisfiedLinkError) {
            loadError = e
            throw VendorNativeUnavailable(
                "libmdd-lib.so tidak ditemukan. Pastikan .so ada di jniLibs/armeabi-v7a/ " +
                    "dan device mendukung ABI 32-bit.",
                e,
            )
        }
    }

    val isLoaded: Boolean get() = loaded

    /**
     * ⭐ Buka binding ticketing native.
     *
     * @return instance [mddMoneyLib] — owner class JNI yang benar.
     * @throws VendorNativeUnavailable kalau `.so` tidak tersedia.
     */
    fun open(): mddMoneyLib {
        load()
        return try {
            mddMoneyLib()
        } catch (e: UnsatisfiedLinkError) {
            throw VendorNativeUnavailable("libmdd-lib.so gagal di-init: ${e.message}", e)
        }
    }
}
