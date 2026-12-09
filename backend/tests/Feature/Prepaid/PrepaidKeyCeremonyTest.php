<?php

namespace Tests\Feature\Prepaid;

use App\Services\Audit\CryptoAuditLogger;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ Key ceremony loket (prepaid) — F6.6/F6.8.
 *
 * ⭐ REGRESSION: sebelum F6.8, `PrepaidController::keyCeremony()` memanggil
 * `DebugCertificate::generate()` **tanpa argumen**, padahal metodenya butuh
 * shared key device → `ArgumentCountError` → endpoint `/api/v1/key-ceremony`
 * **fatal 500** dan tidak pernah ada testnya (bug tidak terdeteksi).
 *
 * Perilaku yang dikunci di sini:
 *  1. Endpoint memakai shared key device-nya sendiri (sama seperti gate).
 *  2. Tanpa kredensial device → ditolak (401), bukan data palsu.
 *  3. `debugToken` (camelCase, kontrak APK loket) diterima.
 *  4. Jejak audit kriptografi ditulis (F6.8).
 */
class PrepaidKeyCeremonyTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function token(): string
    {
        return (string) env('SEED_DEVICE_TOKEN');
    }

    public function test_key_ceremony_berhasil_dengan_token_device(): void
    {
        $response = $this->postJson('/api/v1/key-ceremony', [
            'debugToken' => $this->token(),
            'imei'       => '000000000000000',
        ]);

        $response->assertOk();

        $data = $response->json('data.keyCeremonyData');

        $this->assertSame('SUCCESS', $data['state']);
        $this->assertNotSame('', $data['debugResponse'], 'Sertifikat kunci harus terbit.');
    }

    public function test_tanpa_token_ditolak(): void
    {
        $this->postJson('/api/v1/key-ceremony', ['imei' => '000000000000000'])
            ->assertUnauthorized();
    }

    public function test_token_salah_ditolak(): void
    {
        $this->postJson('/api/v1/key-ceremony', [
            'debugToken' => 'token-ngawur',
            'imei'       => '000000000000000',
        ])->assertUnauthorized();
    }

    public function test_shared_key_tidak_bocor_ke_respons(): void
    {
        $response = $this->postJson('/api/v1/key-ceremony', [
            'debugToken' => $this->token(),
        ])->assertOk();

        $body = json_encode($response->json());

        // Shared key device (24 byte) tidak boleh muncul di plaintext di respons.
        $credential = DB::table('device_credentials')->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->first();
        $this->assertNotNull($credential);
        $this->assertNotNull($credential->device_key_ciphertext);
        $this->assertStringNotContainsString((string) $credential->device_key_ciphertext, $body);
    }

    public function test_jejak_audit_kriptografi_ditulis(): void
    {
        $this->postJson('/api/v1/key-ceremony', [
            'debugToken' => $this->token(),
        ])->assertOk();

        $row = DB::table('audit_logs')
            ->where('action', CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED)
            ->latest('id')
            ->first();

        $this->assertNotNull($row, 'Key ceremony loket harus menulis jejak audit.');
        $decoded = json_decode((string) $row->after_data, true);
        $this->assertSame('prepaid', $decoded['source'] ?? null);
        $this->assertSame('SUCCESS', $decoded['state'] ?? null);
    }
}
