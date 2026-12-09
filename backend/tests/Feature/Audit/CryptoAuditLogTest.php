<?php

namespace Tests\Feature\Audit;

use App\Models\Card;
use App\Models\Merchant;
use App\Services\Audit\CryptoAuditLogger;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Config;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F6.8 — Jejak audit kriptografi.
 *
 * `audit_logs` sudah ada di skema tapi **tidak pernah ditulis** → tidak ada
 * jejak siapa/kapan memakai kunci. Test ini mengunci:
 *  1. key ceremony menulis jejak;
 *  2. jejak **tidak pernah** memuat materi kunci;
 *  3. metadata di luar daftar putih dibuang;
 *  4. tenant tak diketahui → baris dilewati (kolom NOT NULL, tidak asal-asalan);
 *  5. kegagalan audit tidak menjatuhkan operasi bisnis.
 */
class CryptoAuditLogTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function merchantId(): int
    {
        return (int) DB::table('merchants')->orderBy('id')->value('id');
    }

    public function test_logger_menulis_jejak(): void
    {
        $ok = (new CryptoAuditLogger())->log(
            CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED,
            ['state' => 'SUCCESS', 'sn' => 'TN03201E40006', 'key_version' => 1],
            merchantId: $this->merchantId(),
            actorType: 'device',
        );

        $this->assertTrue($ok);

        $row = DB::table('audit_logs')->where('action', CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED)->first();

        $this->assertNotNull($row);
        $this->assertSame('device', $row->actor_type);
        $this->assertSame('crypto', $row->entity_type);
        $this->assertSame('SUCCESS', json_decode((string) $row->after_data, true)['state'] ?? null);
    }

    public function test_tenant_tidak_diketahui_baris_dilewati(): void
    {
        $ok = (new CryptoAuditLogger())->log(
            CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED,
            ['state' => 'SUCCESS'],
            merchantId: null,
        );

        $this->assertFalse($ok, 'Tanpa tenant, baris harus dilewati (kolom NOT NULL).');
        $this->assertSame(0, DB::table('audit_logs')->count());
    }

    public function test_metadata_di_luar_daftar_putih_dibuang(): void
    {
        (new CryptoAuditLogger())->log(
            CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED,
            [
                'state'        => 'SUCCESS',
                'device_key'   => 'RAHASIA-RAW-KEY',
                'ciphertext'   => 'DEADBEEF',
                'password'     => 'rahasia',
                'key_version'  => 2,
            ],
            merchantId: $this->merchantId(),
        );

        $row = DB::table('audit_logs')->latest('id')->first();
        $decoded = json_decode((string) $row->after_data, true);
        $encoded = json_encode($decoded);

        $this->assertSame('SUCCESS', json_decode((string) $row->after_data, true)['state'] ?? null);
        $this->assertSame(2, $decoded['key_version'] ?? null);
        $this->assertStringNotContainsString('RAHASIA-RAW-KEY', $encoded);
        $this->assertStringNotContainsString('DEADBEEF', $encoded);
        $this->assertStringNotContainsString('rahasia', $encoded);
        $this->assertArrayNotHasKey('device_key', $decoded);
    }

    public function test_kegagalan_audit_tidak_menggagalkan_operasi(): void
    {
        // Paksa DB gagal saat insert (FK merchant tidak ada) → logger harus
        // swallow error, TIDAK melempar exception ke pemanggil.
        $ok = (new CryptoAuditLogger())->log(
            CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED,
            ['state' => 'SUCCESS'],
            merchantId: 999999,
        );

        $this->assertFalse($ok, 'Kegagalan audit tidak boleh melempar exception.');
    }

    public function test_key_ceremony_gate_menulis_jejak(): void
    {
        $token = (string) env('SEED_DEVICE_TOKEN');

        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => $token,
            'sn'              => 'TN03201E40006',
            'enable_mdd_card' => 1,
        ])->assertOk();

        $row = DB::table('audit_logs')
            ->where('action', CryptoAuditLogger::ACTION_KEY_CEREMONY_ISSUED)
            ->latest('id')
            ->first();

        $this->assertNotNull($row, 'Key ceremony harus menulis jejak audit.');
        $this->assertSame('device', $row->actor_type);
        $this->assertSame('SUCCESS', json_decode((string) $row->after_data, true)['state'] ?? null);

        // ⭐ Jejak TIDAK boleh memuat materi kunci.
        $decoded = json_decode((string) $row->after_data, true);
        $encoded = json_encode($decoded);
        $response = $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token'     => $token,
            'sn'              => 'TN03201E40006',
        ])->json();

        $debugResponse = (string) ($response['data']['debug_response'] ?? '');
        $this->assertNotSame('', $debugResponse);
        $this->assertStringNotContainsString($debugResponse, $encoded, 'debug_response tidak boleh masuk jejak audit.');
    }

    /**
     * ⭐ Token device yang SALAH → jejak audit penolakan (kejadian keamanan).
     */
    public function test_token_salah_menulis_audit_penolakan(): void
    {
        $this->postJson('/dolan/v1/key-ceremony', [
            'debug_token' => 'token-salah-total',
            'sn'          => 'TN03201E40006',
        ])->assertUnauthorized();

        $row = DB::table('audit_logs')
            ->where('action', CryptoAuditLogger::ACTION_KEY_CEREMONY_FAILED)
            ->latest('id')
            ->first();

        $this->assertNotNull($row, 'Penolakan token harus tercatat.');
        $decoded = json_decode((string) $row->after_data, true);
        $this->assertSame('REJECTED', $decoded['state'] ?? null);
        $this->assertSame('invalid_device_token', $decoded['reason'] ?? null);
        $this->assertSame('device_auth', $decoded['source'] ?? null);
    }

    /**
     * ⭐ Mutasi kartu → jejak audit operasi kartu.
     *
     * Semua jalur mutasi (topup/deduct/refund/redeem/void/postPerso) funnel
     * lewat `LibraryCardService::afterMutation()` → 1 titik audit.
     */
    public function test_mutasi_kartu_menulis_audit(): void
    {
        Config::set('services.internal.token', 'token-internal-test');

        $merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        Card::create([
            'merchant_id'    => $merchant->id,
            'card_uid'       => 'AUDIT-CARD-0001',
            'card_number'    => '6281000000009999',
            'reg_db'         => 'REGDB1',
            'bank_type'      => 1,
            'card_type'      => 1,
            'deposit_amount' => 0,
            'status'         => 'active',
            'is_block'       => false,
            'balance_cached' => 0,
        ]);

        $this->withHeader('X-Internal-Token', 'token-internal-test')
            ->postJson('/internal/library/v1/topup-balance', [
                'card_uid' => 'AUDIT-CARD-0001',
                'amount'   => 25000,
            ])
            ->assertOk();

        $row = DB::table('audit_logs')
            ->where('action', CryptoAuditLogger::ACTION_CARD_OPERATION)
            ->latest('id')
            ->first();

        $this->assertNotNull($row, 'Mutasi kartu harus menulis jejak audit.');
        $decoded = json_decode((string) $row->after_data, true);
        $this->assertSame('library', $decoded['source'] ?? null);
        $this->assertSame('SUCCESS', $decoded['state'] ?? null);

        // ⭐ Jejak tidak boleh memuat nomor kartu.
        $encoded = json_encode($decoded);
        $this->assertStringNotContainsString('6281000000009999', $encoded);
    }
}
