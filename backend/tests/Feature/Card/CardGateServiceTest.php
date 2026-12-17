<?php

namespace Tests\Feature\Card;

use App\Models\Card;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Services\Card\CardGateService;
use App\Services\Prepaid\PrepaidContext;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F8.4 — `CardGateService`: orchestrasi tap kartu di gerbang.
 *
 * ⭐ Ini **inti** F8.4. Aturan yang dibuktikan (design doc §5.3):
 *
 * ```
 * 1. find + read balance
 * 2. fee = harga produk untuk gate ini (product_prices + gate_sectors)
 * 3. if balance < fee → GAGAL, palang TIDAK dibuka
 * 4. deduct di kartu
 * 5. buka palang            ← hanya SETELAH deduct sukses
 * 6. catat LOKAL (card_sessions + ledger)
 * 7. if palang GAGAL → rollback: refund LANGSUNG KE KARTU + catat refund
 * ```
 *
 * Yang dikunci:
 *  1. **Inquiry TIDAK mengubah saldo** (hanya baca + hitung fee).
 *  2. **Saldo kurang ⇒ 4099 & saldo TIDAK berubah & TIDAK ada transaksi.**
 *  3. **Deduct ⇒ saldo turun, transaksi tercatat, sesi tercatat.**
 *  4. ⭐ **Rollback ⇒ 2 baris** (`deduct` lalu `refund`) — **bukan** 1 baris
 *     `void` (keputusan audit design doc §5.3) — dan saldo kembali penuh.
 *  5. ⭐ **Idempoten**: deduct dengan `reff_no` sama tidak boleh memotong 2×.
 *  6. Fee diambil dari `gate_sectors → product_sectors → product_prices`
 *     (harga efektif yang masih berlaku).
 */
class CardGateServiceTest extends TestCase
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
            'card_uid'        => 'UID-GATE-0001',
            'card_number'     => '6281000000005001',
            'deposit_amount'  => 0,
            'card_expirity'   => now()->addYear()->format('Y-m-d'),
            'is_block'        => false,
            'status'          => 'active',
            'balance_cached'  => 100000,
            'registered_at'   => now(),
        ]);

        // ⭐ FASE 4 — sumber kebenaran saldo = bucket `kode_gate`.
        //   Kartu lama (hanya `balance_cached`) tidak otomatis punya uang
        //   di gate mana pun ⇒ fixture wajib mengisi bucket gate yang diuji.
        DB::table('card_gate_balances')->insert([
            'merchant_id'  => $this->merchant->id,
            'card_id'      => $this->card->id,
            'kode_gate'    => 1,
            'prev_balance' => 100000,
            'last_balance' => 100000,
            'diff'         => 0,
            'updated_at'   => now(),
        ]);
    }

    /**
     * Fee gate pos-taman-kyai-langgeng-1-0051 = harga produk WHA-001 = 50000 (dari seeder referensi).
     */
    private function expectedFee(): int
    {
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $price = ProductPrice::query()
            ->where('product_id', $sector->product_id)
            ->orderByDesc('effective_from')
            ->firstOrFail();

        return (int) $price->price;
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Inquiry — baca + hitung fee, TIDAK ubah saldo
    // ═══════════════════════════════════════════════════════════════════

    public function test_inquiry_returns_balance_and_fee_without_changing_balance(): void
    {
        $result = $this->service->inquiry(
            ['card_uid' => 'UID-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(100000, $result['balance_before']);
        $this->assertSame($this->expectedFee(), $result['fee']);
        $this->assertSame(100000 - $this->expectedFee(), $result['balance_after']);
        $this->assertTrue($result['sufficient']);

        // ⭐ Inquiry TIDAK boleh mengubah saldo.
        $this->assertSame(100000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(0, DB::table('card_transactions')->count());
    }

    public function test_inquiry_rejects_unknown_card(): void
    {
        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-TIDAK-ADA'],
            $this->ctx,
            (int) $this->terminal->id,
        );
    }

    public function test_inquiry_rejects_blocked_card(): void
    {
        $this->card->forceFill(['is_block' => true])->save();

        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Deduct — potong saldo
    // ═══════════════════════════════════════════════════════════════════

    public function test_deduct_reduces_balance_and_records_transaction(): void
    {
        $fee = $this->expectedFee();

        $result = $this->service->deduct(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(100000 - $fee, $result['balance_after']);
        $this->assertSame(100000, $result['balance_before']);
        $this->assertSame($fee, $result['fee']);

        $this->assertSame(100000 - $fee, (int) $this->card->fresh()->balance_cached);

        $this->assertDatabaseHas('card_transactions', [
            'card_id'         => $this->card->id,
            'transaction_type'=> 'deduct',
            'amount'          => $fee,
            'reff_no'         => 'REFF-0001',
        ]);
    }

    public function test_deduct_with_insufficient_balance_fails_and_keeps_balance(): void
    {
        // ⭐ FASE 4 — saldo otorisasi = bucket `kode_gate`, bukan cache global.
        //   Mengatur `balance_cached` saja TIDAK mengurangi hak deduct.
        $this->card->forceFill(['balance_cached' => 1000])->save();
        DB::table('card_gate_balances')
            ->where('card_id', $this->card->id)
            ->where('kode_gate', 1)
            ->update(['prev_balance' => 1000, 'last_balance' => 1000, 'updated_at' => now()]);

        try {
            $this->service->deduct(
                ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-0002'],
                $this->ctx,
                (int) $this->terminal->id,
            );
            $this->fail('Harus gagal: saldo kurang.');
        } catch (\App\Exceptions\PrepaidBusinessException $e) {
            // ⭐ Kode 4099 — sama dengan vendor & device (patch T-7).
            $this->assertSame(4099, $e->ticketingCode);
        }

        $this->assertSame(1000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(0, DB::table('card_transactions')->where('transaction_type', 'deduct')->count());
    }

    public function test_deduct_is_idempotent_for_same_reff_no(): void
    {
        $fee = $this->expectedFee();

        $first = $this->service->deduct(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-SAME'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $second = $this->service->deduct(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-SAME'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame($first['balance_after'], $second['balance_after']);
        $this->assertSame(1, DB::table('card_transactions')->where('transaction_type', 'deduct')->count());
        $this->assertSame(100000 - $fee, (int) $this->card->fresh()->balance_cached);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Rollback — palang gagal ⇒ refund (2 baris)
    // ═══════════════════════════════════════════════════════════════════

    public function test_rollback_restores_balance_and_writes_refund_row(): void
    {
        $fee = $this->expectedFee();

        $this->service->deduct(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-RB-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(100000 - $fee, (int) $this->card->fresh()->balance_cached);

        $result = $this->service->rollback(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-RB-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        // ⭐ Saldo kembali penuh.
        $this->assertSame(100000, $result['balance_after']);
        $this->assertSame(100000, (int) $this->card->fresh()->balance_cached);

        // ⭐ 2 baris: deduct lalu refund (bukan 1 baris void).
        $this->assertSame(1, DB::table('card_transactions')->where('transaction_type', 'deduct')->count());
        $this->assertSame(1, DB::table('card_transactions')->where('transaction_type', 'refund')->count());
    }

    public function test_rollback_without_prior_deduct_fails(): void
    {
        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->rollback(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-NEVER'],
            $this->ctx,
            (int) $this->terminal->id,
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Sesi tercatat
    // ═══════════════════════════════════════════════════════════════════

    public function test_deduct_writes_card_session(): void
    {
        $fee = $this->expectedFee();

        $this->service->deduct(
            ['card_uid' => 'UID-GATE-0001', 'reff_no' => 'REFF-SES-0001', 'session_id' => 'SES-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertDatabaseHas('card_sessions', [
            'merchant_id'     => $this->merchant->id,
            'session_id'      => 'SES-GATE-0001',
            'card_id'         => $this->card->id,
            'initial_balance' => 100000,
            'last_balance'    => 100000 - $fee,
            'diff'            => -$fee,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Isolasi tenant
    // ═══════════════════════════════════════════════════════════════════

    public function test_card_from_other_tenant_is_not_found(): void
    {
        $other = Merchant::create(['code' => 'LAIN2', 'name' => 'Tenant 2', 'active' => true]);

        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-GATE-0001'],
            new PrepaidContext($other),
            (int) $this->terminal->id,
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. Fee dari gate_sectors → product_sectors → product_prices
    // ═══════════════════════════════════════════════════════════════════

    public function test_fee_comes_from_gate_sector_product_price(): void
    {
        // ⭐ Ubah harga produk → fee gate harus ikut berubah.
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();

        ProductPrice::query()
            ->where('product_id', $sector->product_id)
            ->update(['price' => 25000]);

        $result = $this->service->inquiry(
            ['card_uid' => 'UID-GATE-0001'],
            $this->ctx,
            (int) $this->terminal->id,
        );

        $this->assertSame(25000, $result['fee']);
    }

    public function test_terminal_without_gate_sector_has_no_fee(): void
    {
        // ⭐ `terminal_type_id` NOT NULL → pakai tipe Gate yang sama dgn pos-taman-kyai-langgeng-1-0051.
        $other = Terminal::create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => (int) $this->terminal->terminal_type_id,
            'terminal_code' => 'GATE-NO-SECTOR',
            'name' => 'Tanpa Sektor',
            'active' => true,
        ]);

        $this->expectException(\App\Exceptions\PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_uid' => 'UID-GATE-0001'],
            $this->ctx,
            (int) $other->id,
        );
    }
}
