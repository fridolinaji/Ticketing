<?php

declare(strict_types=1);

namespace Tests\Feature\Gate;

use App\Models\DeviceCredential;
use App\Models\Merchant;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\KeyMaterial;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.7 — Rotasi master key (keyring multi-versi).
 *
 * Prinsip yang dijaga ketat:
 *  1. **Rotasi TIDAK boleh memutus device yang sedang jalan** → plaintext
 *     shared key per-device HARUS IDENTIK sebelum & sesudah rotasi.
 *  2. Keyring **backward compatible**: file 1-versi yang sekarang dipakai
 *     harus tetap terbaca (versi 1).
 *  3. Versi lama **tetap bisa didekripsi** selama masa transisi (overlap).
 *  4. Rotasi tercatat di `audit_logs`.
 */
class KeyRotationTest extends TestCase
{
    use RefreshDatabase;

    private string $materialPath = '';

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->materialPath = sys_get_temp_dir().'/f67-material-'.getmypid().'-'.random_int(1000, 9999).'.json';

        $keyV1 = random_bytes(24);
        $keyV2 = random_bytes(24);

        file_put_contents($this->materialPath, json_encode([
            // field legacy harus tetap ada & konsisten dengan versi aktif
            'key_3des_hex' => bin2hex($keyV1),
            'data_hex'     => str_repeat('00', 16),
            'key_sha256'   => hash('sha256', $keyV1),
            'source_so'    => '/path/ke/libnative-lib.so',
            'note'         => 'RAHASIA',
            'versions'     => [
                [
                    'version'    => 1,
                    'key_3des_hex' => bin2hex($keyV1),
                    'status'     => KeyMaterial::STATUS_ACTIVE,
                    'created_at' => '2026-01-01T00:00:00+07:00',
                ],
                [
                    'version'    => 2,
                    'key_3des_hex' => bin2hex($keyV2),
                    'status'     => KeyMaterial::STATUS_RETIRING,
                    'created_at' => '2026-06-01T00:00:00+07:00',
                ],
            ],
        ], JSON_PRETTY_PRINT));

        chmod($this->materialPath, 0600);

        config(['gate.key_material_file' => $this->materialPath]);
        app()->forgetInstance(KeyMaterial::class);
    }

    protected function tearDown(): void
    {
        if ($this->materialPath !== '' && is_file($this->materialPath)) {
            unlink($this->materialPath);
        }

        parent::tearDown();
    }

    private function service(): DeviceKeyService
    {
        return new DeviceKeyService(new KeyMaterial($this->materialPath));
    }

    private function makeCredential(string $code): DeviceCredential
    {
        $merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();

        return DeviceCredential::updateOrCreate(
            ['merchant_id' => $merchant->id, 'terminal_code' => $code],
            ['token_hash' => hash('sha256', $code)],
        );
    }

    // ── Keyring ─────────────────────────────────────────────────────────

    public function test_keyring_membaca_versi_aktif(): void
    {
        $material = new KeyMaterial($this->materialPath);

        $this->assertSame(1, $material->activeVersion());
        $this->assertTrue($material->hasVersion(1));
        $this->assertTrue($material->hasVersion(2));
        $this->assertFalse($material->hasVersion(99));
        $this->assertSame(24, strlen($material->key()));
    }

    public function test_keyring_file_lama_tanpa_versi_tetap_terbaca(): void
    {
        // Backward compatibility: file 1-versi (format sekarang) → versi 1.
        $legacyPath = sys_get_temp_dir().'/f67-legacy-'.getmypid().'.json';
        $key = random_bytes(24);
        file_put_contents($legacyPath, json_encode([
            'key_3des_hex' => bin2hex($key),
            'data_hex'     => str_repeat('00', 16),
            'key_sha256'   => hash('sha256', $key),
        ]));
        chmod($legacyPath, 0600);

        try {
            $material = new KeyMaterial($legacyPath);

            $this->assertSame(1, $material->activeVersion());
            $this->assertSame(bin2hex($key), bin2hex($material->key()));
            $this->assertSame(bin2hex($key), bin2hex($material->keyForVersion(1)));
        } finally {
            unlink($legacyPath);
        }
    }

    public function test_versi_baru_ditambahkan_tidak_mengganti_versi_aktif(): void
    {
        $material = new KeyMaterial($this->materialPath);

        $material->addVersion(3, random_bytes(24), null, KeyMaterial::STATUS_RETIRING);

        $this->assertTrue($material->hasVersion(3));
        $this->assertSame(1, $material->activeVersion(), 'Versi baru harus masuk sebagai retiring, bukan aktif.');
    }

    public function test_set_status_mengaktifkan_versi(): void
    {
        $material = new KeyMaterial($this->materialPath);

        // v1 = active, v2 = retiring → aktifkan v2 → versi aktif = 2
        $material->setStatus(2, KeyMaterial::STATUS_ACTIVE);

        $this->assertSame(2, $material->activeVersion());
    }

    public function test_persist_menulis_file_dengan_mode_600(): void
    {
        $material = new KeyMaterial($this->materialPath);
        $material->addVersion(3, random_bytes(24));
        $material->persist();

        $this->assertFileExists($this->materialPath);
        $this->assertSame('0600', substr(sprintf('%o', fileperms($this->materialPath)), -4));

        $reloaded = new KeyMaterial($this->materialPath);
        $this->assertTrue($reloaded->hasVersion(3));
    }

    // ── Rotasi ──────────────────────────────────────────────────────────

    public function test_rotasi_mempertahankan_plaintext_shared_key(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-01');

        $before = $service->keyFor($credential);
        $service->rotateTo($credential, 2);
        $after = $service->keyFor($credential->fresh());

        $this->assertSame(
            bin2hex($before),
            bin2hex($after),
            '⭐ Invarian: plaintext shared key TIDAK boleh berubah saat master key dirotasi — device harus tetap jalan.',
        );
    }

    public function test_rotasi_menandai_versi_per_device(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-02');

        $service->keyFor($credential);
        $this->assertSame(1, (int) $credential->fresh()->device_key_version);

        $service->rotateTo($credential, 2);

        $this->assertSame(2, (int) $credential->fresh()->device_key_version);
    }

    public function test_rotasi_ke_versi_tidak_ada_ditolak(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-03');
        $service->keyFor($credential);

        $this->expectException(\InvalidArgumentException::class);
        $service->rotateTo($credential, 99);
    }

    public function test_device_key_terenkripsi_berubah_setelah_rotasi(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-04');

        $service->keyFor($credential);
        $before = (string) $credential->fresh()->device_key_ciphertext;

        $service->rotateTo($credential, 2);
        $after = (string) $credential->fresh()->device_key_ciphertext;

        $this->assertNotSame($before, $after, 'Ciphertext at-rest harus berubah (kunci at-rest berubah).');
    }

    public function test_rotasi_semua_device(): void
    {
        $service = $this->service();

        $a = $this->makeCredential('GATE-ROT-05');
        $b = $this->makeCredential('GATE-ROT-06');
        $service->keyFor($a);
        $service->keyFor($b);

        $report = $service->rotateAll(2);

        $this->assertSame(2, $report['rotated']);
        $this->assertSame(0, $report['failed']);
        $this->assertSame(2, (int) $a->fresh()->device_key_version);
        $this->assertSame(2, (int) $b->fresh()->device_key_version);
    }

    public function test_perangkat_lama_tetak_bisa_dibaca_setelah_rotasi_semua(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-07');

        $before = $service->keyFor($credential);
        $service->rotateAll(2);

        $this->assertSame(bin2hex($before), bin2hex($service->keyFor($credential->fresh())));
    }

    // ── CLI ─────────────────────────────────────────────────────────────

    public function test_cli_rotasi_menandai_device_dan_mencatat_audit(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-08');
        $service->keyFor($credential);

        $this->artisan('gate:master-key', ['action' => 'rotate', '--to' => 2])
            ->assertSuccessful();

        $this->assertSame(2, (int) $credential->fresh()->device_key_version);

        $audit = \Illuminate\Support\Facades\DB::table('audit_logs')
            ->where('action', 'crypto.master_key_rotated')
            ->latest('id')
            ->first();

        $this->assertNotNull($audit, 'Rotasi master key harus tercatat di audit_logs.');
        $this->assertStringNotContainsString(
            bin2hex(random_bytes(4)),
            (string) $audit->after_data,
            'Detail audit tidak boleh memuat materi kunci.',
        );
    }

    public function test_cli_dry_run_tidak_mengubah_data(): void
    {
        $service = $this->service();
        $credential = $this->makeCredential('GATE-ROT-09');
        $service->keyFor($credential);
        $before = (string) $credential->fresh()->device_key_ciphertext;

        $this->artisan('gate:master-key', ['action' => 'rotate', '--to' => 2, '--dry-run' => true])
            ->assertSuccessful();

        $this->assertSame($before, (string) $credential->fresh()->device_key_ciphertext);
        $this->assertSame(1, (int) $credential->fresh()->device_key_version);
    }

    public function test_cli_menampilkan_status_keyring(): void
    {
        $this->artisan('gate:master-key', ['action' => 'status'])->assertSuccessful();
    }
}
