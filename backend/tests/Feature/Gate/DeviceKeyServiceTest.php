<?php

declare(strict_types=1);

namespace Tests\Feature\Gate;

use App\Models\DeviceCredential;
use App\Models\Merchant;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\TripleDes;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Uji shared key per-device untuk key ceremony.
 *
 * ⚠️ Syarat yang WAJIB terpenuhi:
 *  1. Shared key = 24 byte (panjang kunci 3DES)
 *  2. TIDAK disimpan plaintext di database
 *  3. Berbeda antar device (bukan factory key global)
 *  4. Stabil — key yang sama dibalik => key yang sama
 */
class DeviceKeyServiceTest extends TestCase
{
    /**
     * ⭐ WAJIB RefreshDatabase — tanpa ini data test ikut COMMIT ke DB test
     *   dan mencemari test lain (terbukti: `ReferenceDataSeederTest` &
     *   3 test Prepaid gagal HANYA di suite penuh).
     */
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function makeCredential(string $code): DeviceCredential
    {
        $merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();

        return DeviceCredential::updateOrCreate(
            ['merchant_id' => $merchant->id, 'terminal_code' => $code],
            ['token_hash' => hash('sha256', $code)],
        );
    }

    public function test_provisioned_key_is_24_bytes(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-01');

        $key = $service->keyFor($credential);

        $this->assertSame(24, strlen($key));
    }

    public function test_key_is_stable_across_calls(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-02');

        $a = $service->keyFor($credential);
        $b = $service->keyFor($credential->fresh());

        $this->assertSame(bin2hex($a), bin2hex($b), 'Key harus stabil antar pemanggilan');
    }

    public function test_key_is_not_stored_in_plaintext(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-03');

        $key = $service->keyFor($credential);
        $stored = $credential->fresh()->device_key_ciphertext;

        $this->assertNotNull($stored);
        $this->assertNotSame(strtoupper(bin2hex($key)), strtoupper($stored));
        // ⭐ byte mentah juga tidak boleh bocor
        $this->assertStringNotContainsString($key, $stored);
    }

    public function test_each_device_gets_a_different_key(): void
    {
        $service = app(DeviceKeyService::class);

        $a = $service->keyFor($this->makeCredential('GATE-KEY-04'));
        $b = $service->keyFor($this->makeCredential('GATE-KEY-05'));

        $this->assertNotSame(bin2hex($a), bin2hex($b), 'Tiap device punya key sendiri');
    }

    public function test_import_export_round_trip(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-06');

        $hex = $service->exportHex($credential);
        $this->assertSame(48, strlen($hex));

        $target = $this->makeCredential('GATE-KEY-07');
        $service->importHex($target, strtolower($hex));

        $this->assertSame($hex, $service->exportHex($target));
    }

    public function test_import_rejects_wrong_length(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-08');

        $this->expectException(\InvalidArgumentException::class);
        $service->importHex($credential, 'AABB');
    }

    public function test_stored_ciphertext_decrypts_with_master_key(): void
    {
        $service = app(DeviceKeyService::class);
        $credential = $this->makeCredential('GATE-KEY-09');

        $key = $service->keyFor($credential);
        $stored = $credential->fresh()->device_key_ciphertext;

        // ⭐ simulating server: dekripsi at-rest dengan master key
        $master = app(\App\Services\Gate\KeyMaterial::class)->key();
        $des = new TripleDes($master);
        $iv = \App\Services\Gate\DebugCertificate::deriveIv($master);

        $plain = $des->cbcDecrypt(hex2bin($stored), $iv);

        $this->assertSame(bin2hex($key), bin2hex($plain));
    }
}
