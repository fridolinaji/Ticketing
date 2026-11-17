<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Crypto;

/**
 * ⭐⭐ Derive kunci API (`DK`) — algoritma dari `initDeriveKey()` di
 * `id.mdd.mifare_mdd_lib.services.ApiUtils` (APK loket existing).
 *
 * ```java
 * public final void initDeriveKey() {
 *     byte[] encoded = mk.getEncoded();                       // MK: 32 byte ASCII hex
 *     String key1str = ByteArrayToHexString(
 *             encryptData(encoded, mc));                       // ⭐ hex(AES(MK, MC))
 *     byte[] bytes = key1str.getBytes(Charsets.UTF_8);        // 64 char ASCII
 *     String key2B16 = ByteArrayToHexString(
 *             slice(encryptData(bytes, wk), 0, 15));          // ⭐ 16 byte pertama
 *     byte[] bytes2 = key2B16.getBytes(Charsets.UTF_8);      // 32 char ASCII
 *     dk = new SecretKeySpec(bytes2, "AES");                 // ⭐ AES-256 kunci teks
 * }
 * ```
 *
 * ⭐⭐ Rantai 3 tahap:
 * ```
 * MK  --AES(MC)-->  hex(64)  --AES(WK)[0..15]-->  hex(32)  ==  DK
 * ```
 * Semua kunci adalah **32 karakter ASCII heksadesimal** (32 byte), bukan
 * 16 byte biner ⇒ kunci AES-256 berbentuk teks hex.
 */
final class DeriveKey
{
    /**
     * @param string $mk Kunci master — 32 char ASCII hex (32 byte)
     * @param string $mc Kunci MAC — 32 char ASCII hex (32 byte)
     * @param string $wk Kunci working — 32 char ASCII hex (32 byte)
     */
    public function __construct(
        private readonly string $mk,
        private readonly string $mc,
        private readonly string $wk,
    ) {
        foreach (['mk' => $mk, 'mc' => $mc, 'wk' => $wk] as $name => $value) {
            if (strlen($value) !== 32) {
                throw new \InvalidArgumentException(
                    sprintf('Kunci %s harus 32 karakter ASCII hex, bukan %d byte', $name, strlen($value))
                );
            }
        }
    }

    /**
     * ⭐ Turunkan `DK` (kunci AES-256 untuk payload `library/v1/*`).
     */
    public function derive(): string
    {
        // Tahap 1: hex(AES-CBC(MK, MC)) -> 64 char ASCII
        $key1 = bin2hex(Aes::encrypt($this->mk, $this->mc));

        // Tahap 2: 16 byte pertama AES-CBC(key1, WK) -> hex -> 32 char ASCII
        $stage2 = Aes::encrypt($key1, $this->wk);
        $key2 = bin2hex(substr($stage2, 0, 16));

        return $key2;
    }

    /**
     * Enkripsi payload request — identik dengan `encryptRequest()` di APK.
     *
     * ⭐ APK memakai `Base64.encodeToString(..., Base64.DEFAULT)` yang
     * ⭐ **menyisipkan line break setiap 76 karakter** dan mengakhiri newline.
     * ⚠️ Untuk interoperabilitas penuh, mode itu ikut dipertahankan di
     * `encodeBase64Default()`; `encodeBase64()` menghasilkan varian polos.
     */
    public function encryptRequest(string $plaintext): string
    {
        return self::encodeBase64(Aes::encrypt($plaintext, $this->derive()));
    }

    /**
     * Dekripsi payload request (untuk sisi server / verifikasi).
     */
    public function decryptRequest(string $base64): string
    {
        $raw = self::decodeBase64($base64);

        return Aes::decrypt($raw, $this->derive());
    }

    /**
     * ⭐ Base64 gaya Android `Base64.DEFAULT` (76 char/line + newline akhir).
     */
    public static function encodeBase64Default(string $data): string
    {
        $encoded = base64_encode($data);
        $chunks = str_split($encoded, 76);

        return implode("\n", $chunks)."\n";
    }

    /**
     * ⭐ Base64 polos (tanpa line break).
     */
    public static function encodeBase64(string $data): string
    {
        return base64_encode($data);
    }

    /**
     * ⭐ Dekode Base64 yang meny accommodating line break + whitespace.
     *
     * ⭐ APK memakai `Base64.DEFAULT` ⇒ payload bisa berisi `\n`.
     * `base64_decode(..., false)` TOLERAN whitespace — tapi whitespace
     * di tengah string diproses sebagai karakter valid, jadi lebih aman
     * dibersihkan eksplisit dulu.
     */
    public static function decodeBase64(string $data): string
    {
        $clean = preg_replace('/\s+/', '', $data) ?? '';

        if ($clean === '') {
            throw new \InvalidArgumentException('Payload Base64 kosong');
        }

        $raw = base64_decode($clean, true);

        if ($raw === false) {
            throw new \InvalidArgumentException('Payload bukan Base64 yang valid');
        }

        return $raw;
    }
}
