<?php

declare(strict_types=1);

namespace Ticketing\CryptoService\Tests;

use PHPUnit\Framework\TestCase;
use Ticketing\CryptoService\Crypto\Aes;
use Ticketing\CryptoService\Crypto\DeriveKey;

/**
 * ⭐ Uji inti kripto `library/v1/*`.
 *
 * ⭐ Golden vector berasal dari ORACLE JAVA (JCE javax.crypto) yang menyalin
 * algoritma `initDeriveKey()` + `encryptRequest()` dari APK loket existing.
 * Jadi test ini membandingkan implementasi PHP OpenSSL terhadap hasil JCE.
 */
final class DeriveKeyTest extends TestCase
{
    /** @return array<int, array<string, string>> */
    private function vectors(): array
    {
        $raw = file_get_contents(__DIR__.'/Fixtures/golden_vectors.json');
        self::assertIsString($raw, 'golden_vectors.json harus terbaca');

        $decoded = json_decode($raw, true);
        self::assertIsArray($decoded);

        return $decoded['vectors'];
    }

    /**
     * ⭐ DK harus persis sama dengan hasil oracle Java.
     */
    public function test_derived_key_matches_java_oracle(): void
    {
        foreach ($this->vectors() as $v) {
            $deriver = new DeriveKey($v['mk'], $v['mc'], $v['wk']);

            self::assertSame(
                $v['dk'],
                $deriver->derive(),
                'DK harus identik dengan oracle Java untuk '.$v['name']
            );
        }
    }

    /**
     * ⭐ Ciphertext harus identik dengan oracle Java.
     */
    public function test_ciphertext_matches_java_oracle(): void
    {
        foreach ($this->vectors() as $v) {
            $deriver = new DeriveKey($v['mk'], $v['mc'], $v['wk']);
            $actual = bin2hex(Aes::encrypt($v['plaintext'], $deriver->derive()));

            self::assertSame(
                $v['ciphertext_hex'],
                $actual,
                'Ciphertext harus identik dengan oracle Java untuk '.$v['name']
            );
        }
    }

    /**
     * ⭐ Bolak-balik encrypt → decrypt harus mengembalikan plaintext.
     */
    public function test_encrypt_decrypt_round_trip(): void
    {
        foreach ($this->vectors() as $v) {
            $deriver = new DeriveKey($v['mk'], $v['mc'], $v['wk']);

            $encrypted = $deriver->encryptRequest($v['plaintext']);

            self::assertSame($v['plaintext'], $deriver->decryptRequest($encrypted));
        }
    }

    /**
     * ⭐ Base64 gaya Android `Base64.DEFAULT` (76 char/line + newline akhir)
     * harus bisa didekripsi — inilah yang dikirim APK existing.
     */
    public function test_decrypt_accepts_android_base64_default_format(): void
    {
        $v = $this->vectors()[0];
        $deriver = new DeriveKey($v['mk'], $v['mc'], $v['wk']);

        $androidStyle = DeriveKey::encodeBase64Default(
            Aes::encrypt($v['plaintext'], $deriver->derive())
        );

        self::assertStringContainsString("\n", $androidStyle, 'gaya DEFAULT harus punya line break');
        self::assertSame($v['plaintext'], $deriver->decryptRequest($androidStyle));
    }

    /**
     * ⭐ IV kontrak = 16 byte NOL (bukan acak) ⇒ enkripsi deterministik.
     */
    public function test_iv_is_sixteen_zero_bytes(): void
    {
        self::assertSame(16, strlen(Aes::iv()));
        self::assertSame(str_repeat("\0", 16), Aes::iv());
    }

    /**
     * ⭐ Enkripsi harus deterministik (IV nol) — dua kali hasilnya sama.
     */
    public function test_encryption_is_deterministic(): void
    {
        $v = $this->vectors()[0];
        $deriver = new DeriveKey($v['mk'], $v['mc'], $v['wk']);

        self::assertSame(
            $deriver->encryptRequest($v['plaintext']),
            $deriver->encryptRequest($v['plaintext'])
        );
    }

    /**
     * ⭐ Kunci dengan panjang salah harus DITOLAK (bukan dipotong/di-parse).
     */
    public function test_invalid_key_length_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        new DeriveKey('terlalu pendek', str_repeat('0', 32), str_repeat('0', 32));
    }

    /**
     * ⭐ Dekripsi dengan kunci salah harus GAGAL, bukan menghasilkan sampah.
     */
    public function test_decrypt_with_wrong_key_fails(): void
    {
        $v = $this->vectors()[0];
        $good = new DeriveKey($v['mk'], $v['mc'], $v['wk']);
        $bad = new DeriveKey($v['mk'], $v['mc'], str_repeat('a', 32));

        $this->expectException(\RuntimeException::class);
        $bad->decryptRequest($good->encryptRequest($v['plaintext']));
    }

    /**
     * ⭐ Payload Base64 rusak harus ditolak dengan pesan jelas.
     */
    public function test_invalid_base64_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        DeriveKey::decodeBase64('!!!bukan base64!!!');
    }

    /**
     * ⭐ Payload Base64 kosong harus ditolak.
     */
    public function test_empty_base64_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        DeriveKey::decodeBase64("   \n  ");
    }
}
