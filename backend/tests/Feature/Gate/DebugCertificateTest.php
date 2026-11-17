<?php

declare(strict_types=1);

namespace Tests\Feature\Gate;

use App\Services\Gate\DebugCertificate;
use App\Services\Gate\TripleDes;
use Tests\TestCase;

/**
 * ⭐ Uji debug certificate (key ceremony server).
 *
 * ⚠️ IV WAJIB DETERMINISTIK.
 * Device harus bisa mendekripsi `debug_response` yang kita kirim.
 * Kalau IV acak, device tidak punya cara mengetahuinya ⇒ handshake mustahil.
 *
 * Rumus (kontrak server <-> device):
 *   IV = SHA-256(key || "ticketing-debug-iv-v1")[0..8]
 */
class DebugCertificateTest extends TestCase
{
    private const KEY_ASCII = '0123456789AB0123456789AB';

    public function test_derive_iv_is_deterministic(): void
    {
        $key = self::KEY_ASCII;

        $a = DebugCertificate::deriveIv($key);
        $b = DebugCertificate::deriveIv($key);

        $this->assertSame($a, $b, 'IV harus sama untuk kunci yang sama');
        $this->assertSame(8, strlen($a), 'IV 3DES = 8 byte');
    }

    public function test_derive_iv_matches_known_vector(): void
    {
        // ⭐ Golden vector — sama dengan test Kotlin
        //   `KeyCeremonyClientTest.deriveIv matches php golden vector`.
        $iv = DebugCertificate::deriveIv(self::KEY_ASCII);

        $this->assertSame('6EF4066A994A686D', strtoupper(bin2hex($iv)));
    }

    public function test_different_keys_give_different_iv(): void
    {
        $a = DebugCertificate::deriveIv(self::KEY_ASCII);
        $b = DebugCertificate::deriveIv('FFEE00112233445566778899AABB');

        $this->assertNotSame($a, $b);
    }

    public function test_iv_is_derived_from_key_not_random(): void
    {
        // ⭐ sadness: dua panggilan generate() dengan kunci sama WAJIB
        //   menghasilkan IV sama (deterministik), bukan acak.
        $key = self::KEY_ASCII;
        $iv1 = DebugCertificate::deriveIv($key);
        $iv2 = DebugCertificate::deriveIv($key);

        $this->assertSame(bin2hex($iv1), bin2hex($iv2));
    }

    public function test_client_can_decrypt_ciphertext_with_derived_iv(): void
    {
        // ⭐ Simulasi device:enkripsi di server, dekripsi di sisi device
        //   memakai kunci + IV yang DITURUNKAN (bukan dikirim).
        $key = self::KEY_ASCII;
        $plain = '0123456789ABCDEF01234567'; // 24 byte (kelipatan 8, no padding)

        $iv = DebugCertificate::deriveIv($key);
        $des = new TripleDes($key);
        $cipher = $des->cbcEncrypt($plain, $iv);

        // device: derive IV sendiri dari kunci yang sama
        $deviceIv = DebugCertificate::deriveIv($key);
        $decrypted = $des->cbcDecrypt($cipher, $deviceIv);

        $this->assertSame($plain, $decrypted);
    }

    public function test_ciphertext_is_deterministic_for_same_key_and_plaintext(): void
    {
        $key = self::KEY_ASCII;
        $plain = '0123456789ABCDEF01234567';
        $des = new TripleDes($key);

        $a = $des->cbcEncrypt($plain, DebugCertificate::deriveIv($key));
        $b = $des->cbcEncrypt($plain, DebugCertificate::deriveIv($key));

        $this->assertSame(bin2hex($a), bin2hex($b));
    }
}
