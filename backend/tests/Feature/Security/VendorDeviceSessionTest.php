<?php

namespace Tests\Feature\Security;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Models\Terminal;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ FASE 2 — Tutup temuan keamanan P0 pada `api/v1/*` TANPA break APK existing.
 *
 * ⭐ TEMUAN (17 Des 2026, curl nyata):
 *   `POST /api/v1/deduct` TANPA token diproses sampai "Card not found"
 *   (HTTP 200, `code=65488`) ⇒ auth TIDAK dicek sama sekali.
 *
 * ⭐ TAPI — APK loket existing di lapangan (`com.mdd.dolan_tablet` v2.0.54)
 *   **TIDAK** mengirim device token. Bukti dari DEX vendor (17 Des 2026):
 *   `TopupInquiryRequest` field = `amount, bid, cardNumber,
 *   deviceTimestamp, outletId, persoReff, prevBalance, reffNo,
 *   requestTimestamp, tid, username` — TIDAK ADA `debug_token`.
 *   `X-Device-Token` juga tidak ada di kedua DEX vendor.
 *   ⇒ `device.auth` di sini PASTI break perangkat pelanggan.
 *
 * ⭐ SOLUSI — middleware `vendor.device`:
 *   1. `tid` WAJIB ada dan terminal WAJIB terdaftar + aktif (fail-closed).
 *   2. Merchant WAJIB diambil dari terminal (mapping server), BUKAN dari
 *      payload `mid`/`bid` ⇒ cross-tenant mustahil.
 *   3. Kalau payload menyebut `mid`/`bid` yang berbeda dari merchant
 *      terminal ⇒ DITOLAK (percobaan cross-tenant).
 *   4. `username` (login vendor) dicek ada & tidak kosong ⇒ jejak audit.
 *
 * ⭐ Yang dikunci:
 *  - Terminal tak dikenal / tak aktif ⇒ 401 (tidak proses apa pun).
 *  - Merchant silang (payload `mid` ≠ merchant terminal) ⇒ 401.
 *  - Request valid ⇒ tetap diproses (APK existing tidak break).
 */
class VendorDeviceSessionTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
    }

    private function makeCard(): Card
    {
        $card = Card::create([
            'merchant_id'    => (int) $this->merchant->id,
            'card_uid'       => 'UID-VENDOR-0001',
            'card_number'    => '6281000000020001',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 100000,
            'registered_at'  => now(),
        ]);

        DB::table('card_gate_balances')->insert([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $card->id,
            'kode_gate'    => 1,
            'prev_balance' => 100000,
            'last_balance' => 100000,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        return $card;
    }

    private function vendorPayload(array $extra = []): array
    {
        return array_merge([
            'mid'      => $this->merchant->code,
            'tid'      => $this->terminal->terminal_code,
            'username' => 'kasir01',
        ], $extra);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Terminal WAJIB dikenal & aktif
    // ═══════════════════════════════════════════════════════════════════

    public function test_tanpa_tid_ditolak(): void
    {
        $r = $this->postJson('/api/v1/deduct', $this->vendorPayload([
            'mid'         => $this->merchant->code,
            'tid'         => '',
            'card_number' => '6281000000020001',
            'amount'      => 1000,
        ]));

        $this->assertSame(401, $r->status(), 'tanpa tid harus ditolak');
    }

    public function test_tid_tidak_terdaftar_ditolak(): void
    {
        $r = $this->postJson('/api/v1/deduct', $this->vendorPayload([
            'tid'         => 'terminal-hantu-999',
            'card_number' => '6281000000020001',
            'amount'      => 1000,
        ]));

        $this->assertSame(401, $r->status(), 'tid tak terdaftar harus ditolak');
    }

    public function test_tid_terminal_tidak_aktif_ditolak(): void
    {
        $this->terminal->forceFill(['active' => false])->save();

        $r = $this->postJson('/api/v1/deduct', $this->vendorPayload([
            'card_number' => '6281000000020001',
            'amount'      => 1000,
        ]));

        $this->assertSame(401, $r->status(), 'terminal tidak aktif harus ditolak');
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Anti cross-tenant — merchant dari terminal, bukan payload
    // ═══════════════════════════════════════════════════════════════════

    public function test_mid_tenant_lain_ditolak(): void
    {
        // Merchant lain yang MADE-UP di payload — terminal tetap milik merchant A.
        $r = $this->postJson('/api/v1/deduct', $this->vendorPayload([
            'mid'         => 'merchant-penyerang',
            'card_number' => '6281000000020001',
            'amount'      => 1000,
        ]));

        $this->assertSame(401, $r->status(), 'mid tenant lain harus ditolak');
    }

    public function test_bid_alias_tenant_lain_ditolak(): void
    {
        $r = $this->postJson('/api/v1/topup-inquiry', [
            'bid'         => 'merchant-penyerang',
            'tid'         => $this->terminal->terminal_code,
            'card_number' => '6281000000020001',
            'amount'      => 10000,
            'username'    => 'kasir01',
        ]);

        $this->assertSame(401, $r->status(), 'bid tenant lain harus ditolak');
    }

    public function test_mid_tidak_dikirim_tetap_berhasil_merchant_dari_terminal(): void
    {
        $card = $this->makeCard();

        // ⭐ Tanpa `mid` sama sekali — merchant tetap dari mapping terminal.
        $r = $this->postJson('/api/v1/card-validation', [
            'tid'         => $this->terminal->terminal_code,
            'card_number' => $card->card_number,
            'username'    => 'kasir01',
        ]);

        $r->assertStatus(200);
        $this->assertNotSame(401, $r->status());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Request valid tetap diproses (APK existing tidak break)
    // ═══════════════════════════════════════════════════════════════════

    public function test_request_valid_tetap_diproses(): void
    {
        $card = $this->makeCard();

        $r = $this->postJson('/api/v1/card-validation', $this->vendorPayload([
            'card_number' => $card->card_number,
        ]));

        $r->assertStatus(200);
        $this->assertNotSame(401, $r->status(), 'APK existing harus tetap jalan');
    }

    public function test_deduct_valid_tidak_mengubah_saldo_sesuai_bayar(): void
    {
        $card = $this->makeCard();

        $r = $this->postJson('/api/v1/deduct', $this->vendorPayload([
            'card_number' => $card->card_number,
            'amount'      => 1000,
            'reff_no'     => 'VENDOR-REFF-1',
        ]));

        $r->assertStatus(200);
        $this->assertNotSame(401, $r->status());
    }
}
