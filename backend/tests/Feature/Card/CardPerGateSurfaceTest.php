<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\CardTransaction;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Services\Prepaid\CardLedger;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Config;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐ FASE 4 — butir 5, 6, 7:
 *  - **butir 5** `SyncBatchService::recordLedger` → per-gate; `kode_gate`
 *    kosong ⇒ **TOLAK** (D4).
 *  - **butir 6** `LibraryCardService` → `kodeGate` dihormati & field saldo
 *    respons memakai **bucket gate**, bukan jumlah semua gate.
 *  - **butir 7** `PrepaidController::cardValidation` → `gate_balances[]`.
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 */
class CardPerGateSurfaceTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        Config::set('services.internal.token', 'token-internal-test');

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();

        $this->card = Card::create([
            'merchant_id'    => $this->merchant->id,
            'card_uid'       => 'UID-SURFACE-PER-GATE',
            'card_number'    => '6281000000007002',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 0,
            'registered_at'  => now(),
        ]);
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function callInternal(string $path, array $payload = [])
    {
        return $this->withHeader('X-Internal-Token', 'token-internal-test')
            ->postJson('/internal/library/v1'.$path, $payload);
    }

    /**
     * @param  array<string,mixed>  $payload
     */
    private function syncPost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'mid'         => $this->merchant->code,
            'tid'         => $this->terminal->terminal_code,
            'device_id'   => 'DEV-SURFACE',
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }

    private function makeGate(int $kodeGate, int $price): ProductSector
    {
        $product = Product::create([
            'merchant_id'  => $this->merchant->id,
            'code'         => 'WHA-'.$kodeGate.'-'.uniqid(),
            'name'         => 'Wahana '.$kodeGate,
            'product_type' => 'wahana',
            'active'       => true,
        ]);

        ProductPrice::create([
            'merchant_id'    => $this->merchant->id,
            'product_id'     => $product->id,
            'price_type'     => 'default',
            'price'          => $price,
            'effective_from' => now()->subDay(),
            'effective_to'   => null,
        ]);

        return ProductSector::create([
            'merchant_id'  => $this->merchant->id,
            'product_id'   => $product->id,
            'kode_gate'    => $kodeGate,
            'quota_number' => 100,
            'sector_name'  => 'Sektor '.$kodeGate,
            'active'       => true,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // butir 7 — `cardValidation` → `gate_balances[]`
    // ═══════════════════════════════════════════════════════════════════

    public function test_card_validation_returns_gate_balances(): void
    {
        $ledger = app(CardLedger::class);

        $ledger->credit($this->card, 50000, 'topup', 'REFF-VAL-1', $this->terminal->id, null, 1, null, 'val:1');
        $ledger->credit($this->card, 75000, 'topup', 'REFF-VAL-2', $this->terminal->id, null, 7, null, 'val:2');

        $response = $this->postJson('/api/v1/card-validation', [
            'card_number' => '6281000000007002',
            // ⭐ middleware `vendor.device`: identitas perangkat wajib.
            'tid'         => $this->terminal->terminal_code,
            'username'    => 'kasir01',
        ]);

        $response->assertOk();

        $gateBalances = $response->json('data.gate_balances');

        $this->assertIsArray($gateBalances);

        $byGate = collect($gateBalances)->keyBy('kode_gate');

        $this->assertSame(50000, (int) $byGate[1]['balance']);
        $this->assertSame(75000, (int) $byGate[7]['balance']);

        // ⭐ Bucket `kode_gate = 0` = "belum dialokasikan" (saldo legacy
        //   sebelum backfill Fase 6). Tetap dikirim supaya nilainya tidak
        //   hilang, dan TIDAK ikut dipakai untuk otorisasi saldo.
        $this->assertArrayHasKey(0, $byGate->all());
        $this->assertSame(0, (int) $byGate[0]['balance']);
    }

    public function test_card_validation_for_unknown_card_has_empty_gate_balances(): void
    {
        $response = $this->postJson('/api/v1/card-validation', [
            'card_number' => '6281000000009999',
            'tid'         => $this->terminal->terminal_code,
            'username'    => 'kasir01',
        ]);

        $response->assertOk();

        $this->assertSame([], $response->json('data.gate_balances'));
    }

    // ═══════════════════════════════════════════════════════════════════
    // butir 6 — LibraryCardService: `kodeGate` dihormati, saldo per bucket
    // ═══════════════════════════════════════════════════════════════════

    public function test_library_topup_tickets_credits_the_chosen_gate_bucket_only(): void
    {
        $this->makeGate(7, 75000);

        $response = $this->callInternal('/topup-tickets', [
            'mid'         => $this->merchant->code,
            'card_number' => '6281000000007002',
            'kodeGate'    => '7',
            'quantity'    => '2',
            'amount'      => '75000',
        ]);

        $response->assertOk();
        $response->assertJsonPath('code', TicketingCode::NO_ERROR);

        // ⭐ Saldo masuk bucket gate 7 saja.
        $this->assertSame(150000, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));

        // ⭐ Field saldo respons = bucket gate, BUKAN jumlah semua gate.
        $this->assertSame(150000, (int) $response->json('ticket.balance'));
    }

    public function test_library_redeem_ticket_debits_the_chosen_gate_bucket_only(): void
    {
        $this->makeGate(7, 75000);

        $ledger = app(CardLedger::class);
        $ledger->credit($this->card, 150000, 'topup', 'REFF-LIB-1', $this->terminal->id, null, 7, null, 'lib:1');

        $response = $this->callInternal('/redeem-ticket', [
            'mid'         => $this->merchant->code,
            'card_number' => '6281000000007002',
            'kodeGate'    => '7',
            'amount'      => '75000',
        ]);

        $response->assertOk();
        $response->assertJsonPath('code', TicketingCode::NO_ERROR);

        // ⭐ Bucket gate 7 berkurang, bucket lain tidak tersentuh.
        $this->assertSame(75000, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));

        $this->assertSame(75000, (int) $response->json('ticket.balance'));
    }

    public function test_library_topup_tickets_without_kode_gate_is_rejected(): void
    {
        $response = $this->callInternal('/topup-tickets', [
            'mid'         => $this->merchant->code,
            'card_number' => '6281000000007002',
            'quantity'    => '2',
            'amount'      => '75000',
        ]);

        $response->assertOk();

        $this->assertNotSame(TicketingCode::NO_ERROR, (int) $response->json('code'));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, CardTransaction::count());
    }

    /**
     * ⭐ Void membatalkan transaksi ASAL ⇒ bucket yang dibalik harus bucket
     *   yang SAMA. Kalau tidak, saldo kembali ke gate yang salah (D1).
     */
    public function test_library_void_reverses_the_origin_gate_bucket_only(): void
    {
        $ledger = app(CardLedger::class);
        $ledger->credit($this->card, 50000, 'topup', 'REFF-VOID-ORIGIN', $this->terminal->id, null, 7, null, 'void:origin');

        // Saldo gate lain supaya salah bucket kelihatan.
        $ledger->credit($this->card, 30000, 'topup', 'REFF-VOID-OTHER', $this->terminal->id, null, 1, null, 'void:other');

        $response = $this->callInternal('/void-balance', [
            'mid'         => $this->merchant->code,
            'card_number' => '6281000000007002',
            'reff_no'     => 'REFF-VOID-ORIGIN',
        ]);

        $response->assertOk();
        $response->assertJsonPath('code', TicketingCode::NO_ERROR);

        // ⭐ Bucket asal (7) yang berkurang; bucket lain (1) utuh.
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(30000, CardGateBalance::balanceOf((int) $this->card->id, 1));
    }

    // ═══════════════════════════════════════════════════════════════════
    // butir 5 — SyncBatchService: per-gate + D4 tolak `kode_gate` kosong
    // ═══════════════════════════════════════════════════════════════════

    public function test_sync_card_item_without_kode_gate_is_rejected(): void
    {
        $response = $this->syncPost('/api/v1/sync/batch', [
            'batch_ref' => 'DEV-SURFACE-NOGATE',
            'items'     => [
                [
                    'type'        => 'topup',
                    'card_number' => '6281000000007002',
                    'amount'      => 50000,
                    'reff_no'     => 'REFF-SYNC-NOGATE',
                ],
            ],
        ]);

        $response->assertOk();

        // ⭐ D4 — `kode_gate` kosong ⇒ TOLAK (jangan default ke gate mana pun).
        $this->assertSame('rejected', $response->json('data.status'));
        $this->assertSame(0, (int) $response->json('data.accepted'));
        $this->assertSame(1, (int) $response->json('data.rejected'));

        $result = $response->json('data.results.0');
        $this->assertNotSame(TicketingCode::NO_ERROR, (int) $result['code']);
        $this->assertStringContainsString('kode_gate', (string) $result['message']);

        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, DB::table('card_transactions')->count());
    }

    public function test_sync_card_item_with_kode_gate_credits_that_bucket(): void
    {
        $response = $this->syncPost('/api/v1/sync/batch', [
            'batch_ref' => 'DEV-SURFACE-GATE1',
            'items'     => [
                [
                    'type'        => 'topup',
                    'card_number' => '6281000000007002',
                    'amount'      => 50000,
                    'reff_no'     => 'REFF-SYNC-GATE1',
                    'kode_gate'   => 1,
                ],
            ],
        ]);

        $response->assertOk();

        $this->assertSame('applied', $response->json('data.status'));
        $this->assertSame(1, (int) $response->json('data.accepted'));

        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 7));

        // ⭐ Ledger per-gate ⇒ `kode_gate` terisi & idempotency key turunan gate.
        $tx = CardTransaction::query()->firstOrFail();
        $this->assertSame(1, (int) $tx->kode_gate);
        $this->assertSame(
            CardLedger::scopedIdempotencyKey('topup:REFF-SYNC-GATE1', 1),
            $tx->idempotency_key
        );
    }

    /**
     * ⭐ `reff_no` yang sama di gate BERBEDA = dua mutasi BERBEDA ⇒ tidak
     *   boleh saling menimpa (key turunan gate).
     */
    public function test_sync_same_reff_no_on_different_gates_does_not_collide(): void
    {
        $this->syncPost('/api/v1/sync/batch', [
            'batch_ref' => 'DEV-SURFACE-G1',
            'items'     => [
                [
                    'type'        => 'topup',
                    'card_number' => '6281000000007002',
                    'amount'      => 50000,
                    'reff_no'     => 'REFF-SYNC-SAME',
                    'kode_gate'   => 1,
                ],
            ],
        ])->assertOk();

        $this->syncPost('/api/v1/sync/batch', [
            'batch_ref' => 'DEV-SURFACE-G7',
            'items'     => [
                [
                    'type'        => 'topup',
                    'card_number' => '6281000000007002',
                    'amount'      => 30000,
                    'reff_no'     => 'REFF-SYNC-SAME',
                    'kode_gate'   => 7,
                ],
            ],
        ])->assertOk();

        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(30000, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(2, CardTransaction::count());
    }
}
