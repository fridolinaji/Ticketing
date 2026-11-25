package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ STUB JNI — binding ke `.so` vendor dari APK loket TKL Ecopark.
 *
 * ⭐ **Opsi B1** (keputusan Aji, 25 Nov 2026): pakai pustaka native vendor
 * yang sudah ada di perangkat, **bukan** SDK vendor (jar/aar) yang praktis
 * mustahil diperoleh.
 *
 * ═══════════════════════════════════════════════════════════════════════
 * SUMBER — semua signature di bawah **terverifikasi** dari decompile APK
 * loket `com.mdd.dolan_tablet` v2.0.54:
 *   - `.corpus/jadx_apiutils/sources/com/medicom/dudikov/mybanklibrary/nativeLib.java`
 *   - `.corpus/jadx_apiutils/sources/com/medicom/dudikov/mybanklibrary/readerLib.java`
 *   - `.corpus/jadx_apiutils/sources/com/medicom/dudikov/mybanklibrary/mddMoneyLib.java`
 *
 * Verifikasi symbol di `.so` (via `nm -D --defined-only`):
 *   - `libnative-lib.so` → `Java_com_medicom_dudikov_mybanklibrary_nativeLib_getMKey` ✓
 *   - `libreader-lib.so` → JNI shim ke `readerLib` ✓
 *   - `libmdd-lib.so` → `mddTicketingBalanceTopupJNI` · `mddTicketingDeductJNI` ✓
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
 *     di constructor — mode & phone status milik vendor. Kita mulai dari mode
 *     `USE_NFC_NATIVE = 0`.
 *  3. `activateDebug(context, debugResponse)` wymaga kunci runtime dari
 *     server key ceremony. Tanpa itu, kartu tidak bisa diakses.
 *
 * ⭐ Karena `.so` mungkin tidak ada (mis. unit test / CI), semua pemanggilan
 * dibungkus `VendorNativeUnavailable` agar caller bisa fallback dengan
 * pesan jelas — bukan crash.
 */

/** Pustaka native tidak tersedia di perangkat (mis. test/CI atau ABI salah). */
class VendorNativeUnavailable(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * ⭐ Binding JNI ke `libnative-lib.so`.
 *
 * ⭐ Nama kelas & method HARUS persis sama dengan yang dipakai saat decompile,
 * karena JNI mencari simbol dengan pola
 * `Java_<package>_<class>_<method>`.
 *
 * ⚠️ Package `com.medicom.dudikov.mybanklibrary` **wajib** dipakai apa adanya
 * supaya simbol `Java_com_medicom_dudikov_mybanklibrary_nativeLib_*` ditemukan.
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

    // ── fungsi native (signature dari nativeLib.java) ─────────────────────

    /**
     * `nativeLib.findCardJNI(int, byte[], byte[], int[])`
     * → cari kartu; isi `atqa` (byte[] out) dan `uid` (byte[] out).
     */
    external fun findCardJNI(
        mode: Int,
        atqa: ByteArray,
        uid: ByteArray,
        status: IntArray,
    ): Boolean

    /** `nativeLib.getDataJNI()` → data kartu terpilih (16 byte value block). */
    external fun getDataJNI(): ByteArray

    /** `nativeLib.getKeyJNI()` → kunci kerja 24 byte (MK/MC/WK). */
    external fun getKeyJNI(): ByteArray

    /** `nativeLib.getMKey()` → ⭐ kunci MIFARE 24 byte (untuk kartu). */
    external fun getMKey(): ByteArray

    /**
     * `nativeLib.mifareAuthJNI(block, keyType, key, ..., ...)`
     * → autentikasi sektor.
     */
    external fun mifareAuthJNI(
        block: Byte,
        keyType: Byte,
        key: ByteArray,
        keyLength: Byte,
        dataOut: ByteArray,
        dataType: Byte,
        status: IntArray,
    ): Boolean

    /** `nativeLib.mifareReadBlockJNI(block, out, status)` → baca 1 blok. */
    external fun mifareReadBlockJNI(block: Byte, out: ByteArray, status: IntArray): Boolean

    /** `nativeLib.mifareWriteBlockJNI(block, data, status)` → tulis 1 blok. */
    external fun mifareWriteBlockJNI(block: Byte, data: ByteArray, status: IntArray): Boolean

    /** `nativeLib.beepJNI()` → bunyi beep reader. */
    external fun beepJNI()

    /** `nativeLib.DecodeErrorCode(byte[], int)` → kode error vendor. */
    external fun DecodeErrorCode(data: ByteArray, code: Int): Int

    /** `nativeLib.clDisconnect()` → lepas koneksi card. */
    external fun clDisconnect()

    /** `nativeLib.clrIsoDepJNI()` → bersihkan state ISO-DEP. */
    external fun clrIsoDepJNI()

    /** `nativeLib.loadLibraryJNI(context, mode, phoneStatus, extra)`. */
    external fun loadLibraryJNI(
        context: Any,
        mode: Int,
        phoneStatus: String,
        extra: Int,
    )
}

/**
 * ⭐ Binding JNI ke `libreader-lib.so` (shim → `readerLib`).
 *
 * `readerLib` adalah wrapper Java di atas `nativeLib` — pakai ini lebih
 * mudah karena sudah menangani aktivasi & lifecycle reader.
 */
internal object VendorReaderLib {

    @Volatile
    private var loaded = false

    @Volatile
    private var loadError: Throwable? = null

    /**
     * Muat `libreader-lib.so`.
     *
     * @throws VendorNativeUnavailable kalau `.so` tidak ada / ABI tidak cocok.
     */
    fun load() {
        if (loaded) return
        if (loadError != null) throw VendorNativeUnavailable(
            "libreader-lib.so tidak bisa dimuat (percobaan sebelumnya gagal)",
            loadError,
        )

        try {
            System.loadLibrary("reader-lib")
            loaded = true
        } catch (e: UnsatisfiedLinkError) {
            loadError = e
            throw VendorNativeUnavailable(
                "libreader-lib.so tidak ditemukan. Pastikan .so ada di jniLibs/armeabi-v7a/ " +
                    "dan device mendukung ABI 32-bit.",
                e,
            )
        }
    }

    val isLoaded: Boolean get() = loaded

    // ── fungsi native (signature dari readerLib.java) ─────────────────────

    /** `readerLib.findCard(int, byte[], byte[], int[])`. */
    external fun findCard(timeoutMs: Int, atqa: ByteArray, uid: ByteArray, status: IntArray): Boolean

    /** `readerLib.mifareAuth(byte, byte, byte[], byte, byte[], byte, int[])`. */
    external fun mifareAuth(
        block: Byte,
        keyType: Byte,
        key: ByteArray,
        keyLength: Byte,
        dataOut: ByteArray,
        dataType: Byte,
        status: IntArray,
    ): Boolean

    /** `readerLib.mifareRead(byte, byte[], int[])`. */
    external fun mifareRead(block: Byte, out: ByteArray, status: IntArray): Boolean

    /** `readerLib.mifareWrite(byte, byte[], int[])`. */
    external fun mifareWrite(block: Byte, data: ByteArray, status: IntArray): Boolean

    /** `readerLib.readerClDisconnect()`. */
    external fun readerClDisconnect()

    /** `readerLib.readerFlashAvail()`. */
    external fun readerFlashAvail(): Boolean

    /** `readerLib.getDeviceSN()` → nomor seri reader. */
    external fun getDeviceSN(): String
}

/**
 * ⭐ Binding JNI ke `libmdd-lib.so` — **inti ticketing**.
 *
 * ⭐ `mddTicketingBalanceTopupJNI` & `mddTicketingDeductJNI` adalah operasi
 * kartu native vendor: logika value block (blok 12/13/14), MAC/CRC, dan
 * counter anti-replay **sudah benar** di native ⇒ B1 tidak perlu
 * reimplementasi semantik kartu.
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

    // ── fungsi native (signature dari mddMoneyLib.java) ───────────────────

    /**
     * `mddMoneyLib.mddTicketingBalanceTopupJNI(sessionId, amount, block, ?, status)`
     * → ⭐ tulis saldo naik ke kartu.
     */
    external fun mddTicketingBalanceTopupJNI(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean

    /**
     * `mddMoneyLib.mddTicketingDeductJNI(sessionId, amount, block, ?, status)`
     * → ⭐ potong saldo dari kartu.
     */
    external fun mddTicketingDeductJNI(
        sessionId: Int,
        amount: Int,
        blocks: IntArray,
        strings: Array<String?>,
        status: IntArray,
    ): Boolean

    /** `mddMoneyLib.mddTicketingGenerateCrc(int[])` → CRC/MAC value block. */
    external fun mddTicketingGenerateCrc(blocks: IntArray): Boolean

    /** `mddMoneyLib.mddTicketingIsMyCardJNI(...)` → cek kartu milik kita. */
    external fun mddTicketingIsMyCardJNI(
        stringsOut: Array<String?>,
        intsOut: IntArray,
        stringsIn: Array<String?>,
        intsIn: IntArray,
    ): Boolean

    /** `mddMoneyLib.mddTicketingGetRegDbJNI(...)` → baca REG DB kartu. */
    external fun mddTicketingGetRegDbJNI(
        stringsOut: Array<String?>,
        intsOut: IntArray,
    ): Boolean

    /** `mddMoneyLib.mddTicketingCardResetBalance(int[])` → reset saldo kartu. */
    external fun mddTicketingCardResetBalance(ints: IntArray): Boolean

    /** `mddMoneyLib.mddTicketingLoadKey()` → muat kunci kartu ke reader. */
    external fun mddTicketingLoadKey()

    /** `mddMoneyLib.mddTicketingGetCardType(int[], int[])` → jenis kartu. */
    external fun mddTicketingGetCardType(intsOut: IntArray, intsIn: IntArray): Boolean
}
