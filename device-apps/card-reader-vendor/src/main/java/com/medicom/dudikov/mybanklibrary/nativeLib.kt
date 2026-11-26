package com.medicom.dudikov.mybanklibrary

import android.content.Context

/**
 * ⭐⭐⭐ Binding JNI ke `libnative-lib.so` (vendor MDD / medicom).
 *
 * ## Kenapa package & class HARUS persis `com.medicom.dudikov.mybanklibrary.nativeLib`
 *
 * Library native memanggil Java lewat JMI **nama simbol**:
 * ```
 * Java_com_medicom_dudikov_mybanklibrary_nativeLib_findCardJNI
 * Java_com_medicom_dudikov_mybanklibrary_nativeLib_getMKey
 * Java_com_medicom_dudikov_mybanklibrary_nativeLib_mifareAuthJNI
 * ...
 * ```
 * Kalau package/class/nama method beda sedikit ⇒ `UnsatisfiedLinkError`.
 *
 * Bukti: `nm -D libnative-lib.so` di corpus F8.1 + decompile
 * `.corpus/jadx_apiutils/sources/com/medicom/dudikov/mybanklibrary/nativeLib.java`.
 *
 * ## Kontrak
 * - `findCardJNI(timeoutMs, uidOut16, cardTypeOut1, cardTypeOut)` —
 *   `cardTypeOut` diisi tipe kartu (`2` = MIFARE). `uidOut16` = UID 16 byte.
 * - `getMKey()` — **48 byte**: 3 × 16 byte (Mk, Mc, Wk) untuk AES.
 *   Dipakai `ApiUtils.initDeriveKey()` untuk menurunkan `Dk`.
 * - `mifareAuthJNI(block, keyTypeByte, key, block2, data2, flag, out)` —
 *   autentikasi sektor.
 * - `mifareReadBlockJNI(block, out16, out)` — baca blok 16 byte.
 * - `mifareWriteBlockJNI(block, data16, out)` — tulis blok.
 *
 * ## Engine reader
 * `new nativeLib(context, driver)` — `driver` menentukan transport:
 * | Nilai | Engine |
 * |:-:|:--|
 * | `0` | `USE_NFC_NATIVE` (NFC bawaan Android) |
 * | `1` | `USE_PAX_ENGGINE` |
 * | `8` | `USE_SunMiP2_ENGGINE` (SUNMI P2 / D2 Mini) |
 * | **`12`** | ⭐ **`USE_Dcard_D8_N` — reader DECARD via USB** |
 */
class nativeLib(context: Context, driver: Int) {

    init {
        System.loadLibrary("native-lib")
        loadLibraryJNI(context, driver, phoneStatus(context), 255)
    }

    private external fun loadLibraryJNI(
        context: Context,
        driver: Int,
        phoneStatus: String,
        extra: Int,
    )

    // ── Deteksi kartu ────────────────────────────────────────────────

    /**
     * ⭐ Cari kartu.
     *
     * @param timeoutMs batas waktu (ms).
     * @param uidOut buffer 16 byte untuk UID.
     * @param statusOut buffer 1 byte untuk status.
     * @param cardTypeOut buffer untuk tipe kartu (`2` = MIFARE).
     * @return true kalau kartu terdeteksi.
     */
    external fun findCardJNI(
        timeoutMs: Int,
        uidOut: ByteArray,
        statusOut: ByteArray,
        cardTypeOut: IntArray,
    ): Boolean

    // ── Key ──────────────────────────────────────────────────────────

    /** ⭐ Master key 48 byte (Mk 16 + Mc 16 + Wk 16). */
    external fun getMKey(): ByteArray

    /** Kunci kartu (per kartu). */
    external fun getKeyJNI(): ByteArray

    // ── MIFARE ───────────────────────────────────────────────────────

    /**
     * ⭐ Autentikasi MIFARE.
     *
     * @param block blok target (sektor = block >> 2).
     * @param keyTypeByte `'A'` (65) atau `'B'` (66).
     * @param key kunci 6 byte.
     * @param block2 blok kedua (dikombinasikan dengan `flag`).
     * @param data2 data kedua.
     * @param flag bit flag.
     * @param out buffer hasil.
     */
    external fun mifareAuthJNI(
        block: Byte,
        keyTypeByte: Byte,
        key: ByteArray,
        block2: Byte,
        data2: ByteArray,
        flag: Byte,
        out: IntArray,
    ): Boolean

    // ── DES 3-EDE (dipakai `.so` untuk enkripsi/dekripsi) ───────────

    /** ⭐ Dekripsi DES 3-EDE. Signature persis vendor: `([B[B[B[B)V`. */
    external fun des3ede3cbcDecript(
        data: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        out: ByteArray,
    )

    /** ⭐ Enkripsi DES 3-EDE. Signature persis vendor: `([B[B[B[B)V`. */
    external fun des3ede3cbcEncript(
        data: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        out: ByteArray,
    )

    /** Baca blok 16 byte. */
    external fun mifareReadBlockJNI(
        block: Byte,
        out: ByteArray,
        out2: IntArray,
    ): Boolean

    /** Tulis blok 16 byte. */
    external fun mifareWriteBlockJNI(
        block: Byte,
        data: ByteArray,
        out: IntArray,
    ): Boolean

    // ── Misc ─────────────────────────────────────────────────────────

    /** Serial number reader. */
    external fun readSN(): String

    /** Bunyikan buzzer. */
    external fun beepJNI()

    /** Tutup library. */
    external fun tryCloseLibJNI()

    /** Set random seed (IMEI/android_id). */
    external fun setRandom(value: String)

    /** Cek apakah lib sudah ter-init dengan random. */
    external fun isRandomHasSet(): Boolean

    /** ⭐ Status perangkat (IMEI/android_id) — dipakai vendor untuk seed. */
    fun getPhoneStatus(context: Context): String =
        runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                "android_id",
            ) ?: ""
        }.getOrDefault("")

    /** ⭐ MAC address. */
    external fun getMACAddress(iface: String): String

    /** ⭐ Aktivasi debug (hanya untuk developer vendor). */
    external fun activateDebug(context: Context, token: String): Boolean

    /** ⭐ Sertifikat debug. */
    external fun generateDebugCert(): String

    private companion object {
        /**
         * Status perangkat yang di-pass ke library native.
         * Vendor mengambil dari `Settings.Secure`/IMEI.
         */
        fun phoneStatus(context: Context): String =
            runCatching {
                android.provider.Settings.Secure.getString(
                    context.contentResolver,
                    "android_id",
                ) ?: ""
            }.getOrDefault("")
    }
}
