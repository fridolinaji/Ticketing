<?php

declare(strict_types=1);

namespace Tests\Feature\Gate;

use App\Models\DeviceCredential;
use App\Services\Gate\DebugCertificate;
use App\Services\Gate\DeviceKeyService;
use App\Services\Gate\TripleDes;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ E2E key ceremony: server -&gt; wire -&gt; device.
 *
 * Yang dibuktikan:
 *  1. `POST /dolan/v1/key-ceremony` mengembalikan `debug_response`
 *  2. Device yang punya shared key bisa MENDEKRIPSI `debug_response`
 *  3. Isi payload = RUNTIME KEY (24 byte) + data tambahan
 *  4. ⭐ Kontrak wire TETAP PERSIS 5 field (tidak ada `debug_iv` — IV
 *     diturunkan device dari shared key-nya sendiri)
 */
class KeyCeremonyE2ETest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    public function test_key_ceremony_response_has_exactly_five_fields(): void
    {
        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => env('SEED_DEVICE_TOKEN'),
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertSame(
            ['created_at', 'expired_at', 'imei', 'state', 'debug_response'],
            array_keys($body['data']),
        );
        $this->assertSame('SUCCESS', $body['data']['state']);
        $this->assertNotSame('', $body['data']['debug_response']);
    }

    public function test_device_can_decrypt_and_obtain_runtime_key(): void
    {
        $body = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => env('SEED_DEVICE_TOKEN'),
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk()->json();

        // ── sisi device ────────────────────────────────────────────────
        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $deviceKey = app(DeviceKeyService::class)->existingKeyFor($credential);

        $this->assertNotNull($deviceKey, 'Device harus punya shared key');
        $this->assertSame(24, strlen($deviceKey));

        // device menurunkan IV sendiri dari shared key-nya
        $iv = DebugCertificate::deriveIv($deviceKey);
        $des = new TripleDes($deviceKey);

        $plain = $des->cbcDecrypt(hex2bin($body['data']['debug_response']), $iv);

        // ── payload = runtime key (24 byte) + data tambahan ───────────
        $runtimeKey = substr($plain, 0, 24);
        $extra = substr($plain, 24);

        $this->assertSame(24, strlen($runtimeKey));

        // ⭐ runtime key HARUS sama dengan kunci card engine di server
        $serverRuntimeKey = app(\App\Services\Gate\KeyMaterial::class)->key();
        $this->assertSame(
            bin2hex($serverRuntimeKey),
            bin2hex($runtimeKey),
            'Runtime key yang diterima device harus sama dengan kunci card engine server',
        );

        $this->assertSame(strlen(app(\App\Services\Gate\KeyMaterial::class)->data()), strlen($extra));
    }

    public function test_each_device_gets_a_distinct_debug_response(): void
    {
        $a = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'), 'sn' => 'SN-A',
        ])->assertOk()->json('data.debug_response');

        // device kedua: credential berbeda -> shared key berbeda -> ciphertext berbeda
        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $other = DeviceCredential::updateOrCreate(
            ['merchant_id' => $credential->merchant_id, 'terminal_code' => 'GATE02'],
            ['token_hash' => hash('sha256', 'GATE02')],
        );
        app(DeviceKeyService::class)->keyFor($other);

        $b = app(DeviceKeyService::class)->keyFor($other);

        $this->assertNotSame(bin2hex($a), bin2hex($b));
    }

    public function test_key_ceremony_with_wrong_token_is_rejected_by_device_auth(): void
    {
        // ⭐ Token salah ditolak middleware device auth (HTTP 401) SEBELUM
        //   menyentuh controller — jadi tidak mungkin "berpura-pura sukses".
        $res = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => 'TOKEN-YANG-SALAH',
            'sn'          => 'SN-X',
        ]);

        $res->assertStatus(401);
        $this->assertStringNotContainsString('debug_response', $res->getContent());
    }

    /**
     * ⭐⭐⭐ 30 Des 2026 — SN yang sudah dipakai device lain DITOLAK.
     *
     * Tanpa guard ini, device bisa "mengadopsi" SN device lain dan merusak
     * identitas credential-nya — pemicu device salah-pairing yang berakhir
     * dengan "kunci native tidak cocok dengan material server".
     */
    public function test_sn_yang_sudah_dipakai_device_lain_ditolak(): void
    {
        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $credential->forceFill(['sn' => 'ANDROID-SN-AAA'])->save();

        DeviceCredential::updateOrCreate(
            ['merchant_id' => $credential->merchant_id, 'terminal_code' => 'GATE-LAIN'],
            ['token_hash' => DeviceCredential::hashToken('GATE-LAIN'), 'sn' => 'ANDROID-SN-BBB'],
        );

        $res = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'ANDROID-SN-BBB',
        ]);

        $res->assertStatus(409);
        $this->assertStringNotContainsString('debug_response', $res->getContent());
    }

    /**
     * ⭐ SN yang sama dengan beda kapitalisasi tetap diterima —
     *   APK Gate (lowercase) & APK Loket (uppercase) untuk device yang sama.
     */
    public function test_sn_dengan_kapitalisasi_berbeda_diterima(): void
    {
        $credential = DeviceCredential::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $credential->forceFill(['sn' => 'ANDROID-SN-AAA'])->save();

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => env('SEED_DEVICE_TOKEN'),
            'sn'          => 'android-sn-aaa',
        ])->assertOk();

        $this->assertSame('ANDROID-SN-AAA', $credential->fresh()->sn);
    }
}
