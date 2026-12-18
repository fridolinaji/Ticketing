<?php

namespace Tests\Feature\Device;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Models\Terminal;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ FASE 2 — Endpoint kartu untuk DEVICE GATE (server-authoritative).
 *
 * ⭐ Kontrak: prefix `dolan/v1` ⇒ envelope `DolanResponse`
 *   (`response.code`, HTTP 200 untuk error bisnis).
 *
 * ⭐ Yang dikunci:
 *  1. Tanpa device token ⇒ **401** (auth WAJIB dicek).
 *  2. Deduct memotong **bucket gate di server**, bukan kartu.
 *  3. `may_open_barrier` hanya true kalau potong saldo sukses.
 *  4. Kartu tak terdaftar ⇒ 65488, saldo tidak berubah.
 *  5. `kode_gate` **tidak** diambil dari payload — dari mapping terminal.
 */
class GateCardDeviceApiTest extends TestCase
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

    private function makeCard(array $overrides = []): Card
    {
        $card = Card::create(array_merge([
            'merchant_id'    => (int) $this->merchant->id,
            'card_uid'       => 'UID-DEVICE-0001',
            'card_number'    => '6281000000010001',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 100000,
            'registered_at'  => now(),
        ], $overrides));

        DB::table('card_gate_balances')->insert([
            'merchant_id'  => (int) $this->merchant->id,
            'card_id'      => (int) $card->id,
            'kode_gate'    => 1,
            'prev_balance' => (int) $card->balance_cached,
            'last_balance' => (int) $card->balance_cached,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);

        return $card;
    }

    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }

    private function gateBalance(int $cardId, int $kodeGate = 1): int
    {
        return (int) DB::table('card_gate_balances')
            ->where('card_id', $cardId)
            ->where('kode_gate', $kodeGate)
            ->value('last_balance');
    }

    // ═══════════════════════════════════════════════════════════════════
    // AUTH
    // ═══════════════════════════════════════════════════════════════════

    public function test_deduct_tanpa_device_token_ditolak(): void
    {
        $r = $this->postJson('/dolan/v1/card/deduct', [
            'card_uid' => 'ABCDEF0123',
            'reff_no'  => 'X1',
        ]);

        $r->assertStatus(401);
    }

    public function test_inquiry_tanpa_device_token_ditolak(): void
    {
        $r = $this->postJson('/dolan/v1/card/inquiry', [
            'card_uid' => 'ABCDEF0123',
        ]);

        $r->assertStatus(401);
    }

    // ═══════════════════════════════════════════════════════════════════
    // INQUIRY
    // ═══════════════════════════════════════════════════════════════════

    public function test_inquiry_membaca_saldo_bucket_gate(): void
    {
        $card = $this->makeCard();

        $r = $this->devicePost('/dolan/v1/card/inquiry', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ]);

        $r->assertStatus(200);
        $this->assertSame(200, $r->json('response.code'));

        $data = $r->json('data');
        $this->assertSame($card->card_uid, $data['card_uid']);
        $this->assertSame(1, (int) $data['kode_gate']);
        $this->assertSame(100000, (int) $data['balance_before']);
        $this->assertTrue((bool) $data['sufficient']);
    }

    public function test_inquiry_tidak_mengubah_saldo(): void
    {
        $card = $this->makeCard();

        $this->devicePost('/dolan/v1/card/inquiry', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertStatus(200);

        $this->assertSame(100000, $this->gateBalance((int) $card->id));
    }

    // ═══════════════════════════════════════════════════════════════════
    // DEDUCT
    // ═══════════════════════════════════════════════════════════════════

    public function test_deduct_memotong_saldo_server(): void
    {
        $card = $this->makeCard();

        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'DEV-DEDUCT-1',
        ]);

        $r->assertStatus(200);
        $this->assertSame(200, $r->json('response.code'));
        $this->assertTrue((bool) $r->json('data.may_open_barrier'));

        // ⭐ Saldo SERVER yang berubah — bukan kartu.
        $this->assertLessThan(100000, $this->gateBalance((int) $card->id));
    }

    public function test_deduct_kartu_tak_terdaftar_ditolak(): void
    {
        $card = $this->makeCard();

        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => 'UID-TIDAK-ADA',
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'DEV-DEDUCT-X',
        ]);

        $r->assertStatus(200);
        $this->assertSame(65488, $r->json('response.code'));
        $this->assertFalse((bool) $r->json('data.may_open_barrier'));

        // Saldo kartu yang ADA tidak boleh tersentuh.
        $this->assertSame(100000, $this->gateBalance((int) $card->id));
    }

    public function test_deduct_tanpa_kode_gate_di_payload_tetap_pakai_mapping_server(): void
    {
        $card = $this->makeCard();

        // ⭐ Payload TIDAK boleh bisa menunjuk gate lain.
        $r = $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid'  => $card->card_uid,
            'terminal'  => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'   => 'DEV-DEDUCT-2',
            'kode_gate' => 7,
        ]);

        $r->assertStatus(200);
        $this->assertSame(
            1,
            (int) $r->json('data.kode_gate'),
            'kode_gate WAJIB dari mapping server, bukan payload'
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // ROLLBACK
    // ═══════════════════════════════════════════════════════════════════

    public function test_rollback_mengembalikan_saldo_ke_bucket_yang_sama(): void
    {
        $card = $this->makeCard();

        $this->devicePost('/dolan/v1/card/deduct', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'DEV-RB-1',
        ])->assertStatus(200);

        $afterDeduct = $this->gateBalance((int) $card->id);
        $this->assertLessThan(100000, $afterDeduct);

        $r = $this->devicePost('/dolan/v1/card/rollback', [
            'card_uid' => $card->card_uid,
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'reff_no'  => 'DEV-RB-1',
        ]);

        $r->assertStatus(200);
        $this->assertSame(200, $r->json('response.code'));
        $this->assertSame(100000, $this->gateBalance((int) $card->id), 'saldo harus kembali');
    }

    public function test_rollback_tanpa_device_token_ditolak(): void
    {
        $r = $this->postJson('/dolan/v1/card/rollback', [
            'card_uid' => 'ABCDEF0123',
            'reff_no'  => 'X1',
        ]);

        $r->assertStatus(401);
    }
}
