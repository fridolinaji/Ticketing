<?php

namespace Database\Seeders;

use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use Illuminate\Database\Seeder;

/**
 * ⭐ Seeder katalog produk (master wahana).
 *
 * ⭐ CATATAN PENTING: daftar LENGKAP 39 produk milik klien tidak tersedia
 *   di repo maupun di APK (katalog berasal dari server existing).
 *   Seeder ini mengisi 6 KATEGORI + produk contoh yang sudah terdokumentasi
 *   di `Annex-Teknis-Internal.md` §3.
 *
 * ⭐ Untuk data lengkap: klien export CSV dari sistem lama, lalu upload via
 *   `POST /admin/products/import` (lihat ProductImportService).
 *
 * ⭐ Harga = INTEGER rupiah. `product_prices.price_type`:
 *   regular · weekday · weekend · high_season · special
 */
class ProductCatalogSeeder extends Seeder
{
    /** ⭐ 6 kategori existing (jumlah produk di kurung) */
    private const CATEGORIES = [
        ['code' => 'bundle', 'name' => 'Bundle', 'sort_order' => 1, 'count' => 17],
        ['code' => 'wahana', 'name' => 'Wahana', 'sort_order' => 2, 'count' => 12],
        ['code' => 'wahana_tambahan', 'name' => 'Wahana Tambahan', 'sort_order' => 3, 'count' => 6],
        ['code' => 'event', 'name' => 'Event', 'sort_order' => 4, 'count' => 2],
        ['code' => 'deposit', 'name' => 'Deposit', 'sort_order' => 5, 'count' => 1],
        ['code' => 'ticket', 'name' => 'Ticket', 'sort_order' => 6, 'count' => 1],
    ];

    /**
     * ⭐ Produk contoh — harga dari `Annex-Teknis-Internal.md` §3.
     *   price_type => [harga, ...]
     */
    private const PRODUCTS = [
        [
            'code' => 'WHA-DRAGON-ROLLER', 'name' => 'DRAGON ROLLER COASTER', 'category' => 'wahana',
            'product_type' => 'ticket', 'prices' => ['default' => 10000, 'weekday' => 10000, 'weekend' => 10000],
            'duration_minutes' => 10, 'kode_gate' => 3, 'quota_number' => 50, 'sector_name' => 'Sektor 3',
        ],
        [
            'code' => 'WHA-HUTAN-JATI', 'name' => 'HUTAN JATI OFFROAD', 'category' => 'wahana',
            'product_type' => 'ticket', 'prices' => ['default' => 50000],
            'duration_minutes' => 15, 'kode_gate' => 4, 'quota_number' => 20, 'sector_name' => 'Sektor 4',
        ],
        [
            'code' => 'WHA-WATER-BOOM', 'name' => 'WATER BOOM', 'category' => 'wahana',
            'product_type' => 'ticket', 'prices' => ['default' => 25000],
            'duration_minutes' => 10, 'kode_gate' => 5, 'quota_number' => 40, 'sector_name' => 'Sektor 5',
        ],
        [
            'code' => 'WHA-ANJUNGAN', 'name' => 'ANJUNGAN DIRGANTARA', 'category' => 'wahana_tambahan',
            'product_type' => 'ticket', 'prices' => ['default' => 15000],
            'duration_minutes' => 8, 'kode_gate' => 6, 'quota_number' => 30, 'sector_name' => 'Sektor 6',
        ],
        [
            'code' => 'WHA-KERETA-MINI', 'name' => 'KERETA MINI', 'category' => 'wahana_tambahan',
            'product_type' => 'ticket', 'prices' => ['default' => 20000],
            'duration_minutes' => 8, 'kode_gate' => 7, 'quota_number' => 30, 'sector_name' => 'Sektor 7',
        ],
        [
            'code' => 'BUNDLE-TERUSAN', 'name' => 'PAKET TERUSAN', 'category' => 'bundle',
            'product_type' => 'bundle', 'prices' => ['default' => 75000],
        ],
        [
            'code' => 'BUNDLE-PREMIUM', 'name' => 'PAKET PREMIUM', 'category' => 'bundle',
            'product_type' => 'bundle', 'prices' => ['default' => 125000],
        ],
        [
            'code' => 'TICKET-MASUK-TKL', 'name' => 'TIKET MASUK TKL', 'category' => 'ticket',
            'product_type' => 'ticket', 'prices' => ['default' => 35000, 'weekday' => 30000, 'weekend' => 35000],
        ],
        [
            'code' => 'DEPOSIT-KARTU-TKL', 'name' => 'Kartu Deposit TKL Ecopark', 'category' => 'deposit',
            'product_type' => 'deposit', 'prices' => ['default' => 50000], 'rental_deposit' => 50000,
        ],
    ];

    public function run(): void
    {
        $merchant = Merchant::query()->where('code', 'taman-kyai-langgeng')->first();

        if ($merchant === null) {
            $this->command?->warn('Merchant taman-kyai-langgeng belum ada — jalankan ReferenceDataSeeder dulu.');

            return;
        }

        $categories = [];

        foreach (self::CATEGORIES as $category) {
            $categories[$category['code']] = ProductCategory::updateOrCreate(
                ['merchant_id' => $merchant->id, 'code' => $category['code']],
                [
                    'name'       => $category['name'],
                    'sort_order' => $category['sort_order'],
                ]
            );
        }

        foreach (self::PRODUCTS as $row) {
            $category = $categories[$row['category']] ?? null;

            if ($category === null) {
                continue;
            }

            $default = $row['prices']['default'] ?? array_values($row['prices'])[0];

            $product = Product::updateOrCreate(
                ['merchant_id' => $merchant->id, 'code' => $row['code']],
                [
                    'category_id'      => $category->id,
                    'name'             => $row['name'],
                    'product_type'     => $row['product_type'] ?? $row['category'],
                    'price'            => $default,
                    'rental_deposit'   => $row['rental_deposit'] ?? 0,
                    'duration_minutes' => $row['duration_minutes'] ?? null,
                    'active'           => true,
                ]
            );

            foreach ($row['prices'] as $priceType => $price) {
                ProductPrice::updateOrCreate(
                    [
                        'merchant_id' => $merchant->id,
                        'product_id'  => $product->id,
                        'price_type'  => $priceType,
                    ],
                    [
                        'price'          => $price,
                        'effective_from' => now()->toDateString(),
                        'effective_to'   => null,
                    ]
                );
            }

            if (isset($row['kode_gate'])) {
                // ⭐ UNIQUE (merchant_id, kode_gate) — 1 gate = 1 wahana.
                ProductSector::updateOrCreate(
                    [
                        'merchant_id' => $merchant->id,
                        'kode_gate'   => $row['kode_gate'],
                    ],
                    [
                        // ⭐ product_id WAJIB diisi (NOT NULL) — ini relasi
                        //   sektor -> produk.
                        'product_id'   => $product->id,
                        'quota_number' => $row['quota_number'] ?? 0,
                        'sector_name'  => $row['sector_name'] ?? null,
                        'active'       => true,
                    ]
                );
            }
        }

        $this->command?->info(sprintf(
            'Katalog produk: %d kategori, %d produk contoh (kategori existing = %d produk).',
            count(self::CATEGORIES),
            count(self::PRODUCTS),
            array_sum(array_column(self::CATEGORIES, 'count')),
        ));
    }
}
