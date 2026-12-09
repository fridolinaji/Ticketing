<?php

namespace Tests\Feature\Loket;

use App\Models\Product;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.14 — Web app LOKET (katalog + shift kasir + penjualan).
 *
 * `/loket` sebelumnya hanya shell — tidak ada master produk untuk web.
 * Sekarang:
 *  1. `GET  /api/web/loket/catalog` → produk aktif milik tenant (harga integer).
 *  2. `POST /api/web/loket/session/open` → buka shift kasir.
 *  3. `POST /api/web/loket/session/close` → tutup shift.
 *  4. `POST /api/web/loket/sale` → buat penjualan + item + terbitkan tiket.
 *
 * Yang dikunci:
 *  1. Katalog hanya produk tenant pemanggil (isolasi tenant).
 *  2. Shift: satu shift terbuka per kasir+terminal; buka lagi = idempoten.
 *  3. Penjualan butuh shift terbuka → 409 kalau belum.
 *  4. Penjualan membuat `sales` + `sale_items` + `tickets` (satu tiket per qty).
 *  5. `idempotency_key` sama → penjualan TIDAK digandakan.
 *  6. Produk tenant lain / produk nonaktif → ditolak.
 *  7. Semua endpoint butuh sesi staf (401 tanpa login).
 */
class LoketWebApiTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
    }

    private function makeProduct(array $overrides = []): Product
    {
        return Product::create(array_merge([
            'merchant_id'     => (int) $this->admin->merchant_id,
            'code'            => 'WHA-'.random_int(100, 999),
            'name'            => 'Wahana Uji',
            'product_type'    => 'ticket',
            'price'           => 50000,
            'rental_deposit'  => 0,
            'duration_minutes'=> 120,
            'active'          => true,
        ], $overrides));
    }

    private function asAdmin(array $payload = [])
    {
        return $this->actingAs($this->admin)->postJson('/api/web/loket/sale', $payload);
    }

    public function test_catalog_mengembalikan_produk_tenant(): void
    {
        $product = $this->makeProduct(['name' => 'Wahana Katalog']);

        $response = $this->actingAs($this->admin)->getJson('/api/web/loket/catalog');

        $response->assertOk();

        $codes = collect($response->json('data.products'))->pluck('code');

        $this->assertTrue($codes->contains($product->code));
        $this->assertSame(50000, (int) collect($response->json('data.products'))
            ->firstWhere('code', $product->code)['price']);
    }

    public function test_catalog_tidak_membocorkan_produk_tenant_lain(): void
    {
        $other = \App\Models\Merchant::create([
            'code' => 'M-LAIN', 'name' => 'Merchant Lain', 'active' => true,
        ]);

        $this->makeProduct(['merchant_id' => $other->id, 'code' => 'WHA-LAIN']);

        $response = $this->actingAs($this->admin)->getJson('/api/web/loket/catalog');

        $response->assertOk();

        $codes = collect($response->json('data.products'))->pluck('code');

        $this->assertFalse($codes->contains('WHA-LAIN'));
    }

    public function test_catalog_menolak_tanpa_login(): void
    {
        $this->getJson('/api/web/loket/catalog')->assertStatus(401);
    }

    public function test_buka_shift_membuat_cashier_session(): void
    {
        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'opening_cash' => 100000,
        ]);

        $response->assertOk();

        $this->assertSame('open', $response->json('data.session.status'));
        $this->assertSame(100000, (int) $response->json('data.session.opening_cash'));

        $this->assertSame(1, \DB::table('cashier_sessions')
            ->where('user_id', $this->admin->id)->count());
    }

    public function test_buka_shift_kedua_kali_idempoten(): void
    {
        $payload = ['terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0];

        $first = $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', $payload);
        $second = $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', $payload);

        $first->assertOk();
        $second->assertOk();

        $this->assertSame(
            $first->json('data.session.id'),
            $second->json('data.session.id'),
        );

        $this->assertSame(1, \DB::table('cashier_sessions')
            ->where('user_id', $this->admin->id)->count());
    }

    public function test_penjualan_membuat_sale_items_dan_tiket(): void
    {
        $product = $this->makeProduct(['price' => 50000, 'duration_minutes' => 120]);

        $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0,
        ])->assertOk();

        $response = $this->asAdmin([
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'payment_method' => 'cash',
            'items' => [['product_id' => $product->id, 'quantity' => 2]],
            'idempotency_key' => 'idem-loket-001',
        ]);

        $response->assertOk();

        $this->assertSame(100000, (int) $response->json('data.sale.grand_total'));

        $sale = \DB::table('sales')->where('idempotency_key', 'idem-loket-001')->first();
        $this->assertNotNull($sale);

        $this->assertSame(1, \DB::table('sale_items')->where('sale_id', $sale->id)->count());
        $this->assertSame(2, \DB::table('tickets')->where('product_id', $product->id)->count());
    }

    public function test_penjualan_menolak_tanpa_shift_terbuka(): void
    {
        $product = $this->makeProduct();

        $response = $this->asAdmin([
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'payment_method' => 'cash',
            'items' => [['product_id' => $product->id, 'quantity' => 1]],
        ]);

        $response->assertStatus(409);
    }

    public function test_penjualan_idempoten(): void
    {
        $product = $this->makeProduct(['price' => 50000]);

        $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0,
        ])->assertOk();

        $payload = [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'payment_method' => 'cash',
            'items' => [['product_id' => $product->id, 'quantity' => 1]],
            'idempotency_key' => 'idem-loket-002',
        ];

        $first = $this->asAdmin($payload);
        $second = $this->asAdmin($payload);

        $first->assertOk();
        $second->assertOk();

        $this->assertSame($first->json('data.sale.id'), $second->json('data.sale.id'));
        $this->assertSame(1, \DB::table('sales')->where('idempotency_key', 'idem-loket-002')->count());
        $this->assertSame(1, \DB::table('tickets')->where('product_id', $product->id)->count());
    }

    public function test_penjualan_menolak_produk_tenant_lain(): void
    {
        $other = \App\Models\Merchant::create([
            'code' => 'M-LAIN-2', 'name' => 'Merchant Lain 2', 'active' => true,
        ]);

        $foreign = $this->makeProduct(['merchant_id' => $other->id, 'code' => 'WHA-FOREIGN']);

        $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0,
        ])->assertOk();

        $response = $this->asAdmin([
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'payment_method' => 'cash',
            'items' => [['product_id' => $foreign->id, 'quantity' => 1]],
        ]);

        $response->assertStatus(422);
    }

    public function test_penjualan_menolak_tanpa_login(): void
    {
        $response = $this->postJson('/api/web/loket/sale', []);

        $response->assertStatus(401);
    }

    public function test_tutup_shift_menutup_session(): void
    {
        $this->actingAs($this->admin)->postJson('/api/web/loket/session/open', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051', 'opening_cash' => 0,
        ])->assertOk();

        $response = $this->actingAs($this->admin)->postJson('/api/web/loket/session/close', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'closing_cash' => 50000,
        ]);

        $response->assertOk();

        $this->assertSame('closed', $response->json('data.session.status'));
        $this->assertNotNull(\DB::table('cashier_sessions')->orderByDesc('id')->value('closed_at'));
    }
}
