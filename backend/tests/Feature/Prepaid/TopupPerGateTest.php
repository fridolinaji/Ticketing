<?php

namespace Tests\Feature\Prepaid;

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Services\Prepaid\PrepaidContext;
use App\Services\Prepaid\TopupService;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐ FASE 4 — `TopupService` 2 fase **per-gate**.
 *
 * Plan induk: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
 * §Fase 4 butir 4 & 5, §10.1 O1 (top-up wajib pilih wahana).
 *
 * Yang dikunci:
 *  1. ⭐ **Gate diikat saat inquiry** (fase 1) & **divalidasi ulang saat
 *     confirm** (fase 2) — `topup_intents.kode_gate`.
 *  2. ⭐ **Saldo masuk bucket gate**, bukan saldo global.
 *  3. ⭐ **Top-up generic tanpa pilihan gate ⇒ TOLAK** (O1) — bukan default.
 *  4. ⭐ **`topup_amount_items` = writer pertama** (4 kolom terisi).
 */
class TopupPerGateTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;
    private PrepaidContext $ctx;
    private TopupService $service;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();
        $this->ctx = new PrepaidContext($this->merchant, null, $this->terminal);
        $this->service = app(TopupService::class);

        $this->card = Card::create([
            'merchant_id'    => $this->merchant->id,
            'card_uid'       => 'UID-TOPUP-PER-GATE',
            'card_number'    => '6281000000007001',
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 0,
            'registered_at'  => now(),
        ]);
    }

    /**
     * Wahana kedua + `kode_gate` sendiri (7) — untuk uji isolasi & picker.
     */
    private function makeGate7(): ProductSector
    {
        $product = Product::create([
            'merchant_id'  => $this->merchant->id,
            'code'         => 'WHA-007',
            'name'         => 'Wahana 7',
            'product_type' => 'wahana',
            'active'       => true,
        ]);

        ProductPrice::create([
            'merchant_id'    => $this->merchant->id,
            'product_id'     => $product->id,
            'price_type'     => 'default',
            'price'          => 75000,
            'effective_from' => now()->subDay(),
            'effective_to'   => null,
        ]);

        return ProductSector::create([
            'merchant_id'  => $this->merchant->id,
            'product_id'   => $product->id,
            'kode_gate'    => 7,
            'quota_number' => 100,
            'sector_name'  => 'Sektor 7',
            'active'       => true,
        ]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Gate diikat saat inquiry
    // ═══════════════════════════════════════════════════════════════════

    public function test_inquiry_binds_gate_from_terminal_mapping(): void
    {
        $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            $this->ctx,
        );

        $this->assertDatabaseHas('topup_intents', [
            'card_id'   => $this->card->id,
            'kode_gate' => 1,
        ]);
    }

    public function test_inquiry_binds_explicit_kode_gate_when_terminal_is_multi_gate(): void
    {
        $sector7 = $this->makeGate7();

        // Terminal yang melayani 2 wahana ⇒ wajib pilih (O1).
        DB::table('gate_sectors')->insert([
            'merchant_id'       => $this->merchant->id,
            'terminal_id'       => $this->terminal->id,
            'product_sector_id' => $sector7->id,
            'quota_number'      => 100,
            'created_at'        => now(),
        ]);

        // ⭐ Tanpa pilihan ⇒ TOLAK (bukan default ke gate mana pun).
        try {
            $this->service->inquiry(
                ['card_number' => '6281000000007001', 'amount' => 50000],
                $this->ctx,
            );
            $this->fail('Harus gagal: top-up generic wajib pilih wahana (O1).');
        } catch (PrepaidBusinessException $e) {
            $this->assertStringContainsString('kode_gate', strtolower($e->getMessage()));
        }

        $this->assertSame(0, DB::table('topup_intents')->count());

        // ⭐ Dengan pilihan ⇒ terikat ke gate 7.
        $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000, 'kode_gate' => 7],
            $this->ctx,
        );

        $this->assertDatabaseHas('topup_intents', [
            'card_id'   => $this->card->id,
            'kode_gate' => 7,
        ]);
    }

    public function test_inquiry_on_terminal_without_mapping_is_rejected(): void
    {
        $other = Terminal::create([
            'merchant_id'      => $this->merchant->id,
            'terminal_type_id' => (int) $this->terminal->terminal_type_id,
            'terminal_code'    => 'LOKET-TANPA-MAPPING',
            'name'             => 'Loket Tanpa Mapping',
            'active'           => true,
        ]);

        $this->expectException(PrepaidBusinessException::class);

        $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            new PrepaidContext($this->merchant, null, $other),
        );
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Confirm — validasi ulang gate + kredit bucket
    // ═══════════════════════════════════════════════════════════════════

    public function test_confirm_credits_the_bound_gate_bucket_only(): void
    {
        $inquiry = $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            $this->ctx,
        );

        $result = $this->service->confirm(
            ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-PG-1'],
            $this->ctx,
        );

        // ⭐ Saldo masuk bucket gate 1.
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame('50000', $result['last_balance']);
    }

    public function test_confirm_revalidates_gate_and_rejects_when_sector_inactive(): void
    {
        $inquiry = $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            $this->ctx,
        );

        // ⭐ Gate dinonaktifkan setelah inquiry ⇒ confirm HARUS menolak
        //    (validasi ulang, bukan asal pakai binding lama).
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $sector->forceFill(['active' => false])->save();

        try {
            $this->service->confirm(
                ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-PG-2'],
                $this->ctx,
            );
            $this->fail('Harus gagal: gate tidak aktif lagi.');
        } catch (PrepaidBusinessException $e) {
            $this->assertStringContainsString('gate', strtolower($e->getMessage()));
        }

        // ⭐ Tidak ada saldo yang masuk.
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(0, DB::table('card_transactions')->count());
    }

    public function test_confirm_twice_does_not_double_credit(): void
    {
        $inquiry = $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            $this->ctx,
        );

        $payload = ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-PG-3'];

        $first  = $this->service->confirm($payload, $this->ctx);
        $second = $this->service->confirm($payload, $this->ctx);

        $this->assertSame($first['last_balance'], $second['last_balance']);
        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 1));
        $this->assertSame(1, DB::table('card_transactions')->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. `topup_amount_items` — writer pertama (4 kolom)
    // ═══════════════════════════════════════════════════════════════════

    public function test_confirm_writes_topup_amount_items_row(): void
    {
        $inquiry = $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000],
            $this->ctx,
        );

        $this->service->confirm(
            ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-PG-4'],
            $this->ctx,
        );

        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();

        $this->assertDatabaseHas('topup_amount_items', [
            'product_sector_id' => $sector->id,
            'kode_gate'         => 1,
            'amount'            => 50000,
            'quota_after'       => 100,
        ]);

        $this->assertSame(1, DB::table('topup_amount_items')->count());
    }

    public function test_topup_amount_items_records_the_chosen_gate(): void
    {
        $sector7 = $this->makeGate7();

        $inquiry = $this->service->inquiry(
            ['card_number' => '6281000000007001', 'amount' => 50000, 'kode_gate' => 7],
            $this->ctx,
        );

        $this->service->confirm(
            ['approval_code' => $inquiry['approval_code'], 'reff_no' => 'REFF-TOPUP-PG-5'],
            $this->ctx,
        );

        $this->assertDatabaseHas('topup_amount_items', [
            'product_sector_id' => $sector7->id,
            'kode_gate'         => 7,
            'amount'            => 50000,
        ]);

        $this->assertSame(50000, CardGateBalance::balanceOf((int) $this->card->id, 7));
        $this->assertSame(0, CardGateBalance::balanceOf((int) $this->card->id, 1));
    }
}
