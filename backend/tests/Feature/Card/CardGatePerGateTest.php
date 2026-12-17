<?php

namespace Tests\Feature\Card;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Services\Card\CardGateService;
use App\Services\Prepaid\CardLedger;
use App\Services\Prepaid\PrepaidContext;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐ FASE 4 — `CardGateService` per-gate (bucket `kode_gate`).
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 * §Fase 4 butir 1, 2, 3, 9.
 *
 * Yang dikunci di sini:
 *  1. ⭐ **Otorisasi memakai bucket gate**, BUKAN agregat global.
 *     Kartu yang saldo globalnya 100.000 tapi bucket gate-nya 0 ⇒ **GAGAL**
 *     (insufficient), karena uang global tidak boleh membiayai gate ini.
 *  2. ⭐ **R2 fail-closed**: 1 terminal → >1 gate ⇒ **tolak dengan pesan jelas**,
 *     bukan diam-diam ambil yang pertama.
 *  3. ⭐ **Idempotency pakai key turunan gate** (sama dengan `CardLedger`):
 *     replay `reff_no` sama ⇒ 1 transaksi, **tanpa** session ke-2, dan
 *     **tanpa** izin buka palang lagi.
 *  4. ⭐ **Respons gate** memakai saldo bucket + **sisa kuota turunan**
 *     (`floor(saldo / harga)`), bukan jumlah semua gate.
 */
class CardGatePerGateTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;
    private PrepaidContext $ctx;
    private CardGateService $service;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $this->ctx = new PrepaidContext($this->merchant, null, $this->terminal);
        $this->service = app(CardGateService::class);

        $this->card = Card::create([
            'merchant_id'     => $this->merchant->id,
            'card_uid'        => 'UID-PER-GATE-0001',
            'card_number'     => '6281000000009001',
            'deposit_amount'  => 0,
            'card_expirity'   => now()->addYear()->format('Y-m-d'),
            'is_block'        => false,
            'status'          => 'active',
            'balance_cached'  => 0,
            'registered_at'   => now(),
        ]);
    }

    /**
     * Fee gate default = harga produk WHA-001 (dari seeder referensi).
     */
    private function expectedFee(): int
    {
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $price = ProductPrice::query()
            ->where('product_id', $sector->product_id)
            ->where('price_type', 'default')
            ->orderByDesc('effective_from')
            ->firstOrFail();

        return (int) $price->price;
    }

    /**
     * Isi bucket gate dengan uang (simulasi top-up dari loket wahana).
     */
    private function fillBucket(int $kodeGate, int $amount): void
    {
        DB::table('card_gate_balances')->updateOrInsert(
            [
                'merchant_id' => $this->merchant->id,
                'card_id'     => $this->card->id,
                'kode_gate'   => $kodeGate,
            ],
            [
                'prev_balance' => $amount,
                'last_balance' => $amount,
                'diff'         => 0,
                'updated_at'   => now(),
            ],
        );

        $this->card->forceFill(['balance_cached' => $amount])->save();
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Otorisasi per-gate — BUKAN agregat global
    // ═══════════════════════════════════════════════════════════════════

    public function test_inquiry_reads_bucket_balance_of_resolved_gate(): void
    {
        $this->fillBucket(1, 120000);

        $result = $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(1, $result['kode_gate']);
        $this->assertSame(120000, $result['balance_before']);
        $this->assertSame($this->expectedFee(), $result['fee']);
        $this->assertTrue($result['sufficient']);
    }

    public function test_inquiry_ignores_money_in_other_gate_buckets(): void
    {
        // ⭐ Uang di gate 7 TIDAK boleh dihitung untuk gate 1.
        $this->fillBucket(7, 999000);

        $result = $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(1, $result['kode_gate']);
        $this->assertSame(0, $result['balance_before']);
        $this->assertFalse($result['sufficient']);
    }

    public function test_deduct_fails_when_only_global_balance_exists(): void
    {
        // ⭐ Saldo global ada (legacy) tapi bucket gate kosong ⇒ GAGAL.
        $this->card->forceFill(['balance_cached' => 100000])->save();

        try {
            $this->service->deduct(
                ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-GLOBAL-ONLY'],
                $this->ctx,
                (int) $this->terminal->id,
            );
            $this->fail('Harus gagal: saldo global tidak boleh membiayai gate.');
        } catch (PrepaidBusinessException $e) {
            $this->assertSame(4099, $e->ticketingCode);
        }

        $this->assertSame(0, DB::table('card_transactions')->where('transaction_type', 'deduct')->count());
    }

    public function test_deduct_reduces_only_the_resolved_gate_bucket(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, 120000);
        $this->fillBucket(7, 50000);

        $result = $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-PER-GATE-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(120000, $result['balance_before']);
        $this->assertSame(120000 - $fee, $result['balance_after']);

        // ⭐ Bucket gate 7 TIDAK tersentuh.
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(120000 - $fee, CardGateBalance::balanceOf((int) $this->card->id, 1));

        // ⭐ Transaksi tercatat dengan `kode_gate` terisi.
        $this->assertDatabaseHas('card_transactions', [
            'card_id'          => $this->card->id,
            'transaction_type' => 'deduct',
            'kode_gate'        => 1,
            'amount'           => $fee,
        ]);
    }

    public function test_rollback_refunds_into_the_same_gate_bucket(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, 120000);
        $this->fillBucket(7, 50000);

        $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-RB-GATE'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->service->rollback(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-RB-GATE'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ Saldo bucket gate 1 kembali penuh; gate 7 tidak berubah.
        $this->assertSame(120000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 7));

        $this->assertDatabaseHas('card_transactions', [
            'card_id'          => $this->card->id,
            'transaction_type' => 'refund',
            'kode_gate'        => 1,
            'amount'           => $fee,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. R2 fail-closed — 1 terminal >1 gate
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_mapped_to_two_gates_is_rejected(): void
    {
        // ⭐ Wahana kedua + kode_gate sendiri untuk terminal yang sama.
        $product2 = Product::create([
            'merchant_id'  => $this->merchant->id,
            'code'         => 'WHA-002',
            'name'         => 'Wahana 2',
            'product_type' => 'wahana',
            'active'       => true,
        ]);

        ProductPrice::create([
            'merchant_id'    => $this->merchant->id,
            'product_id'     => $product2->id,
            'price_type'     => 'default',
            'price'          => 75000,
            'effective_from' => now()->subDay(),
            'effective_to'   => null,
        ]);

        $sector2 = ProductSector::create([
            'merchant_id'   => $this->merchant->id,
            'product_id'    => $product2->id,
            'kode_gate'     => 7,
            'quota_number'  => 100,
            'sector_name'   => 'Sektor 7',
            'active'        => true,
        ]);

        DB::table('gate_sectors')->insert([
            'merchant_id'       => $this->merchant->id,
            'terminal_id'       => $this->terminal->id,
            'product_sector_id' => $sector2->id,
            'quota_number'      => 100,
            'created_at'        => now(),
        ]);

        $this->fillBucket(1, 120000);
        $this->fillBucket(7, 120000);

        try {
            $this->service->inquiry(
                ['card_uid' => 'UID-PER-GATE-0001'],
                $this->ctx,
                (int) $this->terminal->id,
            );
            $this->fail('Harus gagal: terminal ambigu (R2).');
        } catch (PrepaidBusinessException $e) {
            $this->assertStringContainsString('gate', strtolower($e->getMessage()));
        }
    }

    public function test_terminal_without_gate_mapping_is_rejected(): void
    {
        $other = Terminal::create([
            'merchant_id'      => $this->merchant->id,
            'terminal_type_id' => (int) $this->terminal->terminal_type_id,
            'terminal_code'    => 'GATE-TANPA-MAPPING',
            'name'             => 'Tanpa Mapping',
            'active'           => true,
        ]);

        $this->expectException(PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            $this->ctx,
            (int) $other->id,
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Idempotency — key turunan gate (sama dengan CardLedger)
    // ═══════════════════════════════════════════════════════════════════

    public function test_replay_of_same_reff_no_deducts_once_and_does_not_allow_second_barrier_open(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, 120000);

        $first = $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-REPLAY-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $second = $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-REPLAY-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ 1 transaksi saja.
        $this->assertSame(1, DB::table('card_transactions')->where('transaction_type', 'deduct')->count());
        $this->assertSame(120000 - $fee, $first['balance_after']);
        $this->assertSame(120000 - $fee, $second['balance_after']);

        // ⭐ TIDAK ada session ke-2.
        $this->assertSame(1, DB::table('card_sessions')->count());

        // ⭐ Replay TIDAK boleh memicu buka palang lagi.
        $this->assertArrayHasKey('may_open_barrier', $first);
        $this->assertTrue($first['may_open_barrier']);
        $this->assertFalse($second['may_open_barrier']);
    }

    public function test_replay_uses_the_same_scoped_idempotency_key_as_ledger(): void
    {
        $this->fillBucket(1, 120000);

        $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-SCOPED-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $scoped = 'gate:1:'.hash('sha256', 'cardgate:REFF-SCOPED-1');

        $this->assertDatabaseHas('card_transactions', [
            'card_id'         => $this->card->id,
            'idempotency_key' => $scoped,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Respons gate — saldo bucket + sisa kuota turunan
    // ═══════════════════════════════════════════════════════════════════

    public function test_inquiry_reports_remaining_quota_derived_from_balance(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, $fee * 3);

        $result = $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ floor(saldo / harga) — 3 ride tersisa.
        $this->assertSame(3, $result['quota_remaining']);
    }

    public function test_deduct_reports_remaining_quota_after_deduct(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, $fee * 3);

        $result = $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-QUOTA-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ Sisa 2 ride setelah 1 dipotong.
        $this->assertSame(2, $result['quota_remaining']);
    }

    public function test_response_balance_is_bucket_only_not_sum_of_all_gates(): void
    {
        $fee = $this->expectedFee();
        $this->fillBucket(1, $fee * 2);
        $this->fillBucket(7, 500000);

        $result = $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ 100000 (bucket 1), BUKAN 600000 (jumlah semua bucket).
        $this->assertSame($fee * 2, $result['balance_before']);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Fee 0 (gate masuk gratis — O2) tetap boleh
    // ═══════════════════════════════════════════════════════════════════

    public function test_zero_fee_gate_still_writes_bucket_row(): void
    {
        // ⭐ Gate masuk gratis: harga 0.
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        ProductPrice::query()
            ->where('product_id', $sector->product_id)
            ->where('price_type', 'default')
            ->update(['price' => 0]);

        $this->fillBucket(1, 0);

        $result = $this->service->deduct(
            ['card_uid' => 'UID-PER-GATE-0001', 'reff_no' => 'REFF-FREE-1'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(0, $result['fee']);
        $this->assertSame(0, $result['balance_after']);

        // ⭐ Baris bucket tetap tercatat (bukan kosong).
        $this->assertDatabaseHas('card_gate_balances', [
            'card_id'   => $this->card->id,
            'kode_gate' => 1,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. Isolasi tenant
    // ═══════════════════════════════════════════════════════════════════

    public function test_card_from_other_tenant_is_not_found(): void
    {
        $other = Merchant::create(['code' => 'TENANT-LAIN', 'name' => 'Tenant Lain', 'active' => true]);

        $this->expectException(PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-PER-GATE-0001'],
            new PrepaidContext($other),
            (int) $this->terminal->id,
        );
    }
}
