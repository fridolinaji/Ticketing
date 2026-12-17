<?php

namespace Tests\Feature\Device;

use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Audit\CryptoAuditLogger;
use App\Services\Device\DevicePairingService;
use App\Support\Gate\DolanResponse;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Provisioning Gerbang Sederhana (Opsi A) — endpoint `POST /dolan/v1/device/pairing`.
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 3.
 *
 * ⚠️ Endpoint ini TIDAK lewat `device.auth` — device belum punya token saat
 *    pairing. Justru itu sebabnya endpoint ini butuh limiter ketat.
 */
class DevicePairingApiTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    private DevicePairingService $pairing;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->pairing = app(DevicePairingService::class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Sukses
    // ═══════════════════════════════════════════════════════════════════

    public function test_pairing_sukses_mengembalikan_kredensial(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-1');
        $this->mapToGate($terminal, 201);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 201, null);

        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 201,
            'code' => $issued['code'],
            'sn' => 'SN-API-001',
        ]);

        $response->assertOk();
        $response->assertJsonPath('response.code', DolanResponse::RC_OK);
        $response->assertJsonPath('data.terminal_code', 'gate-api-pair-1');
        $response->assertJsonPath('data.sn', 'SN-API-001');
        $response->assertJsonPath('data.kode_gate', 201);
        $response->assertJsonPath('data.mid', $this->merchant->code);
        $this->assertArrayNotHasKey('merchant_id', $response->json('data'));

        $token = $response->json('data.device_token');
        $key = $response->json('data.shared_key_hex');

        $this->assertIsString($token);
        $this->assertSame(40, strlen($token));
        $this->assertMatchesRegularExpression('/^[0-9A-F]{48}$/', $key);
    }

    public function test_pairing_token_baru_lolos_device_auth(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-2');
        $this->mapToGate($terminal, 202);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 202, null);

        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 202,
            'code' => $issued['code'],
            'sn' => 'SN-API-002',
        ]);

        $token = $response->json('data.device_token');

        // ⭐ Token hasil pairing HARUS bisa dipakai endpoint ber-`device.auth`.
        $this->postJson('/dolan/v1/gate/sync', ['terminal' => 'gate-api-pair-2'], [
            'X-Device-Token' => $token,
            'X-Terminal' => 'gate-api-pair-2',
        ])->assertOk();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Penolakan
    // ═══════════════════════════════════════════════════════════════════

    public function test_pairing_kode_salah_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-3');
        $this->mapToGate($terminal, 203);

        $this->pairing->issue($terminal->id, (int) $this->merchant->id, 203, null);

        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 203,
            'code' => '000000',
            'sn' => 'SN-API-003',
        ]);

        // ⭐ Error bisnis ⇒ HTTP 200 + response.code ≠ 200 (device cuma parse
        //    body saat HTTP 200).
        $response->assertOk();
        $this->assertNotSame(DolanResponse::RC_OK, $response->json('response.code'));
        $this->assertNotEmpty($response->json('response.message'));
    }

    public function test_pairing_gagal_tidak_diaudit_ke_merchant_lain_yang_memakai_gate_code_sama(): void
    {
        $sharedGateCode = 213;

        // Tenant lain mempunyai kode gate sama. Kode salah tidak mengidentifikasi
        // terminal/tenant yang dimaksud, jadi audit tidak boleh menebak tenant.
        $otherMerchant = Merchant::create([
            'code' => 'pair-audit-other-'.uniqid(),
            'name' => 'Merchant Pair Audit Other',
            'active' => true,
        ]);
        $otherProduct = Product::create([
            'merchant_id' => $otherMerchant->id,
            'code' => 'WHA-PAIR-AUDIT-'.uniqid(),
            'name' => 'Wahana Pair Audit Other',
            'product_type' => 'wahana',
            'price' => 50000,
            'active' => true,
        ]);
        ProductSector::create([
            'merchant_id' => $otherMerchant->id,
            'product_id' => $otherProduct->id,
            'kode_gate' => $sharedGateCode,
            'sector_name' => 'Sektor Pair Audit Other',
            'quota_number' => 50,
            'active' => true,
        ]);

        $terminal = $this->gateTerminal('gate-api-pair-audit-scope');
        $this->mapToGate($terminal, $sharedGateCode);

        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => $sharedGateCode,
            'code' => '000000',
            'sn' => 'SN-PAIR-AUDIT-SCOPE',
        ])->assertOk();

        $this->assertDatabaseMissing('audit_logs', [
            'merchant_id' => $otherMerchant->id,
            'action' => CryptoAuditLogger::ACTION_PAIRING_FAILED,
        ]);
    }

    public function test_pairing_kode_kedaluwarsa_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-4');
        $this->mapToGate($terminal, 204);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 204, null);

        DevicePairingCode::where('terminal_id', $terminal->id)
            ->update(['expires_at' => now()->subMinute()]);

        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 204,
            'code' => $issued['code'],
            'sn' => 'SN-API-004',
        ]);

        $response->assertOk();
        $this->assertNotSame(DolanResponse::RC_OK, $response->json('response.code'));
    }

    public function test_pairing_kode_sudah_dipakai_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-5');
        $this->mapToGate($terminal, 205);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 205, null);

        $payload = [
            'kode_gate' => 205,
            'code' => $issued['code'],
            'sn' => 'SN-API-005',
        ];

        $this->postJson('/dolan/v1/device/pairing', $payload)->assertOk();

        $second = $this->postJson('/dolan/v1/device/pairing', $payload);

        $second->assertOk();
        $this->assertNotSame(DolanResponse::RC_OK, $second->json('response.code'));
    }

    public function test_pairing_kode_gate_tanpa_mapping_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-6');
        $this->mapToGate($terminal, 206);

        $issued = $this->pairing->issue($terminal->id, (int) $this->merchant->id, 206, null);

        // Mapping dihapus ⇒ redeem harus fail-closed.
        GateSector::where('terminal_id', $terminal->id)->delete();

        $response = $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 206,
            'code' => $issued['code'],
            'sn' => 'SN-API-006',
        ]);

        $response->assertOk();
        $this->assertNotSame(DolanResponse::RC_OK, $response->json('response.code'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Validasi payload
    // ═══════════════════════════════════════════════════════════════════

    public function test_pairing_tanpa_kode_gate_ditolak_validasi(): void
    {
        $this->postJson('/dolan/v1/device/pairing', [
            'code' => '123456',
            'sn' => 'SN-API-007',
        ])->assertStatus(422);
    }

    public function test_pairing_tanpa_code_ditolak_validasi(): void
    {
        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 207,
            'sn' => 'SN-API-008',
        ])->assertStatus(422);
    }

    public function test_pairing_tanpa_sn_ditolak_validasi(): void
    {
        $this->postJson('/dolan/v1/device/pairing', [
            'kode_gate' => 207,
            'code' => '123456',
        ])->assertStatus(422);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Rate limit
    // ═══════════════════════════════════════════════════════════════════

    public function test_pairing_dibatasi_rate_limit(): void
    {
        $terminal = $this->gateTerminal('gate-api-pair-9');
        $this->mapToGate($terminal, 209);

        // 10 percobaan gagal ⇒ limiter (5/menit) harus menolak sisanya.
        $terpakai = 0;

        for ($i = 0; $i < 10; $i++) {
            $response = $this->postJson('/dolan/v1/device/pairing', [
                'kode_gate' => 209,
                'code' => '999999',
                'sn' => 'SN-API-009',
            ]);

            if ($response->status() === 429) {
                $terpakai++;
                break;
            }
        }

        $this->assertGreaterThan(0, $terpakai, 'Pairing harus dibatasi rate limit');
    }

    // ── helper ──────────────────────────────────────────────────────────

    private function gateTerminal(string $code): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Gerbang Pairing Test',
                'bank_code' => 'BCA',
                'bank_mid' => 'taman-kyai-langgeng',
                'bank_tid' => $code,
                'online' => false,
                'active' => true,
            ]
        );
    }

    private function mapToGate(Terminal $terminal, int $kodeGate): void
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => 'WHA-APIPAIR-'.$kodeGate],
            [
                'name' => 'Wahana API Pairing '.$kodeGate,
                'product_type' => 'wahana',
                'price' => 50000,
                'active' => true,
            ]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => 50000, 'effective_from' => today()]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'kode_gate' => $kodeGate],
            [
                'product_id' => $product->id,
                'sector_name' => 'Sektor API Pairing '.$kodeGate,
                'quota_number' => 50,
                'active' => true,
            ]
        );

        GateSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_id' => $terminal->id, 'product_sector_id' => $sector->id],
            ['quota_number' => 50]
        );
    }
}
