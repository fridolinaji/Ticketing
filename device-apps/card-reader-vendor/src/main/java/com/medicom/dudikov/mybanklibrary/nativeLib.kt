package com.medicom.dudikov.mybanklibrary

import android.content.Context
import android.telephony.TelephonyManager
import com.medicom.dudikov.nativecripto.criptoLib
import com.medicom.organicdrv.utilsLib
import java.util.Random
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ⭐⭐⭐ Binding JNI ke `libnative-lib.so` (vendor MDD / medicom).
 *
 * ## Kenapa package & class HARUS persis `com.medicom.dudikov.mybanklibrary.nativeLib`
 *
 * Library native memanggil Java lewat JNI **nama simbol**:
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
 * - `findCardJNI(timeoutMs, uidOut16, statusOut, cardTypeOut)` —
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
 *
 * ## ⭐⭐⭐ Lima method yang DULU salah `external` (27 Nov 2026)
 *
 * Audit `nm -D --defined-only libnative-lib.so` (62 export JNI) +
 * decompile vendor **membuktikan** kelimanya **bukan** method native —
 * di vendor semuanya **wrapper Java murni**. Menulisnya `external` di sini
 * berarti symbol `Java_..._nativeLib_<nama>` yang **tidak ada** di `.so`
 * ⇒ `UnsatisfiedLinkError` pada panggilan pertama.
 *
 * | Method | Vendor | Implementasi lokal sekarang |
 * |:--|:--|:--|
 * | `des3ede3cbcEncript` | Java wrapper → `criptoLib` native | ➜ [des3ede3cbcEncript] (delegasikan ke `libcripto-lib.so`) |
 * | `des3ede3cbcDecript` | Java wrapper → `criptoLib` native | ➜ [des3ede3cbcDecript] |
 * | `getMACAddress` | Java murni (NetworkInterface) | ➜ [getMACAddress] |
 * | `activateDebug` | Java murni (DESede decrypt) | ➜ [activateDebug] |
 * | `generateDebugCert` | Java murni (DESede encrypt) | ➜ [generateDebugCert] |
 *
 * ⭐ Kunci kriptografi 3DES **tidak pernah** ditulis di file ini — semuanya
 * datang dari native (`getKeyJNI()`) atau dari key ceremony server.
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

    /** Kunci kerja 24 byte (transport key bawaan `.so`). */
    external fun getKeyJNI(): ByteArray

    /** ⭐ Data kartu terpilih (value block 16 byte). */
    external fun getDataJNI(): ByteArray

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

    /** ⭐ Signature app (`"SIGNATURE 1.00"` = build debug vendor). */
    external fun getSignature(): String

    /** ⭐ Simpan respons debug (hasil dekripsi key ceremony) ke `.so`. */
    external fun setDebugResponsJNI(context: Context, response: String)

    /** ⭐ Status perangkat (IMEI/android_id) — dipakai vendor untuk seed. */
    fun getPhoneStatus(context: Context): String =
        runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                "android_id",
            ) ?: ""
        }.getOrDefault("")

    // ── DES 3-EDE (wrapper Java ke `libcripto-lib.so`) ───────────────

    /**
     * ⭐ Enkripsi DES 3-EDE (EDE3) CBC tanpa padding.
     *
     * ⭐ Vendor: method **Java biasa** yang meneruskan ke
     * `new criptoLib().des3ede3cbcEncript(...)` — owner class native adalah
     * `com.medicom.dudikov.nativecripto.criptoLib` (`libcripto-lib.so`),
     * BUKAN `nativeLib`. Makanya deklarasi `external` di class ini akan
     * menghasilkan symbol yang tidak pernah ada ⇒ `UnsatisfiedLinkError`.
     *
     * @param iv   IV 8 byte.
     * @param key  kunci 24 byte.
     * @param data payload kelipatan 8 byte.
     * @param out  buffer keluaran.
     */
    fun des3ede3cbcEncript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    ) {
        criptoLib().des3ede3cbcEncript(iv, key, data, out)
    }

    /**
     * ⭐ Dekripsi DES 3-EDE (EDE3) CBC tanpa padding.
     *
     * @see des3ede3cbcEncript
     */
    fun des3ede3cbcDecript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    ) {
        criptoLib().des3ede3cbcDecript(iv, key, data, out)
    }

    // ── Debug / key ceremony ─────────────────────────────────────────

    /**
     * ⭐ MAC address per interface (Java murni, **bukan** native).
     *
     * Vendor `nativeLib.getMACAddress()` memakai `NetworkInterface`.
     * Format: `AA:BB:CC:DD:EE:FF` (uppercase, dipisah `:`).
     */
    fun getMACAddress(iface: String): String = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .firstOrNull { iface.isEmpty() || it.name.equals(iface, ignoreCase = true) }
            ?.hardwareAddress
            ?.joinToString(":") { "%02X".format(it) }
            .orEmpty()
    }.getOrDefault("")

    /**
     * ⭐ Aktivasi debug — vendor **Java murni**, bukan native.
     *
     * Alur vendor (dari `nativeLib.java:326-371`):
     *  1. Tentukan kunci 24 byte:
     *     - kalau `isRandomHasSet()` ⇒ `getStoredRandom()`
     *     - kalau signature build = `"SIGNATURE 1.00"` ⇒ IMEI, di-pad spasi
     *     - selain itu ⇒ MAC address `wlan0`, di-pad spasi
     *  2. Dekripsi payload hex dengan `DESede/CBC/NoPadding`, IV random 8 byte.
     *  3. Ambil substring dari penanda `"SIGNATURE"` lalu kirim ke
     *     `setDebugResponsJNI()` ⇒ `.so` menyimpan kunci runtime.
     *
     * ⭐ Gagal ⇒ `false` (bukan crash) — pemanggil bisa fallback.
     */
    fun activateDebug(context: Context, token: String): Boolean {
        if (token.isEmpty()) return false

        return try {
            val key24 = buildDebugKey(context)
            val iv = ByteArray(8).also { Random().nextBytes(it) }
            val cipher = Cipher.getInstance("DESede/CBC/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key24, "DESede"),
                IvParameterSpec(iv),
            )
            val plain = String(cipher.doFinal(utilsLib.HexStringToByteArray(token)))
            val marker = plain.indexOf("SIGNATURE")
            if (marker < 11) return false
            setDebugResponsJNI(context, plain.substring(marker - 11))
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * ⭐ Kunci 24 byte untuk [activateDebug] — persis aturan vendor.
     */
    private fun buildDebugKey(context: Context): ByteArray {
        val raw = when {
            isRandomHasSet() -> getStoredRandom()
            getSignature() == "SIGNATURE 1.00" -> deviceId(context)
            else -> getMACAddress("wlan0")
        }
        // ⭐ Vendor: `while (sb.length() < 24) sb.append(" ")`.
        return raw.padEnd(24, ' ').take(24).toByteArray(Charsets.UTF_8)
    }

    /** IMEI device (fallback vendor), string kosong kalau tidak tersedia. */
    private fun deviceId(context: Context): String = runCatching {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        tm?.deviceId.orEmpty()
    }.getOrDefault("")

    /**
     * ⭐ Sertifikat debug — vendor **Java murni**, bukan native.
     *
     * Alur vendor (`nativeLib.java:373-393`):
     *  1. IV random 8 byte.
     *  2. Enkripsi `getDataJNI()` memakai `getKeyJNI()` (3DES-EDE3 CBC, no pad).
     *  3. Hasil = hex string (tanpa padding).
     *
     * ⭐ Hex string inilah yang jadi payload `debug_response` untuk server
     * key ceremony.
     */
    fun generateDebugCert(): String {
        val key = getKeyJNI()
        val data = getDataJNI()
        val iv = ByteArray(8).also { Random().nextBytes(it) }
        val out = ByteArray(data.size)
        des3ede3cbcEncript(iv, key, data, out)
        return utilsLib.ByteArrayToHexString(out, 0, out.size)
    }

    /** ⭐ Random seed yang tersimpan di `.so` (dipakai `activateDebug`). */
    private external fun getStoredRandom(): String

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
