<?php

namespace Tests\Feature\Sync;

use App\Models\Card;
use App\Models\CardTransaction;
use App\Models\DeviceSyncBatch;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Services\Prepaid\CardLedger;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ API sinkronisasi device — FASE F3.
 *
 * Aturan yang diuji:
 *  1. **Master data** untuk gate offline: daftar gate (kodeGate + nameGate +
 *     kuota master + harga), produk, terminal.
 *  2. **Antrean offline** 4 tipe: topup / sale / refund / close_cashier.
 *  3. ⭐ **Idempotensi level batch** — `batch_ref` sama tidak diproses 2×.
 *  4. ⭐ **Idempotensi level item** — `reff_no` sama (bahkan di batch berbeda)
 *     tidak recounted.
 *  5. Error bisnis = **HTTP 200** + `response.code` (bukan 4xx).
 */
class SyncApiTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private Card $card;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->terminal = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->firstOrFail();

        $this->card = Card::create([
            'merchant_id'    => $this->merchant->id,
            'card_uid'       => 'SYNCUID0001',
            'card_number'    => '6281000000000099',
            'reg_db'         => 'SYNC1',
            'bank_type'      => 1,
            'card_type'      => 1,
            'deposit_amount' => 0,
            'card_expirity'  => now()->addYear()->format('Y-m-d'),
            'ticket_expirity'=> now()->addYear()->format('Y-m-d'),
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 0,
            'registered_at'  => now(),
        ]);
    }

    // ───────────────────────── master data ─────────────────────────
    public function test_master_returns_gates_products_and_terminals(): void
    {
        $body = $this->syncPost('/api/v1/sync/master', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()
            ->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);

        $data = $body['data'];
        foreach (['gates', 'products', 'terminals'] as $k) {
            $this->assertArrayHasKey($k, $data);
            $this->assertIsArray($data[$k]);
        }

        $this->assertNotEmpty($data['gates']);
        $this->assertNotEmpty($data['products']);
        $this->assertNotEmpty($data['terminals']);
    }

    public function test_master_gate_entry_has_kode_gate_name_quota_and_price(): void
    {
        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $sector->forceFill([
            'kode_gate'   => 7,
            'sector_name' => 'Wahana K Inaugurasi',
            'quota_number'=> 25,
        ])->save();

        $body = $this->syncPost('/api/v1/sync/master', ['mid' => 'taman-kyai-langgeng'])
            ->assertOk()
            ->json();

        $gate = collect($body['data']['gates'])->firstWhere('kodeGate', 7);

        $this->assertNotNull($gate, 'gate dengan kodeGate 7 harus ada');
        $this->assertSame('Wahana K Inaugurasi', $gate['nameGate']);
        $this->assertSame(25, $gate['quantity']);
        $this->assertIsInt($gate['price']);
        $this->assertIsString($gate['productCode']);
    }

    public function test_master_scoped_to_terminal_only_returns_assigned_gates(): void
    {
        // Gate sector tambahan yang TIDAK ditugaskan ke pos-taman-kyai-langgeng-1-0051
        $product = Product::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $other = ProductSector::create([
            'merchant_id'  => $this->merchant->id,
            'product_id'   => $product->id,
            'kode_gate'    => 99,
            'quota_number' => 5,
            'sector_name'  => 'Gerbang Lain',
            'active'       => true,
        ]);

        // ⭐ P0-6 — endpoint sinkron kini WAJIB device token. Dengan token,
        //   terminal diturunkan otomatis dari kredensial device; `tid` kosong
        //   berarti "semua gate milik device itu" (mode unscoped, masih sah).
        $all = $this->syncPost('/api/v1/sync/master', ['mid' => 'taman-kyai-langgeng', 'tid' => ''])->json('data.gates');
        $this->assertContains(99, array_column($all, 'kodeGate'));

        $scoped = $this->syncPost('/api/v1/sync/master', ['mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051'])->json('data.gates');

        $this->assertNotEmpty($scoped, 'gate yang ditugaskan ke pos-taman-kyai-langgeng-1-0051 harus muncul');
        $this->assertNotContains(99, array_column($scoped, 'kodeGate'), 'gate yang tidak ditugaskan tidak boleh muncul');

        // ⭐ P0-6 — tanpa device token ⇒ DITOLAK (sebelumnya route ini terbuka).
        $unauth = $this->postJson('/api/v1/sync/master', ['mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051']);
        $this->assertSame(401, $unauth->status(), 'sinkron tanpa device token harus ditolak');
    }

    // ───────────────────────── batch offline ─────────────────────────
    public function test_batch_applies_topup_item(): void
    {
        $body = $this->syncPost('/api/v1/sync/batch', [
            'mid'       => 'taman-kyai-langgeng',
            'tid'       => 'pos-taman-kyai-langgeng-1-0051',
            'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-001',
            'items'     => [
                ['type' => 'topup', 'card_number' => '6281000000000099', 'amount' => 50000, 'reff_no' => 'SYNC-TOP-1', 'kode_gate' => 1],
            ],
        ])->assertOk()->json();

        $this->assertSame(TicketingCode::NO_ERROR, $body['response']['code']);
        $this->assertSame('applied', $body['data']['status']);
        $this->assertSame(1, $body['data']['accepted']);
        $this->assertSame(0, $body['data']['rejected']);

        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, CardTransaction::where('transaction_type', 'topup')->count());
        $this->assertSame(1, DeviceSyncBatch::count());
    }

    public function test_batch_sale_decreases_balance(): void
    {
        $this->seedBalance(100000);

        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-SALE',
            'items' => [
                ['type' => 'sale', 'card_number' => '6281000000000099', 'amount' => 30000, 'reff_no' => 'SYNC-SALE-1', 'kode_gate' => 1],
            ],
        ])->assertOk();

        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_batch_refund_increases_balance(): void
    {
        $this->seedBalance(50000);

        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-REF',
            'items' => [
                ['type' => 'refund', 'card_number' => '6281000000000099', 'amount' => 20000, 'reff_no' => 'SYNC-REF-1', 'kode_gate' => 1],
            ],
        ])->assertOk();

        $this->assertSame(70000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_batch_close_cashier_does_not_touch_card_balance(): void
    {
        $this->seedBalance(50000);

        $body = $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-CLOSE',
            'items' => [
                ['type' => 'close_cashier', 'amount' => 150000, 'reff_no' => 'SYNC-CLOSE-1'],
            ],
        ])->assertOk()->json();

        $this->assertSame('applied', $body['data']['status']);
        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached, 'tutup kasir tidak boleh mengubah saldo kartu');

        // ⭐ Tutup kasir TIDAK punya kartu → tidak boleh masuk `card_transactions`
        //    (kolom `card_id` di skema ACC = NOT NULL).
        $this->assertSame(0, CardTransaction::where('transaction_type', 'close_cashier')->count());
        $this->assertSame(0, CardTransaction::whereNull('card_id')->count());
    }

    /**
     * ⭐ Tipe antrean device dipetakan ke tipe ledger yang SAH di skema ACC:
     *   sale → deduct, topup → topup, refund → refund.
     * Tipe antrean aslinya tetap ada di `idempotency_key`.
     */
    public function test_queue_type_is_mapped_to_valid_ledger_type(): void
    {
        $this->seedBalance(100000);

        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-MAP',
            'items' => [
                ['type' => 'sale', 'card_number' => '6281000000000099', 'amount' => 10000, 'reff_no' => 'MAP-SALE', 'kode_gate' => 1],
                ['type' => 'refund', 'card_number' => '6281000000000099', 'amount' => 5000, 'reff_no' => 'MAP-REF', 'kode_gate' => 1],
            ],
        ])->assertOk();

        // ⭐ Key idempotensi = TURUNAN gate (`gate:{kodeGate}:{sha256(raw)}`),
        //   supaya tipe antrean tetap terbaca lewat raw key yang di-hash.
        $sale = CardTransaction::query()
            ->where('idempotency_key', CardLedger::scopedIdempotencyKey('sale:MAP-SALE', 1))
            ->first();
        $this->assertNotNull($sale, 'idempotency_key harus memakai tipe antrean');
        $this->assertSame('deduct', $sale->transaction_type, 'sale dipetakan ke deduct');
        $this->assertSame(-10000, $sale->diff);
        $this->assertSame(1, (int) $sale->kode_gate);

        $refund = CardTransaction::query()
            ->where('idempotency_key', CardLedger::scopedIdempotencyKey('refund:MAP-REF', 1))
            ->first();
        $this->assertNotNull($refund);
        $this->assertSame('refund', $refund->transaction_type);
        $this->assertSame(5000, $refund->diff);
    }

    // ───────────────────────── idempotensi ─────────────────────────
    public function test_same_batch_ref_is_not_applied_twice(): void
    {
        $payload = [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-IDEM',
            'items' => [
                ['type' => 'topup', 'card_number' => '6281000000000099', 'amount' => 50000, 'reff_no' => 'SYNC-IDEM-1', 'kode_gate' => 1],
            ],
        ];

        $first  = $this->syncPost('/api/v1/sync/batch', $payload)->assertOk()->json('data');
        $second = $this->syncPost('/api/v1/sync/batch', $payload)->assertOk()->json('data');

        $this->assertSame($first['status'], $second['status']);
        $this->assertSame(1, $first['accepted']);

        // ⭐ saldo hanya bertambah SATU kali & hanya 1 batch tersimpan
        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, DeviceSyncBatch::count());
        $this->assertSame(1, CardTransaction::count());
    }

    public function test_same_reff_no_in_different_batch_is_not_recounted(): void
    {
        $item = ['type' => 'topup', 'card_number' => '6281000000000099', 'amount' => 50000, 'reff_no' => 'SYNC-SAME-REFF', 'kode_gate' => 1];

        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-A', 'items' => [$item],
        ])->assertOk();

        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-B', 'items' => [$item],
        ])->assertOk();

        // ⭐ idempotensi level ITEM: reff_no sama tidak boleh menambah saldo lagi
        $this->assertSame(50000, (int) $this->card->fresh()->balance_cached);
        $this->assertSame(1, CardTransaction::count());
        $this->assertSame(2, DeviceSyncBatch::count());
    }

    // ───────────────────────── error handling ─────────────────────────
    public function test_batch_without_batch_ref_is_business_error_http_200(): void
    {
        $res = $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'items' => [],
        ]);

        $res->assertOk();
        $this->assertNotSame(TicketingCode::NO_ERROR, $res->json('response.code'));
        $this->assertSame(0, DeviceSyncBatch::count());
    }

    public function test_unknown_card_item_is_rejected_but_batch_is_partial(): void
    {
        $body = $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-MIX',
            'items' => [
                ['type' => 'topup', 'card_number' => '6281000000000099', 'amount' => 10000, 'reff_no' => 'SYNC-OK-1', 'kode_gate' => 1],
                ['type' => 'topup', 'card_number' => '0000000000000000', 'amount' => 10000, 'reff_no' => 'SYNC-BAD-1'],
            ],
        ])->assertOk()->json();

        $this->assertSame('partial', $body['data']['status']);
        $this->assertSame(1, $body['data']['accepted']);
        $this->assertSame(1, $body['data']['rejected']);

        $codes = array_column($body['data']['results'], 'code');
        $this->assertContains(TicketingCode::ERROR_CARD_NOT_FOUND, $codes);

        // item yang sukses tetap diterapkan
        $this->assertSame(10000, (int) $this->card->fresh()->balance_cached);
    }

    public function test_unknown_item_type_is_rejected(): void
    {
        $body = $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-BADTYPE',
            'items' => [
                ['type' => 'ngawur', 'card_number' => '6281000000000099', 'amount' => 1000, 'reff_no' => 'SYNC-X-1', 'kode_gate' => 1],
            ],
        ])->assertOk()->json();

        $this->assertSame('rejected', $body['data']['status']);
        $this->assertSame(0, (int) $this->card->fresh()->balance_cached);
    }

    // ───────────────────────── status ─────────────────────────
    public function test_status_lists_batches_of_device(): void
    {
        $this->syncPost('/api/v1/sync/batch', [
            'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051', 'device_id' => 'DEV01',
            'batch_ref' => 'DEV01-ST-1',
            'items' => [
                ['type' => 'topup', 'card_number' => '6281000000000099', 'amount' => 1000, 'reff_no' => 'SYNC-ST-1', 'kode_gate' => 1],
            ],
        ])->assertOk();

        $body = $this->syncPost('/api/v1/sync/status', [
            'mid' => 'taman-kyai-langgeng', 'device_id' => 'DEV01',
        ])->assertOk()->json();

        $this->assertCount(1, $body['data']['batches']);
        $this->assertSame('DEV01-ST-1', $body['data']['batches'][0]['batch_ref']);
        $this->assertSame('applied', $body['data']['batches'][0]['status']);
    }

    // ───────────────────────── helper ─────────────────────────
    private function seedBalance(int $amount): void
    {
        $this->card->forceFill(['balance_cached' => $amount])->save();

        CardTransaction::create([
            'merchant_id'     => $this->merchant->id,
            'card_id'         => $this->card->id,
            'transaction_type'=> 'adjustment',
            'amount'          => $amount,
            'prev_balance'    => 0,
            'last_balance'    => $amount,
            'diff'            => $amount,
            'created_at'      => now(),
        ]);

        \Illuminate\Support\Facades\DB::table('card_balances')->updateOrInsert(
            ['card_id' => $this->card->id],
            ['prev_balance' => 0, 'last_balance' => $amount, 'diff' => $amount, 'updated_at' => now()]
        );
    }

    /**
     * ⭐ P0-6 — Helper request sinkron yang **wajib** membawa kredensial device.
     *
     * ⭐ Sebelumnya route `api/v1/sync/*` tidak punya middleware sama sekali
     *   ⇒ master data bocor & batch bisa disuntik. Sekarang route itu
     *   memakai `device.auth` ⇒ test WAJIB mengirim:
     *   - `debug_token` (device token, sama seperti API gate/prepaid) ✓
     *   - `tid` (kode terminal) ✓
     */
    private function syncPost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'tid' => 'pos-taman-kyai-langgeng-1-0051',
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }
}
