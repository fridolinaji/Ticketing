package id.mdd.ticketing.shared.crypto

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ⭐ 3DES DES-EDE3-CBC **tanpa padding**.
 *
 * Kontrak dari native vendor `libnative-lib.so`:
 * ```
 * SecretKeySpec(key24, "DESede")
 * Cipher.getInstance("DESede/CBC/NoPadding")
 * iv = 8 byte
 * output  ==  panjang input  (TIDAK ada padding)
 * ```
 *
 * ⭐️ KHUSUS JCE — perilaku berbeda dari PHP:
 * Provider JCE dengan mode `NoPadding` **tidak** memvalidasi maupun menghapus
 * padding. `doFinal()` mengembalikan tepat sepanjang input.
 * Karena itu di Kotlin TIDAK perlu blok crafted seperti di PHP.
 *
 * (Di PHP, `openssl_decrypt` dengan `OPENSSL_RAW_DATA` tanpa
 * `OPENSSL_ZERO_PADDING` tetap memvalidasi padding PKCS#7 dan gagal dengan
 * `bad decrypt` — itu sebabnya implementasi PHP memakai blok crafted
 * `cNext = E(0x08 x 8 XOR ck)`.)
 *
 * Port dari `backend/app/Services/Gate/TripleDes.php`. Kedua implementasi
 * memakai golden vector yang sama (lihat test).
 */
object TripleDes {

    const val CIPHER = "DESede/CBC/NoPadding"
    const val BLOCK_SIZE = 8
    const val KEY_SIZE = 24

    /**
     * Enkripsi — panjang output PERSIS sama dengan input.
     *
     * @param plain payload, WAJIB kelipatan 8 byte (tanpa padding)
     */
    fun cbcEncrypt(plain: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        require(key.size == KEY_SIZE) { "Kunci 3DES harus 24 byte." }
        require(iv.size == BLOCK_SIZE) { "IV harus 8 byte." }
        require(plain.isNotEmpty()) { "Payload tidak boleh kosong." }
        require(plain.size % BLOCK_SIZE == 0) {
            "Data harus kelipatan 8 byte (tanpa padding)."
        }

        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DESede"), IvParameterSpec(iv))

        return cipher.doFinal(plain)
    }

    /**
     * Dekripsi — panjang output PERSIS sama dengan input.
     *
     * @param cipherText WAJIB kelipatan 8 byte
     */
    fun cbcDecrypt(cipherText: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        require(key.size == KEY_SIZE) { "Kunci 3DES harus 24 byte." }
        require(iv.size == BLOCK_SIZE) { "IV harus 8 byte." }
        require(cipherText.isNotEmpty()) { "Ciphertext tidak boleh kosong." }
        require(cipherText.size % BLOCK_SIZE == 0) {
            "Ciphertext harus kelipatan 8 byte."
        }

        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "DESede"), IvParameterSpec(iv))

        return cipher.doFinal(cipherText)
    }

    /**
     * Alias dekripsi no-padding.
     *
     * Sama dengan [cbcDecrypt] — JCE `NoPadding` tidak melepas padding.
     */
    fun cbcDecryptNoPadding(cipherText: ByteArray, key: ByteArray, iv: ByteArray): ByteArray =
        cbcDecrypt(cipherText, key, iv)
}
