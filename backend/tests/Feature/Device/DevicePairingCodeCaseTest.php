<?php

namespace Tests\Feature\Device;

use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Device\DevicePairingService;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐⭐⭐ REGRESI: kode pairing HARUS aman dari "uppercase" perangkat.
 *
 * ⭐ BUG LAPANGAN (24 Des 2026): server menerbitkan kode campur huruf
 *   (`Str::password(8, true, true, false, false)`), sementara APK Gate/Loket
 *   memaksa `value.uppercase()` sebelum mengirim ⇒ bcrypt bersifat
 *   *case-sensitive* ⇒ ~98% kode pairing **ditolak 401** ⇒ operator melihat
 *   "Kode Pairing sudah pernah dipakai" padahal kodenya baru.
 *
 * Aturan yang dikunci di sini:
 *  1. Kode yang DITERBITKAN = huruf besar + angka, tanpa karakter ambigu
 *     (O/0, I/1) ⇒ aman di ketik & di-scan.
 *  2. Claim dengan kode huruf besar **berhasil** (regresi bug di atas).
 *  3. Claim dengan kode huruf kecil juga berhasil (operator salah ketik case).
 *  4. Kode lama campur huruf tetap bisa ditukar kalau diketik persis.
 */
class DevicePairingCodeCaseTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    private Terminal $terminal;

    private ProductSector $sector;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $type = TerminalType::where('code', '3')->firstOrFail();
        $product = Product::where('merchant_id', $this->merchant->id)->firstOrFail();

        $this->terminal = Terminal::create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => $type->id,
            'terminal_code' => 'LOK-01',
            'name' => 'Loket Uji',
            'online' => true,
            'active' => true,
        ]);

        $this->sector = ProductSector::create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $product->id,
            'kode_gate' => 3,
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
    }

    private function issueCode(): string
    {
        $issued = app(DevicePairingService::class)->issue(
            $this->terminal->id,
            $this->merchant->id,
            $this->sector->kode_gate,
        );

        return (string) $issued['code'];
    }

    private function claim(string $code): \Illuminate\Testing\TestResponse
    {
        return $this->postJson('/dolan/v1/device/claim', [
            'terminal_code' => 'LOK-01',
            'code' => $code,
            'sn' => 'ANDROID-uji-002',
        ]);
    }

    public function test_kode_diterbitkan_selalu_huruf_besar_dan_panjang_8(): void
    {
        $code = $this->issueCode();

        $this->assertSame(8, strlen($code));
        $this->assertMatchesRegularExpression('/^[A-Z0-9]{8}$/', $code);
    }

    public function test_kode_diterbitkan_tanpa_karakter_ambigu(): void
    {
        // 40 kali issuance ⇒ peluang besar ketemu karakter ambigu kalau ada.
        for ($i = 0; $i < 40; $i++) {
            $code = $this->issueCode();

            $this->assertDoesNotMatchRegularExpression('/[O0I1]/', $code);
        }
    }

    public function test_claim_dengan_kode_huruf_besar_berhasil(): void
    {
        $code = $this->issueCode();

        $res = $this->claim(strtoupper($code));

        $res->assertOk();
        $this->assertSame('LOK-01', $res->json('data.terminal_code'));
    }

    public function test_claim_dengan_kode_huruf_kecil_berhasil(): void
    {
        // Operator salah ketik huruf besar/kecil ⇒ tetap boleh masuk.
        $code = $this->issueCode();

        $res = $this->claim(strtolower($code));

        $res->assertOk();
    }

    public function test_kode_lama_campur_huruf_tetap_ditukar_jika_diketik_persis(): void
    {
        // Kode terbit SEBELUM fix ⇒ campur huruf. Exact-case tetap harus jalan.
        $mixed = 'aB3xY9zQ';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'kode_gate' => $this->sector->kode_gate,
            'code_hash' => Hash::make($mixed),
            'expires_at' => now()->addHours(24),
        ]);

        $this->claim($mixed)->assertOk();
    }

    public function test_kode_lama_campur_huruf_ditolak_jika_kasusnya_diubah(): void
    {
        // Documen: kode legacy perlu diterbitkan ulang ⇒ kasus diubah ⇒ 401.
        $mixed = 'aB3xY9zQ';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'kode_gate' => $this->sector->kode_gate,
            'code_hash' => Hash::make($mixed),
            'expires_at' => now()->addHours(24),
        ]);

        $this->claim(strtoupper($mixed))->assertStatus(401);
    }

    public function test_claim_gagal_mencatat_jejak_audit_pairing_failed(): void
    {
        // ⭐ Kegagalan pairing HARUS meninggalkan jejak (tidak boleh hilang).
        $this->claim('SALAH123')->assertStatus(401);

        $this->assertDatabaseHas('audit_logs', [
            'action' => 'device.pairing.failed',
        ]);
    }
}
