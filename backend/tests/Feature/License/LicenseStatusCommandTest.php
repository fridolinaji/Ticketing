<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\User;
use App\Services\License\LicenseSigner;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\File;
use Tests\TestCase;

/**
 * ⭐⭐⭐ F8.3 — Command `license:status` (dipakai deploy script verify).
 *
 * ⭐ Kontrak:
 *  - Menampilkan status lisensi REAL (dihitung dari grant bertanda tangan),
 *    bukan dari kolom `status`/`not_after` mentah di DB.
 *  - `status` di DB = 'expired' tapi grant valid & belum habis
 *    => TETAP 'active' (sumber kebenaran = payload).
 *  - grant valid tapi `not_after` sudah lewat => 'expired' + boleh tulis = TIDAK.
 *  - Tidak ada lisensi => keluar dengan pesan jelas, bukan error liar.
 */
class LicenseStatusCommandTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    /** @var string */
    private string $trustedKeyPath;

    /** @var string */
    private string $issuerPrivatePath;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);
        $this->admin = User::where('username', 'admin')->firstOrFail();

        $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        $issuerPrivate = '';
        openssl_pkey_export($key, $issuerPrivate);
        $this->issuerPrivatePath = $this->writeTemp($issuerPrivate);

        $details = openssl_pkey_get_details($key);
        $publicPem = $details['key'];

        $this->trustedKeyPath = $this->writeTemp(json_encode([
            'keys' => [[
                'key_id'     => 'k-test',
                'pem'        => $publicPem,
                'valid_from' => now()->subDay()->toIso8601String(),
                'valid_to'   => null,
            ]],
        ], JSON_PRETTY_PRINT));

        config([
            'license.trusted_keys_path'      => $this->trustedKeyPath,
            'license.issuer_private_key_path' => $this->issuerPrivatePath,
            'license.issuer_key_id'           => 'k-test',
            'license.require_signed_grant'    => true,
        ]);
    }

    protected function tearDown(): void
    {
        foreach ([$this->trustedKeyPath, $this->issuerPrivatePath] as $f) {
            if ($f !== '' && File::exists($f)) {
                @unlink($f);
            }
        }
        parent::tearDown();
    }

    private function writeTemp(string $content): string
    {
        $path = tempnam(sys_get_temp_dir(), 'lic');
        file_put_contents($path, $content);

        return $path;
    }

    /** Buat grant bertanda tangan yang sah. */
    private function makeGrant(int $merchantId, ?string $notAfter): string
    {
        /** @var LicenseSigner $signer */
        $signer = app(LicenseSigner::class);
        // ⭐ verify() mewajibkan: v, merchant_id, period, starts_at, not_after
        $payload = [
            'v'           => 1,
            'merchant_id' => $merchantId,
            'period'      => now()->format('Y-m'),
            'starts_at'   => now()->startOfDay()->toIso8601String(),
            'not_after'   => $notAfter,
            'issued_at'   => now()->toIso8601String(),
            'code_id'     => 'c-test-0001',
        ];

        return $signer->sign($payload, 'k-test');
    }

    public function test_menampilkan_status_aktif_dari_grant_valid(): void
    {
        $merchantId = (int) License::query()->value('merchant_id');
        $notAfter = now()->addDays(30)->toIso8601String();

        License::query()->update([
            'status'      => 'expired',
            'not_after'   => now()->subDay(),
            'grant_code'  => $this->makeGrant($merchantId, $notAfter),
            'grant_key_id' => 'k-test',
        ]);

        $this->artisan('license:status')
            ->expectsOutputToContain('active')
            ->expectsOutputToContain('berlaku')
            ->assertExitCode(0);
    }

    public function test_grant_kedaluwarsa_dilaporkan_expired_dan_tidak_boleh_tulis(): void
    {
        $merchantId = (int) License::query()->value('merchant_id');

        License::query()->update([
            'status'      => 'active',
            'not_after'   => now()->addDays(30),
            'grant_code'  => $this->makeGrant($merchantId, now()->subDay()->toIso8601String()),
            'grant_key_id' => 'k-test',
        ]);

        $this->artisan('license:status')
            ->expectsOutputToContain('expired')
            ->expectsOutputToContain('tidak')
            ->assertExitCode(0);
    }

    public function test_tanpa_lisensi_memberi_pesan_jelas(): void
    {
        License::query()->delete();

        $this->artisan('license:status')
            ->expectsOutputToContain('tidak ada lisensi')
            ->assertExitCode(1);
    }
}
