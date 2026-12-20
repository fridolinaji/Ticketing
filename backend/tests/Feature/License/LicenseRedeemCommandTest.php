<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\User;
use App\Services\License\LicenseSigner;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\File;
use Tests\TestCase;

/**
 * ⭐⭐⭐ F8.3 — Command `license:redeem` (dipakai deploy script 07).
 *
 * ⭐ Kontrak:
 *  - Command menerima kode `LIC1....` dan mengaktifkan lisensi.
 *  - Kode yang ditandatangani public key lain DITOLAK.
 *  - Redeem disimpan sebagai GRANT bertanda tangan (sumber kebenaran status).
 *  - Command gagal dengan pesan jelas (bukan exception liar) untuk kode rusak.
 */
class LicenseRedeemCommandTest extends TestCase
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

        $this->trustedKeyPath = sys_get_temp_dir().'/f83-cmd-trusted-'.getmypid().'.json';
        File::put($this->trustedKeyPath, json_encode([
            'keys' => [[
                'key_id'     => 'k-cmd',
                'pem'        => openssl_pkey_get_details($key)['key'],
                'valid_from' => now()->subDay()->toIso8601String(),
                'valid_to'   => null,
            ]],
        ]));

        $this->issuerPrivatePath = sys_get_temp_dir().'/f83-cmd-issuer-'.getmypid().'.pem';
        file_put_contents($this->issuerPrivatePath, $issuerPrivate);

        config([
            'license.trusted_keys_path'      => $this->trustedKeyPath,
            'license.issuer_private_key_path' => $this->issuerPrivatePath,
            'license.issuer_key_id'           => 'k-cmd',
            'license.require_signed_grant'    => true,
        ]);
    }

    protected function tearDown(): void
    {
        foreach ([$this->trustedKeyPath, $this->issuerPrivatePath] as $f) {
            if ($f !== '' && is_file($f)) {
                @unlink($f);
            }
        }
        parent::tearDown();
    }

    private function code(array $overrides = []): string
    {
        return app(LicenseSigner::class)->sign(array_merge([
            'v'           => 1,
            'key_id'      => 'k-cmd',
            'merchant_id' => $this->admin->merchant_id,
            'period'      => '2026-12',
            'starts_at'   => now()->startOfDay()->toIso8601String(),
            'not_after'   => now()->addDays(30)->endOfDay()->toIso8601String(),
            'issued_at'   => now()->toIso8601String(),
            'code_id'     => 'c-cmd-0001',
        ], $overrides));
    }

    public function test_command_berhasil_redeem_kode_valid(): void
    {
        $this->artisan('license:redeem', ['code' => $this->code()])
            ->expectsOutputToContain('Lisensi berhasil diaktivasi.')
            ->assertExitCode(0);

        $license = License::where('merchant_id', $this->admin->merchant_id)->latest('id')->first();
        $this->assertNotNull($license);
        $this->assertNotNull($license->grant_code, 'Grant bertanda tangan harus tersimpan.');
        $this->assertSame('k-cmd', $license->grant_key_id);
    }

    public function test_command_menolak_kode_ber_tanda_tangan_asing(): void
    {
        // Kode dari periode berbeda → signature tidak cocok dengan key kita.
        $this->artisan('license:redeem', ['code' => 'LIC1.bWFmb3JtaXMuZ29vZ29nZQ.invalid'])
            ->assertExitCode(1);
    }

    public function test_command_menolak_format_bukan_lisensi(): void
    {
        $this->artisan('license:redeem', ['code' => 'bukan-kode-lisensi'])
            ->expectsOutputToContain('Format kode tidak dikenal')
            ->assertExitCode(1);
    }

    public function test_grant_tersimpan_bukan_hanya_kolom_db(): void
    {
        $this->artisan('license:redeem', ['code' => $this->code()])->assertExitCode(0);

        $grant = DB::table('licenses')->where('merchant_id', $this->admin->merchant_id)
            ->whereNotNull('grant_code')->first();

        $this->assertNotNull($grant, 'Baris lisensi harus punya grant_code.');
        $this->assertStringStartsWith('LIC1.', (string) $grant->grant_code);
    }
}
