<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\User;
use App\Services\License\LicenseSigner;
use App\Services\License\LicenseStatus;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\File;
use Tests\TestCase;

/**
 * ⭐⭐⭐ F8.3 — KEAMANAN LISENSI: server lokal milik klien.
 *
 * ⭐ Premis (keputusan Aji 20 Des 2026): sistem final akan dideploy ke
 *   **local server klien** — mesin yang dikuasai klien. Kalau sumber kebenaran
 *   status lisensi ada di DB (bisa diedit klien) dan public key ada di DB
 *   (bisa diganti klien), maka seluruh proteksi pembayaran bisa dilewati.
 *
 * ⭐ Kontrak yang diuji kelas ini:
 *   1. `not_after` di DB **TIDAK** menentukan status — yang menentukan adalah
 *      payload bertanda tangan. `UPDATE licenses SET not_after = NULL` tidak
 *      boleh mengubah kesimpulan sistem.
 *   2. `status='perpetual'` di DB **TIDAK** boleh meng perpetually-kan lisensi.
 *      Perpetual hanya sah bila berasal dari payload bertanda tangan.
 *   3. Public key dari DB **TIDAK** dipercaya kalau key_id-nya tidak ada di
 *      file trusted key (root-owned). Klien tidak bisa replace public key.
 *   4. Tanpa lisensi yang valid → **write diblokir** di production; read boleh.
 *   5. Panel lisensi tetap bisa dibuka saat lisensi kosong/expired, supaya
 *      operator bisa redeem kode.
 *
 * ⭐ Semua test di sini memakai `require_signed_grant = true` — flag yang
 *   di production selalu menyala dan TIDAK bisa dimatikan lewat .env.
 */
class LicenseGrantIntegrityTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    /** @var string */
    private string $trustedKeyPath;

    /** @var string */
    private string $attackerPrivatePem;

    /** @var string */
    private string $issuerPrivatePath;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);
        $this->admin = User::where('username', 'admin')->firstOrFail();

        // ⭐ Trusted key store FILE (root-owned, di luar DB).
        $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        $issuerPrivate = '';
        openssl_pkey_export($key, $issuerPrivate);
        $issuerDetails = openssl_pkey_get_details($key);

        // ⭐ Private key penerbit — dipakai `sign()` untuk membuat kode sah.
        $this->issuerPrivatePath = sys_get_temp_dir().'/f83-issuer-'.getmypid().'.pem';
        file_put_contents($this->issuerPrivatePath, $issuerPrivate);

        // ⭐ Private key milik PENYERANG (klien) — untuk simulasi serangan.
        $attacker = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        $this->attackerPrivatePem = '';
        openssl_pkey_export($attacker, $this->attackerPrivatePem);
        $attackerPublic = openssl_pkey_get_details($attacker)['key'];

        $this->trustedKeyPath = sys_get_temp_dir().'/f83-trusted-'.getmypid().'.json';
        File::put($this->trustedKeyPath, json_encode([
            'keys' => [[
                'key_id'     => 'k-issuer',
                'pem'        => $issuerDetails['key'],
                'valid_from' => now()->subDay()->toIso8601String(),
                'valid_to'   => null,
            ]],
        ]));

        // ⭐ Baris DB dengan public key PENYERANG (simulasi klien ganti key).
        DB::table('license_trusted_keys')->updateOrInsert(
            ['key_id' => 'k-issuer'],
            ['pem' => $attackerPublic, 'valid_from' => now()->subDay(), 'valid_to' => null, 'created_at' => now()],
        );

        config([
            'license.trusted_keys_path'      => $this->trustedKeyPath,
            'license.issuer_private_key_path' => $this->issuerPrivatePath,
            'license.issuer_key_id'           => 'k-issuer',
            'license.require_signed_grant'    => true,
        ]);
    }

    protected function tearDown(): void
    {
        if ($this->trustedKeyPath !== '' && is_file($this->trustedKeyPath)) {
            @unlink($this->trustedKeyPath);
        }
        if ($this->issuerPrivatePath !== '' && is_file($this->issuerPrivatePath)) {
            @unlink($this->issuerPrivatePath);
        }
        parent::tearDown();
    }

    // ── Helper ──────────────────────────────────────────────────────────────

    /** Kode aktivasi bertanda tangan penerbit yang sah. */
    private function validCode(array $overrides = []): string
    {
        return app(LicenseSigner::class)->sign(array_merge([
            'v'           => 1,
            'key_id'      => 'k-issuer',
            'merchant_id' => $this->admin->merchant_id,
            'period'      => '2026-12',
            'starts_at'   => now()->startOfDay()->toIso8601String(),
            'not_after'   => now()->addDays(30)->endOfDay()->toIso8601String(),
            'issued_at'   => now()->toIso8601String(),
            'code_id'     => 'c-test-0001',
        ], $overrides));
    }

    /** Kode aktivasi bertanda tangan PENYERANG (public key klien). */
    private function attackerCode(array $overrides = []): string
    {
        $payload = json_encode(array_merge([
            'v'           => 1,
            'key_id'      => 'k-attacker',
            'merchant_id' => $this->admin->merchant_id,
            'period'      => '2026-12',
            'starts_at'   => now()->startOfDay()->toIso8601String(),
            'not_after'   => null,
            'issued_at'   => now()->toIso8601String(),
            'code_id'     => 'c-attacker-0001',
        ], $overrides), JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);

        $signature = '';
        openssl_sign($payload, $signature, $this->attackerPrivatePem, 'sha256');

        return 'LIC1.'.rtrim(strtr(base64_encode($payload), '+/', '-_'), '=').'.'
            .rtrim(strtr(base64_encode($signature), '+/', '-_'), '=');
    }

    private function licenseRow(): License
    {
        return License::where('merchant_id', $this->admin->merchant_id)->latest('id')->firstOrFail();
    }

    /** Set lisensi + grant bertanda tangan yang sah (via redeem internal). */
    private function redeemValidCode(array $overrides = []): void
    {
        $code = $this->validCode($overrides);
        app(\App\Services\License\ManualCodeProvider::class)->redeem(
            code: $code,
            merchantId: $this->admin->merchant_id,
        );
    }

    // ── 1. Public key dari DB tidak dipercaya ───────────────────────────────

    public function test_kode_ber_tanda_tangan_penyerang_ditolak(): void
    {
        // Klien menaruh public key sendiri di DB lalu menandatangani lisensi.
        $this->expectException(\App\Services\License\InvalidActivationCodeException::class);

        app(\App\Services\License\ManualCodeProvider::class)->redeem(
            code: $this->attackerCode(),
            merchantId: $this->admin->merchant_id,
        );
    }

    public function test_public_key_di_db_tidak_meng_ganti_key_penerbit(): void
    {
        // trusted key store harus mengembalikan key dari FILE, bukan dari DB.
        $keys = app(\App\Services\License\TrustedKeyStore::class)->all();

        $this->assertNotEmpty($keys, 'Trusted key store harus mengembalikan key dari file.');
        $this->assertSame('k-issuer', $keys[0]['key_id']);

        // ⭐ Public key yang tersimpan di DB adalah milik penyerang —
        //   file harus jadi sumber kebenaran.
        $dbPem = DB::table('license_trusted_keys')->where('key_id', 'k-issuer')->value('pem');
        $this->assertNotSame($dbPem, $keys[0]['pem'], 'Key harus diambil dari FILE, bukan dari DB.');
    }

    // ── 2. not_after di DB tidak menentukan status ─────────────────────────

    public function test_not_after_di_db_tidak_mengubah_kesimpulan_sistem(): void
    {
        // ⭐ Grant bertanda tangan: MASIH BERLAKU 30 hari ke depan.
        $this->redeemValidCode();

        // ⭐ Klien memalsukan DB: dibuat KEDALUWARSA (legacy ⇒ write diblokir).
        $this->licenseRow()->forceFill([
            'not_after' => now()->subDay()->toDateTimeString(),
            'status'    => LicenseStatus::Expired->value,
        ])->save();

        // ⭐ Yang menentukan = grant bertanda tangan (masih berlaku) ⇒ write BOLEH.
        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertRedirect();
        $this->assertNull(
            session('license_error'),
            'Kolom not_after di DB tidak boleh menentukan status — grant bertanda tangan yang menentukan.'
        );
    }

    public function test_perpetual_di_db_tidak_membebaskan_lisensi_kedaluwarsa(): void
    {
        // ⭐ Grant bertanda tangan: SUDAH KEDALUWARSA.
        $this->redeemValidCode([
            'starts_at' => now()->subDays(60)->startOfDay()->toIso8601String(),
            'not_after' => now()->subDays(30)->endOfDay()->toIso8601String(),
        ]);

        // ⭐ Serangan klien: set DB jadi PERPETUAL (legacy ⇒ write dibebaskan).
        $this->licenseRow()->forceFill([
            'not_after' => null,
            'status'    => LicenseStatus::Perpetual->value,
        ])->save();

        // ⭐ Grant sudah kedaluwarsa ⇒ write HARUS diblokir.
        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertStatus(302);
        $this->assertStringContainsString(
            'kedaluwarsa',
            strtolower(session('license_error') ?? ''),
            'Manipulasi DB (perpetual) tidak boleh membebaskan lisensi yang sudah kedaluwarsa.'
        );
    }

    public function test_perpetual_hanya_berlaku_jika_bersumber_dari_payload(): void
    {
        // ⭐ Grant bertanda tangan: PERPETUAL (not_after = null).
        $this->redeemValidCode(['not_after' => null]);

        // ⭐ DB bilang kedaluwarsa — hanya grant yang boleh mantuvo write bebas.
        $this->licenseRow()->forceFill([
            'not_after' => now()->subDay()->toDateTimeString(),
            'status'    => LicenseStatus::Expired->value,
        ])->save();

        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertRedirect();
        $this->assertNull(session('license_error'));
    }

    // ── 3. Lisensi kosong → write diblokir, read boleh ─────────────────────

    public function test_tanpa_lisensi_write_ditolak_di_production(): void
    {
        License::query()->delete();

        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertStatus(302);
        $this->assertStringContainsString(
            'lisensi',
            strtolower(session('license_error') ?? ''),
            'Tanpa lisensi, write harus ditolak dengan pesan lisensi.'
        );
    }

    public function test_tanpa_lisensi_read_tetap_boleh(): void
    {
        License::query()->delete();

        $this->actingAs($this->admin)->get('/dashboard')->assertOk();
    }

    public function test_panel_lisensi_tetap_bisa_diakses_tanpa_lisensi(): void
    {
        License::query()->delete();

        // ⭐ Operator harus bisa membuka panel untuk redeem kode.
        $this->actingAs($this->admin)->get('/admin/license')->assertOk();
    }

    // ── 4. Grant bertanda tangan expired tetap memblokir write ─────────────

    public function test_grant_expired_memblokir_write(): void
    {
        // Kode sah, tapi periode sudah lewat (diterbitkan 60 hari lalu).
        $this->redeemValidCode([
            'starts_at' => now()->subDays(60)->startOfDay()->toIso8601String(),
            'not_after' => now()->subDays(30)->endOfDay()->toIso8601String(),
        ]);

        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertStatus(302);
        $this->assertStringContainsString('kedaluwarsa', strtolower(session('license_error') ?? ''));
    }

    public function test_grant_berlaku_mengizinkan_write(): void
    {
        $this->redeemValidCode();

        $response = $this->actingAs($this->admin)
            ->post('/admin/settings', ['grace_period_day' => 7]);

        $response->assertRedirect();
        $this->assertNull(session('license_error'));
    }
}
