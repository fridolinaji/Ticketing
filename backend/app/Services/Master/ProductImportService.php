<?php

namespace App\Services\Master;

use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use Illuminate\Support\Facades\DB;
use RuntimeException;

/**
 * ⭐ Import katalog produk (master wahana/produk) dari CSV.
 *
 * ⭐ Kenapa CSV, bukan hardcode: daftar lengkap 39 produk milik klien TIDAK
 *   tersedia di repo maupun di APK (katalog berasal dari server existing).
 *   Klien export dari sistem lama → upload CSV di sini.
 *
 * ⭐ Aturan keras:
 *   · Harga = INTEGER rupiah (JANGAN float)
 *   · Import IDEMPOTEN (upsert per merchant+code)
 *   · Validasi PER BARIS — satu baris salah tidak menggagalkan semua
 *   · `dry_run` = cek tanpa menulis
 *   · Kategori yang belum ada DIBUAT otomatis (laporan per kategori jadi mungkin)
 *
 * ⭐ Header CSV yang diharapkan (flexibel, case-insensitive):
 *   code, name, category, product_type, price, price_weekday, price_weekend,
 *   price_high_season, price_special, rental_deposit, duration_minutes,
 *   kode_gate, quota_number, sector_name, active
 */
class ProductImportService
{
    /** @var array<string,string> header CSV -> nama kolom internal */
    private const HEADER_MAP = [
        'code' => 'code',
        'kode_produk' => 'code',
        'name' => 'name',
        'nama' => 'name',
        'category' => 'category',
        'kategori' => 'category',
        'product_type' => 'product_type',
        'tipe' => 'product_type',
        'price' => 'price',
        'harga' => 'price',
        'price_weekday' => 'price_weekday',
        'price_weekend' => 'price_weekend',
        'price_high_season' => 'price_high_season',
        'price_special' => 'price_special',
        'rental_deposit' => 'rental_deposit',
        'duration_minutes' => 'duration_minutes',
        'kode_gate' => 'kode_gate',
        'quota_number' => 'quota_number',
        'sector_name' => 'sector_name',
        'active' => 'active',
    ];

    /**
     * ⭐ Validasi data SEBELUM menulis — supaya error umum (vocabulary,
     *   harga negatif) jadi pesan jelas, bukan error database.
     *
     * @param  array<string,mixed>  $data
     */
    private function assertWritable(array $data): void
    {
        if (! in_array($data['product_type'], self::ALLOWED_PRODUCT_TYPES, true)) {
            throw new RuntimeException(sprintf(
                'product_type "%s" tidak dikenal. Pilihan: %s.',
                (string) $data['product_type'],
                implode(', ', self::ALLOWED_PRODUCT_TYPES)
            ));
        }

        foreach (array_keys($data['prices']) as $priceType) {
            if (! in_array($priceType, self::ALLOWED_PRICE_TYPES, true)) {
                throw new RuntimeException(sprintf(
                    'price_type "%s" tidak dikenal. Pilihan: %s.',
                    $priceType,
                    implode(', ', self::ALLOWED_PRICE_TYPES)
                ));
            }
        }

        foreach ($data['prices'] as $price) {
            if ($price < 0) {
                throw new RuntimeException('Harga tidak boleh negatif.');
            }
        }

        if ($data['rental_deposit'] < 0) {
            throw new RuntimeException('Deposit sewa tidak boleh negatif.');
        }
    }

    /**
     * ⭐ Error DB (CHECK/FK) diterjemahkan jadi pesan yang bisa dibaca user.
     */
    private function readableMessage(\Throwable $e): string
    {
        $message = $e->getMessage();

        if (str_contains($message, 'violates check constraint')) {
            $name = preg_replace('/^.*violates check constraint "([^"]+)".*$/s', '$1', $message);

            return 'Nilai tidak memenuhi aturan data (CHECK constraint): '.trim((string) $name);
        }

        if (str_contains($message, 'violates foreign key constraint')) {
            return 'Relasi data tidak valid (foreign key constraint).';
        }

        return $e instanceof RuntimeException
            ? $e->getMessage()
            : 'Gagal menyimpan baris: '.mb_substr($message, 0, 200);
    }

    /**
     * ⭐ Vocabulary `product_type` — WAJIB sama dengan CHECK constraint DB
     *   (`products_product_type_check`). Test mengunci daftar ini.
     */
    public const ALLOWED_PRODUCT_TYPES = [
        'wahana', 'bundle', 'wahana_tambahan', 'event', 'deposit', 'ticket', 'voucher',
    ];

    /**
     * ⭐ Vocabulary `price_type` — WAJIB sama dengan CHECK constraint DB.
     */
    public const ALLOWED_PRICE_TYPES = [
        'default', 'weekday', 'weekend', 'high_season', 'special',
    ];

    /**
     * ⭐ Kolom CSV kanonik (urutan template). Alias lain tetap diterima
     *   saat parsing (lihat HEADER_MAP), tapi template memakai nama kanonik.
     */
    public const CANONICAL_COLUMNS = [
        'code', 'name', 'category', 'product_type',
        'price', 'price_weekday', 'price_weekend', 'price_high_season', 'price_special',
        'rental_deposit', 'duration_minutes',
        'kode_gate', 'quota_number', 'sector_name', 'active',
    ];

    /** @var list<array{price_type:string,column:string}> */
    private const SEASONAL_PRICES = [
        ['price_type' => 'default', 'column' => 'price'],
        ['price_type' => 'weekday', 'column' => 'price_weekday'],
        ['price_type' => 'weekend', 'column' => 'price_weekend'],
        ['price_type' => 'high_season', 'column' => 'price_high_season'],
        ['price_type' => 'special', 'column' => 'price_special'],
    ];

    /**
     * @return array{
     *   total_rows:int, created:int, updated:int, skipped:int,
     *   errors:list<array{row:int,message:string}>,
     *   categories_created:list<string>
     * }
     */
    public function importCsv(string $csvContent, Merchant $merchant, bool $dryRun = false): array
    {
        $rows = $this->parse($csvContent);

        if ($rows === []) {
            throw new RuntimeException('CSV kosong atau tidak punya header.');
        }

        $result = [
            'total_rows'       => 0,
            'created'          => 0,
            'updated'          => 0,
            'skipped'          => 0,
            'errors'           => [],
            'categories_created' => [],
        ];

        $seenCodes = [];

        foreach ($rows as $index => $row) {
            // ⭐ Baris pertama = header, jadi nomor baris file = index + 2.
            $lineNo = $index + 2;
            $result['total_rows']++;

            try {
                $data = $this->normalize($row);

                if ($data['code'] === null) {
                    $result['skipped']++;
                    continue;
                }

                if (isset($seenCodes[$data['code']])) {
                    $result['skipped']++;
                    $result['errors'][] = [
                        'row'     => $lineNo,
                        'message' => "Kode produk duplikat dalam CSV: {$data['code']}",
                    ];
                    continue;
                }
                $seenCodes[$data['code']] = true;

                if ($data['category'] === null || trim($data['category']) === '') {
                    $result['skipped']++;
                    $result['errors'][] = ['row' => $lineNo, 'message' => 'Kolom `category` wajib diisi.'];
                    continue;
                }

                // ⭐⭐ VALIDASI SEBELUM TULIS — mencegah CHECK violation.
                $this->assertWritable($data);

                // ⭐⭐ WRAP PER BARIS dalam savepoint.
                //   Di PostgreSQL, satu CHECK violation membatalkan SELURUH
                //   transaksi — tanpa savepoint, satu baris salah poisons
                //   import (semua baris berikutnya ikut gagal).
                //
                // ⭐ resolveCategory DI DALAM transaksi supaya pembuatan
                //   kategori ikut rollback kalau baris ini gagal.
                if (! $dryRun) {
                    $outcome = DB::transaction(function () use ($data, $merchant, &$result) {
                        $category = $this->resolveCategory($data['category'], $merchant, $result);

                        if ($category === null) {
                            throw new RuntimeException('Kategori tidak valid.');
                        }

                        $existing = Product::query()
                            ->where('merchant_id', $merchant->id)
                            ->where('code', $data['code'])
                            ->first();

                        $product = $this->upsertProduct($data, $merchant, $category, $existing);
                        $this->upsertPrices($data, $merchant, $product);
                        $this->upsertSector($data, $merchant, $product);

                        return $existing === null ? 'created' : 'updated';
                    });

                    $result[$outcome]++;
                } else {
                    $category = $this->resolveCategory($data['category'], $merchant, $result, dryRun: true);
                    $existing = Product::query()
                        ->where('merchant_id', $merchant->id)
                        ->where('code', $data['code'])
                        ->first();

                    $result[$existing === null ? 'created' : 'updated']++;
                }
            } catch (\Throwable $e) {
                $result['skipped']++;
                $result['errors'][] = ['row' => $lineNo, 'message' => $this->readableMessage($e)];
            }
        }

        return $result;
    }

    /**
     * ⭐ CSV -> list of associative row (header = key).
     *
     * ⭐ Pakai `str_getcsv` supaya field ber-kutip (nama produk dengan koma)
     *   tetap aman.
     *
     * @return list<array<string,string|null>>
     */
    private function parse(string $csv): array
    {
        // ⭐ Buang BOM UTF-8 (file dari Excel).
        $csv = preg_replace('/^\xEF\xBB\xBF/', '', $csv) ?? $csv;

        $lines = preg_split('/\r\n|\r|\n/', trim($csv)) ?: [];
        $lines = array_values(array_filter(array_map('trim', $lines), fn ($l) => $l !== ''));

        if ($lines === []) {
            return [];
        }

        $header = str_getcsv($lines[0]);
        $rows = [];

        foreach (array_slice($lines, 1) as $line) {
            $values = str_getcsv($line);

            if (count($values) !== count($header)) {
                // ⭐ Jumlah kolom beda -> samakan panjangnya, jangan sampai
                //   `array_combine`抛 error (PHP 8: count mismatch).
                $values = array_slice(
                    array_pad($values, count($header), null),
                    0,
                    count($header)
                );
            }

            $rows[] = array_combine($header, $values);
        }

        return $rows;
    }

    /**
     * @param  array<string,string>  $row
     * @return array<string,mixed>
     */
    private function normalize(array $row): array
    {
        // ⭐ Header: kunci CSV (lowercase, strip spasi/underscore Excess) -> kolom
        $mapped = [];

        foreach ($row as $key => $value) {
            $norm = strtolower(trim((string) $key));
            $norm = str_replace([' ', '-'], '_', $norm);

            $column = self::HEADER_MAP[$norm] ?? null;

            if ($column !== null) {
                $mapped[$column] = trim((string) $value);
            }
        }

        $code = $mapped['code'] ?? null;
        $name = $mapped['name'] ?? null;

        if ($code === null || $code === '') {
            throw new RuntimeException('Kolom `code` wajib diisi.');
        }

        if ($name === null || $name === '') {
            throw new RuntimeException('Kolom `name` wajib diisi.');
        }

        $prices = [];

        foreach (self::SEASONAL_PRICES as $season) {
            $raw = $mapped[$season['column']] ?? null;

            if ($raw === null || $raw === '') {
                continue;
            }

            $prices[$season['price_type']] = $this->money($raw, $season['column']);
        }

        if ($prices === []) {
            throw new RuntimeException('Minimal satu harga (price / price_weekday / ...) wajib diisi.');
        }

        // ⭐ Kalau product_type tidak diisi, turunkan dari kategori.
        $category = $mapped['category'] ?? null;
        $productType = $mapped['product_type'] ?? null;

        if (($productType === null || $productType === '') && $category !== null && $category !== '') {
            $derived = strtolower(preg_replace('/[^A-Za-z0-9]+/', '_', $category) ?? '');
            $derived = trim($derived, '_');

            // ⭐ Kategori existing = product_type existing (wahana|bundle|...).
            //   Kategori BARU (kustom) tidak ada di vocabulary -> pakai 'ticket'.
            $productType = in_array($derived, self::ALLOWED_PRODUCT_TYPES, true)
                ? $derived
                : 'ticket';
        }

        // ⭐ Normalisasi ke vocabulary DB.
        if ($productType !== null && $productType !== '') {
            $productType = strtolower(trim($productType));
        }

        if ($productType === null || $productType === '') {
            throw new RuntimeException('Kolom `product_type` wajib diisi (atau isi `category`).');
        }

        if (! in_array($productType, self::ALLOWED_PRODUCT_TYPES, true)) {
            throw new RuntimeException(sprintf(
                'product_type "%s" tidak dikenal. Pilihan: %s.',
                $productType,
                implode(', ', self::ALLOWED_PRODUCT_TYPES)
            ));
        }

        return [
            'code'            => strtoupper($code),
            'name'            => $name,
            'category'        => $category,
            // ⭐ product_type mengikuti KATEGORI (CHECK constraint DB:
            //   wahana|bundle|wahana_tambahan|event|deposit|ticket|voucher).
            'product_type'    => $productType,
            'prices'          => $prices,
            'rental_deposit'  => isset($mapped['rental_deposit']) && $mapped['rental_deposit'] !== ''
                ? $this->money($mapped['rental_deposit'], 'rental_deposit')
                : 0,
            'duration_minutes' => isset($mapped['duration_minutes']) && $mapped['duration_minutes'] !== ''
                ? (int) $mapped['duration_minutes']
                : null,
            'kode_gate'       => isset($mapped['kode_gate']) && $mapped['kode_gate'] !== ''
                ? (int) $mapped['kode_gate']
                : null,
            'quota_number'    => isset($mapped['quota_number']) && $mapped['quota_number'] !== ''
                ? (int) $mapped['quota_number']
                : null,
            'sector_name'     => $mapped['sector_name'] ?? null,
            'active'          => ! isset($mapped['active'])
                || $mapped['active'] === ''
                || in_array(strtolower($mapped['active']), ['1', 'true', 'yes', 'y', 'aktif'], true),
        ];
    }

    /**
     * ⭐ Parse uang ke INTEGER rupiah.
     *
     * ⭐ Format yang diterima:
     *   · `10000`      → 10000
     *   · `10.000`     → 10000  (pemisah ribuan gaya Indonesia)
     *   · `1.000.000`  → 1000000
     *   · `Rp 50.000`  → 50000
     *   · `10000.50`   → ⛔ DITOLAK (pecahan — uang WAJIB bulat)
     *
     * ⭐ PENTING: titik hanya dianggap pemisah ribuan kalau polanya
     *   \d{1,3}(\.\d{3})+ — kalau tidak, titik = desimal → pecahan → tolak.
     */
    private function money(string $raw, string $column): int
    {
        $clean = trim($raw);
        $clean = (string) preg_replace('/\s+/', '', $clean);
        $clean = (string) preg_replace('/^[Rr][Pp]\.?/', '', $clean);

        // ⭐ Pemisah ribuan gaya Indonesia: 10.000 / 1.000.000
        if (preg_match('/^\d{1,3}(\.\d{3})+$/', $clean) === 1) {
            $clean = str_replace('.', '', $clean);
        }

        if ($clean === '' || ! is_numeric($clean)) {
            throw new RuntimeException("Kolom `{$column}` bukan angka: {$raw}");
        }

        $value = (float) $clean;

        if (abs($value - round($value)) > 0.000001) {
            throw new RuntimeException("Kolom `{$column}` harus rupiah bulat (tanpa pecahan): {$raw}");
        }

        if ($value < 0) {
            throw new RuntimeException("Kolom `{$column}` tidak boleh negatif: {$raw}");
        }

        return (int) round($value);
    }

    /**
     * @param  array<string,mixed>  $result
     */
    private function resolveCategory(?string $name, Merchant $merchant, array &$result, bool $dryRun = false): ?ProductCategory
    {
        if ($name === null || trim($name) === '') {
            return null;
        }

        $name = trim($name);
        $code = strtoupper(preg_replace('/[^A-Za-z0-9]+/', '_', $name) ?? '');
        $code = trim($code, '_');

        $category = ProductCategory::query()
            ->where('merchant_id', $merchant->id)
            ->where(function ($q) use ($code, $name) {
                $q->where('code', $code)->orWhere('name', $name);
            })
            ->first();

        if ($category !== null) {
            return $category;
        }

        if ($dryRun) {
            // ⭐ Dry-run: kategori baru TIDAK ditulis.
            return null;
        }

        $category = ProductCategory::create([
            'merchant_id' => $merchant->id,
            'code'        => $code,
            'name'        => $name,
            'sort_order'  => (int) ProductCategory::query()
                ->where('merchant_id', $merchant->id)
                ->max('sort_order') + 1,
        ]);

        $result['categories_created'][] = $name;

        return $category;
    }

    /**
     * @param  array<string,mixed>  $data
     */
    private function upsertProduct(array $data, Merchant $merchant, ProductCategory $category, ?Product $existing): Product
    {
        $attrs = [
            'merchant_id'       => $merchant->id,
            'category_id'       => $category->id,
            'name'              => $data['name'],
            'product_type'      => $data['product_type'],
            'price'             => $data['prices']['default'] ?? array_values($data['prices'])[0],
            'rental_deposit'    => $data['rental_deposit'],
            'duration_minutes'  => $data['duration_minutes'],
            'active'            => $data['active'],
        ];

        if ($existing !== null) {
            $existing->fill($attrs)->save();

            return $existing;
        }

        $product = new Product($attrs);
        $product->merchant_id = $merchant->id;
        $product->code = $data['code'];
        $product->save();

        return $product;
    }

    /**
     * @param  array<string,mixed>  $data
     */
    private function upsertPrices(array $data, Merchant $merchant, Product $product): void
    {
        foreach ($data['prices'] as $priceType => $price) {
            $existing = ProductPrice::query()
                ->where('merchant_id', $merchant->id)
                ->where('product_id', $product->id)
                ->where('price_type', $priceType)
                ->first();

            if ($existing !== null) {
                $existing->update(['price' => $price]);

                continue;
            }

            ProductPrice::create([
                'merchant_id'     => $merchant->id,
                'product_id'      => $product->id,
                'price_type'      => $priceType,
                'price'           => $price,
                'effective_from'  => now()->toDateString(),
                'effective_to'    => null,
            ]);
        }
    }

    /**
     * @param  array<string,mixed>  $data
     */
    private function upsertSector(array $data, Merchant $merchant, Product $product): void
    {
        if ($data['kode_gate'] === null) {
            return;
        }

        // ⭐⭐ UNIQUE constraint DB: (merchant_id, kode_gate).
        //   Artinya SATU kode_gate = SATU wahana/gate per merchant.
        //   ⭐ Kalau produk berganti, sektor ikut "pindah" ke produk baru
        //     (cari by kode_gate, BUKAN by product_id) — kalau dicari by
        //     product_id akan kena unique violation.
        $existing = ProductSector::query()
            ->where('merchant_id', $merchant->id)
            ->where('kode_gate', $data['kode_gate'])
            ->first();

        $attrs = [
            'merchant_id'  => $merchant->id,
            'product_id'   => $product->id,
            'kode_gate'    => $data['kode_gate'],
            'quota_number' => $data['quota_number'] ?? 0,
            'sector_name'  => $data['sector_name'],
            'active'       => true,
        ];

        if ($existing !== null) {
            $existing->fill($attrs)->save();

            return;
        }

        ProductSector::create($attrs);
    }

    /**
     * Template CSV siap-import (dipakai klien).
     */
    public function templateCsv(): string
    {
        $header = implode(',', self::CANONICAL_COLUMNS);

        $sample = [
            'WHA-001', 'DRAGON ROLLER COASTER', 'Wahana', 'ticket', '10000',
            '10000', '10000', '15000', '', '0', '10', '3', '50', 'Sektor 3', '1',
        ];

        return $header."\n".implode(',', $sample)."\n";
    }
}
