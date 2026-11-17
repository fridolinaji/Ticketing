<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Crypto;

/**
 * ⭐ AES/CBC/PKCS5Padding — implementasi PERSIS seperti JCE Java.
 *
 * ⭐⭐ Kontrak diambil dari `id.mdd.mifare_mdd_lib.services.ApiUtils`
 *    (APK loket existing, hasil decompile):
 *
 * ```java
 * private final byte[] encryptData(byte[] data, SecretKeySpec secretKey) {
 *     Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
 *     byte[] bArr = new byte[16];       // ⭐ IV = 16 byte NOL
 *     for (int i = 0; i < 16; i++) bArr[i] = 0;
 *     cipher.init(1, secretKey, new IvParameterSpec(bArr));
 *     return cipher.doFinal(data);
 * }
 * ```
 *
 * ⭐ Penting:
 *  · IV **NOL**, bukan acak ⇒ enkripsi deterministik (dan bisa diuji)
 *  · PKCS5Padding (== PKCS7 di JCE untuk blok 16 byte)
 *  · Kunci adalah byte RAW hasil `SecretKeySpec.getEncoded()`
 */
final class Aes
{
    /** ⭐ Panjang IV AES-CBC = 16 byte, dan di kontrak selalu NOL. */
    public const IV_LENGTH = 16;

    private function __construct()
    {
    }

    /**
     * ⭐ IV kontrak: 16 byte NOL.
     */
    public static function iv(): string
    {
        return str_repeat("\0", self::IV_LENGTH);
    }

    /**
     * Enkripsi (JCE mode 1 = ENCRYPT).
     *
     * @throws \RuntimeException bila konfigurasi OpenSSL tidak mendukung AES-256-CBC.
     */
    public static function encrypt(string $plaintext, string $key): string
    {
        $ciphertext = openssl_encrypt(
            $plaintext,
            'aes-256-cbc',
            $key,
            OPENSSL_RAW_DATA,
            self::iv(),
        );

        if ($ciphertext === false) {
            throw new \RuntimeException('AES-256-CBC encryption failed');
        }

        return $ciphertext;
    }

    /**
     * Dekripsi (JCE mode 2 = DECRYPT).
     *
     * ⭐ Padding dicek ketat: data yang salah kunci / rusak harus GAGAL,
     * bukan menghasilkan plaintext palsu.
     */
    public static function decrypt(string $ciphertext, string $key): string
    {
        $plaintext = openssl_decrypt(
            $ciphertext,
            'aes-256-cbc',
            $key,
            OPENSSL_RAW_DATA,
            self::iv(),
        );

        if ($plaintext === false) {
            throw new \RuntimeException('AES-256-CBC decryption failed (wrong key or corrupt data)');
        }

        return $plaintext;
    }
}
