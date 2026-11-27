package com.medicom.dudikov.nativecripto

/**
 * ⭐⭐⭐ Binding JNI ke `libcripto-lib.so` — **owner class HARUS persis**.
 *
 * ## Kenapa class ini terpisah dari `nativeLib`
 *
 * Implementasi 3DES-EDE3 (dan 3DES-EDE2) yang sebenarnya **tidak ada** di
 * `libnative-lib.so`. Audit `nm -D --defined-only` (27 Nov 2026) membuktikan:
 *
 * ```
 * libnative-lib.so → Java_..._nativeLib_des3cbcEncript      ← 2-key DES, BUKAN 3DES
 * libcripto-lib.so → Java_..._criptoLib_des3ede3cbcEncript  ← 3DES-EDE3 ✅
 *                     Java_..._criptoLib_des3ede3cbcDecript
 *                     Java_..._criptoLib_des3ede2cbcEncript
 *                     Java_..._criptoLib_des3ede2cbcDecript
 * ```
 *
 * ⇒ Simbol JNI yang benar adalah
 * `Java_com_medicom_dudikov_nativecripto_criptoLib_des3ede3cbcEncript`.
 * Kalau method ini diletakkan di class lain, symbol-nya berubah ⇒
 * `UnsatisfiedLinkError`.
 *
 * Bukti source of truth:
 * `.corpus/jadx_apiutils/sources/com/medicom/dudikov/nativecripto/criptoLib.java`
 *
 * ## Urutan parameter
 *
 * Vendor `nativeLib.des3ede3cbcEncript(bArr, bArr2, bArr3, bArr4)` adalah
 * **pass-through** ke `criptoLib.des3ede3cbcEncript(...)` dengan urutan
 * argumen identik. Call-site vendor `generateDebugCert()` meneruskan
 * `(IV random, KEY, DATA, OUT)` lalu mendekripsi hasilnya dengan
 * `Cipher.init(DECRYPT_MODE, key, iv)` yang sama ⇒ urutan native
 * **pasti** `(iv, key, data, out)`.
 *
 * ⭐ Sama dengan urutan method Java `halDriver.des3ede3cbcEncript`.
 */
class criptoLib {

    init {
        System.loadLibrary("cripto-lib")
    }

    /**
     * ⭐ Enkripsi 3DES-EDE3 CBC tanpa padding.
     *
     * @param iv   IV 8 byte.
     * @param key  kunci 24 byte (K1,K2,K3).
     * @param data payload kelipatan 8 byte.
     * @param out  buffer keluaran (panjang = panjang `data`).
     */
    external fun des3ede3cbcEncript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    )

    /** ⭐ Dekripsi 3DES-EDE3 CBC tanpa padding. Urutan argumen sama. */
    external fun des3ede3cbcDecript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    )

    /** 3DES-EDE2 (2 kunci, 16 byte) — enkripsi. */
    external fun des3ede2cbcEncript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    )

    /** 3DES-EDE2 (2 kunci, 16 byte) — dekripsi. */
    external fun des3ede2cbcDecript(
        iv: ByteArray,
        key: ByteArray,
        data: ByteArray,
        out: ByteArray,
    )
}
