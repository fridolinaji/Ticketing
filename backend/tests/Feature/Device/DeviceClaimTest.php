<?php

namespace Tests\Feature\Device;

use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ Endpoint claim (P-A) — design doc 22 Des 2026.
 *
 * POST /dolan/v1/device/claim
 * body: { terminal_code: "GTE-01", code: "7K2M9XQP", sn: "ANDROID-xxx" }
 *
 * ⭐ Bedakan dari /dolan/v1/device/pairing:
 *   - pairing  : endpoint LAMA (kode 6 digit, 15 menit) — TETAP ADA.
 *                Kontraknya TIDAK berubah: HTTP 200 + response.code ≠ 200.
 *   - claim    : endpoint BARU (kode 8 char, 24 jam) — device tak perlu
 *                tahu kode_gate; server yang menentukannya dari mapping.
 *                Kontraknya BARU: HTTP status sebenarnya (401/404/409)
 *                + body JSON berisi `response.code` & `response.message`.
 *
 * ⭐ Peta status (DevicePairingException::httpStatus()):
 *   600 (invalidCode)          → HTTP 401
 *   404 (terminalNotFound)     → HTTP 404
 *   409 (stateConflict)        → HTTP 409
 */
class DeviceClaimTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private ProductSector $sector;
    private string $plainCode;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $type = TerminalType::where('code', '2')->firstOrFail();
        $product = Product::where('merchant_id', $this->merchant->id)->firstOrFail();

        $this->terminal = Terminal::create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => $type->id,
            'terminal_code' => 'GTE-01',
            'name' => 'Gerbang Uji',
            'online' => true,
            'active' => true,
        ]);

        $this->sector = ProductSector::create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $product->id,
            'kode_gate' => 2,
            'quota_number' => 100,
            'sector_name' => 'Sektor Uji',
            'active' => true,
        ]);

        GateSector::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'product_sector_id' => $this->sector->id,
            'quota_number' => 100,
        ]);

        $this->plainCode = '7K2M9XQP';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'kode_gate' => $this->sector->kode_gate,
            'code_hash' => Hash::make($this->plainCode),
            'expires_at' => now()->addHours(24),
        ]);
    }

    private function claim(array $payload = []): \Illuminate\Testing\TestResponse
    {
        return $this->postJson('/dolan/v1/device/claim', array_merge([
            'terminal_code' => 'GTE-01',
            'code' => $this->plainCode,
            'sn' => 'ANDROID-uji-001',
        ], $payload));
    }

    public function test_claim_berhasil_mengembalikan_token_dan_shared_key(): void
    {
        $res = $this->claim();

        $res->assertOk();
        $data = $res->json('data');
        $this->assertSame('GTE-01', $data['terminal_code']);
        $this->assertSame(2, $data['kode_gate']);
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{40}$/', $data['device_token']);
        $this->assertSame(48, strlen($data['shared_key_hex']));
    }

    public function test_claim_membuat_credential_device(): void
    {
        $this->claim()->assertOk();

        // ⭐ SN disimpan KANONIK (uppercase) — 30 Des 2026.
        //   APK Gate mengirim SN lowercase, APK Loket uppercase (keduanya
        //   dari ANDROID_ID). Tanpa kanonikalisasi, device yang sama bisa
        //   jadi 2 baris credential — ditemukan di server klien: id=16 &
        //   id=17 untuk device yang sama, hanya beda kapitalisasi.
        $this->assertDatabaseHas('device_credentials', [
            'terminal_code' => 'GTE-01',
            'sn' => 'ANDROID-UJI-001',
        ]);
    }

    /**
     * ⭐⭐⭐ 30 Des 2026 — device BARU tidak boleh MEWARISI shared key device LAMA.
     *
     * Gejala lapangan: device loket baru consume pairing code terminal yang
     * salah ⇒ dapat shared key device lama ⇒ key ceremony "sukses" tapi
     * parity device↔server GAGAL ("kunci native tidak cocok dengan material
     * server").
     *
     * Rotasi shared key saat SN device berubah (device replacement).
     */
    public function test_device_baru_tidak_mewarisi_shared_key_device_lama(): void
    {
        $keyLama = $this->claim()->assertOk()->json('data.shared_key_hex');
        $this->assertSame(48, strlen($keyLama));

        // device KEDUA untuk terminal yang sama (SN berbeda) + kode pairing baru
        $this->plainCode = '8L3N0YRQ';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'kode_gate' => $this->sector->kode_gate,
            'code_hash' => Hash::make($this->plainCode),
            'expires_at' => now()->addHours(24),
        ]);

        $keyBaru = $this->claim(['sn' => 'ANDROID-uji-002'])
            ->assertOk()
            ->json('data.shared_key_hex');

        $this->assertNotSame(
            $keyLama,
            $keyBaru,
            'Device baru tidak boleh memakai shared key device lama',
        );
    }

    public function test_claim_menolak_kode_salah_dengan_401(): void
    {
        $res = $this->claim(['code' => 'SALAH123']);

        $res->assertStatus(401);
        $this->assertStringContainsString('salah', strtolower((string) $res->json('response.message')));
    }

    public function test_claim_menolak_terminal_tidak_ada(): void
    {
        $res = $this->claim(['terminal_code' => 'TIDAK-ADA']);

        $res->assertStatus(404);
    }

    public function test_claim_menolak_terminal_non_aktif(): void
    {
        $this->terminal->update(['active' => false]);

        // ⭐ 409 (stateConflict), bukan 403 — `pairingCode` 409 → HTTP 409.
        $this->claim()->assertStatus(409);
    }

    public function test_claim_menolak_terminal_yang_belum_petakan_wahana(): void
    {
        GateSector::query()->delete();

        $res = $this->claim();

        $res->assertStatus(409);
        $this->assertStringContainsString('dipetakan', (string) $res->json('response.message'));
    }

    public function test_claim_menolak_terminal_dengan_mapping_ambigu(): void
    {
        $sector2 = ProductSector::create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $this->sector->product_id,
            'kode_gate' => 7,
            'quota_number' => 50,
            'sector_name' => 'Sektor Kedua',
            'active' => true,
        ]);
        GateSector::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'product_sector_id' => $sector2->id,
            'quota_number' => 50,
        ]);

        $this->claim()->assertStatus(409);
    }

    public function test_claim_kode_hanya_bisa_dipakai_satu_kali(): void
    {
        $this->claim()->assertOk();
        $this->claim()->assertStatus(401);
    }

    public function test_claim_menolak_payload_kosong_dengan_422_json(): void
    {
        $res = $this->postJson('/dolan/v1/device/claim', []);

        $res->assertStatus(422);
        $this->assertNotNull($res->json('errors'));
    }

    public function test_claim_mencatat_audit_pairing_consumed(): void
    {
        $this->claim()->assertOk();

        $audit = DB::select(
            "SELECT after_data->>'terminal_code' AS tc FROM audit_logs
             WHERE action = 'device.pairing.consumed' ORDER BY id DESC LIMIT 1"
        );
        $this->assertNotEmpty($audit);
        $this->assertSame('GTE-01', $audit[0]->tc);
    }
}
