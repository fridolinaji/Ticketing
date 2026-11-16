<?php

namespace App\Services\Gate;

use InvalidArgumentException;
use RuntimeException;

/**
 * ⭐ 3DES (DES-EDE3) mode CBC TANPA padding.
 *
 * Kontrak native Android (`des3ede3cbcEncript`):
 *   out = new byte[input.length]  ->  ciphertext PANJANG SAMA dengan input
 *   Cipher.getInstance("DESede/CBC/NoPadding")
 *
 * ─────────────────────────────────────────────────────────────────────────
 * ⚠️ HAMBATAN PHP + OpenSSL 3.x (verified di PHP 8.5.4 / OpenSSL 3.5.5)
 * ─────────────────────────────────────────────────────────────────────────
 * 1) `openssl_encrypt(..., OPENSSL_RAW_DATA)` untuk cipher CBC **menambah
 *    satu blok** di akhir ciphertext (8 byte untuk input kelipatan 8).
 *    → Enkripsi: ambil `substr($out, 0, strlen($data))`.
 *      Hasilnya BIT-PER-BIT identik dengan `openssl enc -des-ede3-cbc -nopad`.
 *
 * 2) `openssl_decrypt(..., OPENSSL_RAW_DATA)` **TIDAK bisa** mendekripsi
 *    ciphertext no-padding berukuran kelipatan blok: OpenSSL selalu memvalidasi
 *    padding PKCS#7 pada blok terakhir dan gagal dengan "bad decrypt".
 *    Chorus: PHP tidak menyediakan mode no-padding untuk dekripsi CBC.
 *
 * ✅ SOLUSI (tanpa menulis DES sendiri):
 *    Dekripsi dilakukan dengan menambahkan SATU blok crafted di akhir, lalu
 *    membiarkan OpenSSL menanganinya sebagai padding:
 *
 *      ck    = blok terakhir ciphertext
 *      want  = 0x08 x 8  XOR  ck          (plaintext sintetis untuk blok tambahan)
 *      cNext = E(want)                   (E dihitung via 'des-ede3-ecb')
 *      hasil = openssl_decrypt(ct || cNext, ..., OPENSSL_RAW_DATA, $iv)
 *
 *    OpenSSL kemudian menghapus blok tambahan itu sebagai padding PKCS#7
 *    dan mengembalikan tepat N byte plaintext asli.
 *
 *    Rumus `cNext = E(0x08 x 8 XOR ck)` WAJIB memakai XOR DI DALAM argumen E:
 *    DES bukan linear terhadap XOR, sehingga `E(x) XOR ck` ≠ `E(x XOR ck)`.
 *
 * Rujukan: FIPS 46-3 (DES) + SP 800-67 (3DES).
 * Validasi: `TripleDesTest` membandingkan dua arah terhadap `openssl enc/-d
 * -nopad` CLI sebagai acuan independen.
 */
final class TripleDes
{
    public const CIPHER = 'des-ede3-cbc';

    /** Cipher ECB hanya dipakai untuk menghitung blok tambahan saat dekripsi. */
    private const CIPHER_ECB = 'des-ede3-ecb';

    /** Padding sintetis: 8 byte bernilai 0x08 → OpenSSL akan menghapus 8 byte. */
    private const PADDING_BLOCK = "\x08\x08\x08\x08\x08\x08\x08\x08";

    public function __construct(private readonly string $key)
    {
        if (strlen($key) !== 24) {
            throw new InvalidArgumentException('Kunci 3DES harus 24 byte.');
        }
    }

    /**
     * CBC tanpa padding. Panjang output = panjang input.
     */
    public function cbcEncrypt(string $data, string $iv): string
    {
        $this->assertIv($iv);

        if (strlen($data) % 8 !== 0) {
            throw new InvalidArgumentException('Data harus kelipatan 8 byte (tanpa padding).');
        }

        if ($data === '') {
            return '';
        }

        $encrypted = openssl_encrypt($data, self::CIPHER, $this->key, OPENSSL_RAW_DATA, $iv);
        if ($encrypted === false) {
            throw new RuntimeException('Enkripsi 3DES gagal: '.openssl_error_string());
        }

        // ⭐ Buang satu blok padding tambahan yang ditambahkan OpenSSL.
        return substr($encrypted, 0, strlen($data));
    }

    /**
     * CBC tanpa padding. Panjang output = panjang input.
     */
    public function cbcDecrypt(string $data, string $iv): string
    {
        $this->assertIv($iv);

        if (strlen($data) % 8 !== 0) {
            throw new InvalidArgumentException('Data harus kelipatan 8 byte (tanpa padding).');
        }

        if ($data === '') {
            return '';
        }

        $this->assertEcbAvailable();

        $lastBlock = substr($data, -8);

        // Plaintext sintetis untuk blok tambahan: 0x08 x 8 XOR blok terakhir.
        $want = self::PADDING_BLOCK ^ $lastBlock;

        // C'(k+1) = E(P'(k+1)). XOR harus DI DALAM argumen E (DES bukan linear).
        $nextBlock = openssl_encrypt($want, self::CIPHER_ECB, $this->key, OPENSSL_RAW_DATA);
        if ($nextBlock === false || strlen($nextBlock) < 8) {
            throw new RuntimeException('Blok tambahan 3DES gagal dihitung: '.openssl_error_string());
        }
        $nextBlock = substr($nextBlock, 0, 8);

        $plain = openssl_decrypt(
            $data.$nextBlock,
            self::CIPHER,
            $this->key,
            OPENSSL_RAW_DATA,
            $iv
        );

        if ($plain === false) {
            throw new RuntimeException('Dekripsi 3DES gagal: '.openssl_error_string());
        }

        // OpenSSL menghapus blok tambahan sebagai padding -> sisa = N byte asli.
        return substr($plain, 0, strlen($data));
    }

    private function assertIv(string $iv): void
    {
        if (strlen($iv) !== 8) {
            throw new InvalidArgumentException('IV harus 8 byte.');
        }
    }

    private function assertEcbAvailable(): void
    {
        if (! in_array(self::CIPHER_ECB, openssl_get_cipher_methods(), true)) {
            throw new RuntimeException(
                'Cipher "'.self::CIPHER_ECB.'" tidak tersedia di build OpenSSL ini; '
                .'dekripsi 3DES no-padding tidak bisa dilakukan.'
            );
        }
    }
}
