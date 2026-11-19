<?php

namespace Tests\Feature\License;

use App\Services\License\InvalidActivationCodeException;
use App\Services\License\LicenseSigner;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.1 — Tanda tangan kode aktivasi.
 *
 * Model keamanan (keputusan Aji 18 Nov 2026, Design-Doc v2.2 §v2.2-J):
 * kode aktivasi ditandatangani ASIMETRIS — private key di sisi penerbit (kita),
 * **public key saja** di server klien. Server klien memverifikasi, tidak bisa
 * menerbitkan. Kalau private key ada di server klien → klien bisa mengaktivasi
 * lisensi sendiri tanpa bayar.
 *
 * Kontrak:
 *  - kode valid            -> verify() mengembalikan payload asli
 *  - 1 karakter diubah     -> DITOLAK (bad_signature)
 *  - key_id tak dikenal     -> DITOLAK (unknown_key) — fail-closed
 *  - kode malformed        -> DITOLAK (malformed)
 *  - rotasi kunci          -> kode dari kunci LAMA tetap diterima (overlap)
 */
class LicenseSignerTest extends TestCase
{
    use RefreshDatabase;

    private const KEY_ID = 'k2026a';

    private static string $privatePem = '';

    private static string $publicPem = '';

    private string $privateKeyPath = '';

    public static function setUpBeforeClass(): void
    {
        parent::setUpBeforeClass();

        $key = openssl_pkey_new([
            'private_key_bits' => 2048,
            'private_key_type' => OPENSSL_KEYTYPE_RSA,
        ]);

        // ⭐ openssl_pkey_export menulis ke variabel LOKAL (by-reference), bukan ke static
        //   property — jadi harus di-assign eksplisit.
        $pem = '';
        openssl_pkey_export($key, $pem);
        self::$privatePem = $pem;

        $details = openssl_pkey_get_details($key);
        self::$publicPem = $details['key'];
    }

    protected function setUp(): void
    {
        parent::setUp();

        $this->privateKeyPath = sys_get_temp_dir().'/f5-issuer-'.getmypid().'.pem';
        file_put_contents($this->privateKeyPath, self::$privatePem);

        config([
            'license.issuer_private_key_path' => $this->privateKeyPath,
            'license.issuer_key_id'             => self::KEY_ID,
        ]);

        $this->storeTrustedKey(self::KEY_ID, self::$publicPem);
    }

    protected function tearDown(): void
    {
        if ($this->privateKeyPath !== '' && is_file($this->privateKeyPath)) {
            unlink($this->privateKeyPath);
        }

        parent::tearDown();
    }

    /** Simpan public key tepercaya di tabel `license_trusted_keys` (global, mendukung rotasi). */
    private function storeTrustedKey(string $keyId, string $pem, ?string $validTo = null): void
    {
        DB::table('license_trusted_keys')->updateOrInsert(
            ['key_id' => $keyId],
            [
                'pem'        => $pem,
                'valid_from' => now()->subDay(),
                'valid_to'   => $validTo,
                'created_at' => now(),
            ],
        );
    }

    private function payload(array $overrides = []): array
    {
        return array_merge([
            'v'           => 1,
            'key_id'      => self::KEY_ID,
            'merchant_id' => 1,
            'period'      => '2026-11',
            'starts_at'   => '2026-11-01T00:00:00+07:00',
            'not_after'   => '2026-11-30T23:59:59+07:00',
            'issued_at'   => '2026-11-01T09:00:00+07:00',
            'code_id'     => 'c0de-1234',
        ], $overrides);
    }

    public function test_kode_valid_dapat_diverifikasi_dan_payload_kembali(): void
    {
        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));
        $code = $signer->sign($this->payload());

        $this->assertStringStartsWith('LIC1.', $code);
        $this->assertSame($this->payload(), $signer->verify($code));
    }

    public function test_kode_manipulasi_satu_karakter_ditolak(): void
    {
        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));
        $code = $signer->sign($this->payload());

        // Ubah 1 karakter di TENGAH payload (kelompok 4 byte utuh) -> base64 tetap valid,
        // isi payload berubah -> tanda tangan tidak cocok.
        $parts = explode('.', $code);
        $mid = 5;
        $original = $parts[1][$mid] ?? 'A';
        $parts[1][$mid] = $original === 'B' ? 'C' : 'B';
        $tampered = implode('.', $parts);

        $this->assertNotSame($code, $tampered, 'Kode uji harus benar-benar berubah.');

        try {
            $signer->verify($tampered);
            $this->fail('Kode yang dimanipulasi harus ditolak.');
        } catch (InvalidActivationCodeException $e) {
            $this->assertSame('bad_signature', $e->reason);
        }
    }

    public function test_kode_dengan_key_id_tidak_dikenal_ditolak(): void
    {
        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));
        $code = $signer->sign($this->payload(['key_id' => 'k-tidak-ada']));

        try {
            $signer->verify($code);
            $this->fail('Kode dengan key_id tak dikenal harus ditolak.');
        } catch (InvalidActivationCodeException $e) {
            $this->assertSame('unknown_key', $e->reason);
        }
    }

    public function test_kode_malformed_ditolak(): void
    {
        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));

        foreach (['', 'bukan-kode', 'LIC1', 'LIC1.a.b', 'XYZ1.abc.def'] as $bad) {
            try {
                $signer->verify($bad);
                $this->fail('Kode malformed harus ditolak: '.$bad);
            } catch (InvalidActivationCodeException $e) {
                $this->assertSame('malformed', $e->reason);
            }
        }
    }

    public function test_rotasi_kunci_kode_lama_tetap_diterima(): void
    {
        // Kunci BARU ditambahkan, kode dari kunci LAMA (yang masih di store) harus tetap valid.
        $newKey = openssl_pkey_new([
            'private_key_bits' => 2048,
            'private_key_type' => OPENSSL_KEYTYPE_RSA,
        ]);
        $newPublic = openssl_pkey_get_details($newKey)['key'];
        $this->storeTrustedKey('k2026b', $newPublic);

        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));
        $code = $signer->sign($this->payload(['key_id' => self::KEY_ID]));

        $verified = $signer->verify($code);
        $this->assertSame(self::KEY_ID, $verified['key_id']);
    }

    public function test_kode_dengan_kunci_yang_masa_berlaku_sudah_lewat_ditolak(): void
    {
        // Kunci lama yang sudah tidak berlaku -> kode lama ikut ditolak (rotasi menutup jendela).
        $this->storeTrustedKey('k2026a', self::$publicPem, now()->subMinute()->toIso8601String());

        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));
        $code = $signer->sign($this->payload());

        try {
            $signer->verify($code);
            $this->fail('Kode dengan kunci kedaluwarsa harus ditolak.');
        } catch (InvalidActivationCodeException $e) {
            $this->assertSame('key_expired', $e->reason);
        }
    }

    public function test_penerbit_tanpa_private_key_melempar_pesan_jelas(): void
    {
        config(['license.issuer_private_key_path' => '/tmp/tidak-ada-f5.pem']);

        $signer = new LicenseSigner(app(\App\Services\License\TrustedKeyStore::class));

        $this->expectException(\RuntimeException::class);
        $this->expectExceptionMessageMatches('/private key/i');
        $signer->sign($this->payload());
    }
}
