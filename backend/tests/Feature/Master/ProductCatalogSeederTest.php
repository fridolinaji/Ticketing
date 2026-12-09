<?php

namespace Tests\Feature\Master;

use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use Database\Seeders\ProductCatalogSeeder;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Seeder katalog produk — 6 kategori existing + produk contoh.
 *
 * ⭐ Dicek:
 *  1. 6 kategori dengan code & nama yang PERSIS sama dengan existing
 *  2. Harga per musim (weekday/weekend) untuk TIKET MASUK TKL
 *  3. Idempoten — seeder dua kali tidak menggandakan data
 *  4. product_sectors punya kode_gate unik per merchant (CHECK/UNIQUE DB)
 */
class ProductCatalogSeederTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    public function test_seeds_six_existing_categories(): void
    {
        $this->seed(ProductCatalogSeeder::class);

        $categories = ProductCategory::where('merchant_id', $this->merchant->id)
            ->orderBy('sort_order')
            ->pluck('name')
            ->all();

        $this->assertSame(
            ['Bundle', 'Wahana', 'Wahana Tambahan', 'Event', 'Deposit', 'Ticket'],
            $categories
        );
    }

    public function test_seeds_known_products_with_seasonal_prices(): void
    {
        $this->seed(ProductCatalogSeeder::class);

        $ticket = Product::where('code', 'TICKET-MASUK-TKL')->firstOrFail();

        $prices = ProductPrice::where('product_id', $ticket->id)
            ->pluck('price', 'price_type')
            ->all();

        // ⭐ Dari Annex §3: weekday 30.000 / weekend 35.000
        $this->assertSame(30000, $prices['weekday']);
        $this->assertSame(35000, $prices['weekend']);
    }

    public function test_seeder_is_idempotent(): void
    {
        $this->seed(ProductCatalogSeeder::class);

        $products = Product::where('merchant_id', $this->merchant->id)->count();
        $prices = ProductPrice::count();
        $sectors = ProductSector::count();

        $this->seed(ProductCatalogSeeder::class);

        $this->assertSame($products, Product::where('merchant_id', $this->merchant->id)->count());
        $this->assertSame($prices, ProductPrice::count());
        $this->assertSame($sectors, ProductSector::count());
    }

    public function test_kode_gate_is_unique_per_merchant(): void
    {
        $this->seed(ProductCatalogSeeder::class);

        $codes = ProductSector::where('merchant_id', $this->merchant->id)->pluck('kode_gate');

        $this->assertSame(
            $codes->count(),
            $codes->unique()->count(),
            'kode_gate harus unik per merchant (constraint DB product_sectors_merchant_id_kode_gate_key).'
        );
    }

    public function test_product_type_matches_database_vocabulary(): void
    {
        $this->seed(ProductCatalogSeeder::class);

        $allowed = \App\Services\Master\ProductImportService::ALLOWED_PRODUCT_TYPES;

        foreach (Product::where('merchant_id', $this->merchant->id)->get() as $product) {
            $this->assertContains(
                $product->product_type,
                $allowed,
                "product_type produk {$product->code} di luar vocabulary DB."
            );
        }
    }
}
