<?php

namespace Tests\Feature\Master;

use App\Models\Merchant;
use App\Models\Product;
use App\Models\Role;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Services\Master\ProductImportService;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.1 — Import katalog produk (CSV).
 *
 * Yang dijaga:
 *  1. CSV valid → produk + harga musim + sektor dibuat
 *  2. Import IDEMPOTEN (ulang → update, jumlah tidak bertambah)
 *  3. Baris invalid → error PER BARIS, baris lain tetap masuk
 *  4. `dry_run` → TIDAK ada yang ditulis
 *  5. Harga pecahan ditolak (uang = integer rupiah)
 *  6. Kategori baru dibuat otomatis
 *  7. Route HTTP butuh auth + permission
 */
class ProductImportTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private ProductImportService $service;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
        $this->service = new ProductImportService;
    }

    private function csv(array $rows): string
    {
        $header = 'code,name,category,product_type,price,price_weekday,price_weekend,rental_deposit,duration_minutes,kode_gate,quota_number,sector_name,active';

        return $header."\n".implode("\n", array_map(
            fn (array $r) => implode(',', array_map(fn ($v) => (string) $v, $r)),
            $rows
        ))."\n";
    }

    // ─────────────────────────────────────────────────────────

    public function test_valid_csv_creates_product_prices_and_sector(): void
    {
        $csv = $this->csv([
            ['WHA-X', 'DRAGON ROLLER COASTER', 'Wahana', 'ticket', 10000, 10000, 15000, 0, 10, 3, 50, 'Sektor 3', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $result['created'], 'errors='.json_encode($result));
        $this->assertSame(0, $result['updated'], 'errors='.json_encode($result));
        $this->assertSame([], $result['errors'], 'errors='.json_encode($result));

        $product = Product::where('code', 'WHA-X')->firstOrFail();
        $this->assertSame('DRAGON ROLLER COASTER', $product->name);
        $this->assertSame(10000, $product->price);

        // ⭐ Harga per musim
        $prices = ProductPrice::where('product_id', $product->id)
            ->pluck('price', 'price_type')
            ->all();

        $this->assertSame(['default' => 10000, 'weekday' => 10000, 'weekend' => 15000], $prices);

        // ⭐ Sektor / kuota master
        $sector = ProductSector::where('product_id', $product->id)->firstOrFail();
        $this->assertSame(3, $sector->kode_gate);
        $this->assertSame(50, $sector->quota_number);
    }

    public function test_import_is_idempotent(): void
    {
        $csv = $this->csv([
            ['WHA-Y', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'Sektor 5', 1],
        ]);

        $first = $this->service->importCsv($csv, $this->merchant);
        $second = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $first['created']);
        $this->assertSame(0, $second['created']);
        $this->assertSame(1, $second['updated']);
        $this->assertSame(1, Product::where('code', 'WHA-Y')->count());
        $this->assertSame(1, ProductPrice::where('price_type', 'default')
            ->where('price', 25000)->count());
    }

    public function test_invalid_row_is_reported_per_row_and_others_still_imported(): void
    {
        $csv = $this->csv([
            ['WHA-OK', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'Sektor 5', 1],
            ['', 'KODE KOSONG', 'Wahana', 'ticket', 10000, '', '', 0, 5, 1, 10, 'S1', 1],
            ['WHA-BAD', 'HARGA PECAHAN', 'Wahana', 'ticket', '10000.50', '', '', 0, 5, 1, 10, 'S1', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(3, $result['total_rows']);
        $this->assertSame(1, $result['created']);
        $this->assertSame(2, $result['skipped']);
        $this->assertCount(2, $result['errors']);

        // ⭐ Nomor baris harus menunjuk baris yang benar (header = baris 1)
        $this->assertSame(3, $result['errors'][0]['row']);
        $this->assertSame(4, $result['errors'][1]['row']);

        $this->assertSame(1, Product::where('code', 'WHA-OK')->count());
        $this->assertSame(0, Product::where('code', 'WHA-BAD')->count());
    }

    public function test_fractional_price_is_rejected(): void
    {
        $csv = $this->csv([
            ['WHA-FRAC', 'HARGA PECAHAN', 'Wahana', 'ticket', '1500.75', '', '', 0, 5, 1, 10, 'S1', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(0, $result['created']);
        $this->assertCount(1, $result['errors']);
        $this->assertStringContainsString('bulat', $result['errors'][0]['message']);
    }

    public function test_dry_run_does_not_write_anything(): void
    {
        $csv = $this->csv([
            ['WHA-DRY', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'Sektor 5', 1],
        ]);

        $before = Product::count();
        $result = $this->service->importCsv($csv, $this->merchant, dryRun: true);

        $this->assertSame(1, $result['created']);
        $this->assertSame($before, Product::count());
        $this->assertSame(0, Product::where('code', 'WHA-DRY')->count());
    }

    public function test_unknown_category_is_created_automatically(): void
    {
        $before = ProductCategory::where('merchant_id', $this->merchant->id)->count();

        $csv = $this->csv([
            ['WHA-NEW', 'PRODUK BARU', 'Kategori Baru', 'ticket', 10000, '', '', 0, 5, 1, 10, 'S1', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $result['created']);
        $this->assertSame($before + 1, ProductCategory::where('merchant_id', $this->merchant->id)->count());
        $this->assertContains('Kategori Baru', $result['categories_created']);
    }

    public function test_duplicate_code_in_same_csv_is_reported(): void
    {
        $csv = $this->csv([
            ['WHA-DUP', 'SATU', 'Wahana', 'ticket', 10000, '', '', 0, 5, 1, 10, 'S1', 1],
            ['WHA-DUP', 'DUA', 'Wahana', 'ticket', 20000, '', '', 0, 5, 1, 10, 'S1', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $result['created']);
        $this->assertSame(1, $result['skipped']);
        $this->assertStringContainsString('duplikat', $result['errors'][0]['message']);
    }

    /**
     * ⭐ KUNCI vocabulary DB: CHECK constraint adalah sumber kebenaran.
     * ⭐ Test ini menjaga supaya kode tidak pernah memakai nilai di luar daftar.
     */
    public function test_price_type_vocabulary_matches_database_check_constraint(): void
    {
        $allowed = DB::selectOne("
            SELECT pg_get_constraintdef(oid) AS def
            FROM pg_constraint
            WHERE conrelid = 'product_prices'::regclass
              AND conname = 'product_prices_price_type_check'
        ");

        $this->assertNotNull($allowed, 'CHECK constraint product_prices_price_type_check harus ada');

        preg_match_all("/'([a-z_]+)'::character varying/", $allowed->def, $m);
        $dbAllowed = $m[1];

        $this->assertSame(
            ['default', 'weekday', 'weekend', 'high_season', 'special'],
            $dbAllowed,
            'Daftar price_type di DB berubah — samakan dengan kode.'
        );
    }

    public function test_product_type_is_derived_from_category_when_not_given(): void
    {
        $csv = $this->csv([
            ['WHA-DERIVE', 'DRAGON ROLLER COASTER', 'Wahana', '', 10000, '', '', 0, 10, 3, 50, 'S3', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $result['created'], 'errors='.json_encode($result));

        $product = Product::where('code', 'WHA-DERIVE')->firstOrFail();

        // ⭐ Kategori "Wahana" -> product_type 'wahana' (bukan 'ticket').
        $this->assertSame('wahana', $product->product_type);
    }

    /**
     * ⭐ Format ribuan gaya Indonesia ("10.000") HARUS diterima sebagai 10000 —
     *   sementara "10000.50" harus DITOLAK sebagai pecahan.
     * ⭐ Test ini mengunci perbedaan keduanya (regresi pernah terjadi).
     */
    public function test_indonesian_thousand_separator_is_accepted_but_decimal_is_rejected(): void
    {
        $csv = $this->csv([
            ['WHA-THOUSAND', 'HARGA RIBUAN', 'Wahana', 'ticket', '10.000', '', '', 0, 5, 1, 10, 'S1', 1],
        ]);

        $result = $this->service->importCsv($csv, $this->merchant);

        $this->assertSame(1, $result['created'], 'errors='.json_encode($result));

        $product = Product::where('code', 'WHA-THOUSAND')->firstOrFail();
        $this->assertSame(10000, $product->price);

        // ⭐ Desimal ditolak.
        $csv2 = $this->csv([
            ['WHA-DECIMAL', 'HARGA DESIMAL', 'Wahana', 'ticket', '10000.50', '', '', 0, 5, 1, 10, 'S1', 1],
        ]);
        $result2 = $this->service->importCsv($csv2, $this->merchant);

        $this->assertSame(0, $result2['created']);
        $this->assertCount(1, $result2['errors']);
        $this->assertStringContainsString('bulat', $result2['errors'][0]['message']);
    }

    public function test_empty_csv_throws(): void
    {
        $this->expectException(\RuntimeException::class);

        $this->service->importCsv('', $this->merchant);
    }

    // ─────────────────────────────────────────────────────────
    // HTTP
    // ─────────────────────────────────────────────────────────

    /**
     * ⭐ User admin dari seed + role yang dipilih (RBAC kita role-based,
     *   bukan permission langsung per user).
     */
    private function adminWithRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();

        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();

        return $user->fresh();
    }

    public function test_http_import_requires_authentication(): void
    {
        $this->post('/admin/products/import', [])->assertRedirect();
    }

    public function test_http_import_requires_permission(): void
    {
        // ⭐ Role `Outlet` TIDAK punya `master.product`.
        $user = $this->adminWithRole('Outlet');

        $response = $this->actingAs($user)
            ->post('/admin/products/import', ['file' => UploadedFile::fake()->createWithContent('p.csv', $this->csv([
                ['WHA-HTTP', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'S5', 1],
            ]))]);

        $response->assertForbidden();
        $this->assertSame(0, Product::where('code', 'WHA-HTTP')->count());
    }

    public function test_http_import_with_permission_succeeds(): void
    {
        $user = $this->adminWithRole('SuperAdmin');

        $response = $this->actingAs($user)
            ->post('/admin/products/import', [
                'file' => UploadedFile::fake()->createWithContent('p.csv', $this->csv([
                    ['WHA-HTTP', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'S5', 1],
                ])),
            ]);

        $response->assertOk();
        $response->assertJsonPath('data.created', 1);
        $this->assertSame(1, Product::where('code', 'WHA-HTTP')->count());
    }

    public function test_http_dry_run_does_not_write(): void
    {
        $user = $this->adminWithRole('SuperAdmin');
        $before = Product::count();

        $response = $this->actingAs($user)
            ->post('/admin/products/import?dry_run=1', [
                'file' => UploadedFile::fake()->createWithContent('p.csv', $this->csv([
                    ['WHA-DRYHTTP', 'WATER BOOM', 'Wahana', 'ticket', 25000, '', '', 0, 10, 5, 40, 'S5', 1],
                ])),
            ]);

        $response->assertOk();
        $response->assertJsonPath('meta.dry_run', true);
        $this->assertSame($before, Product::count());
    }

    public function test_http_template_endpoint_returns_csv(): void
    {
        $user = $this->adminWithRole('SuperAdmin');

        $response = $this->actingAs($user)->get('/admin/products/import-template');

        $response->assertOk();
        $response->assertJsonPath('data.filename', 'template-import-produk.csv');
        $this->assertStringContainsString('code,name', $response->json('data.content'));
    }
}
