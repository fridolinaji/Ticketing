<?php

namespace Tests\Feature\Report;

use App\Services\Report\ReportService;
use App\Support\Report\ReportContext;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Database\Query\Builder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.2 — ReportService (helper agregasi).
 *
 * Yang dijaga:
 *  1. ⭐⭐ Grup harian memakai HARI WIB, bukan UTC. Bukti: transaksi pada
 *     '2026-11-16 17:30:00+00' (= 2026-11-17 00:30 WIB) harus masuk bucket
 *     2026-11-17. Kalau dihitung UTC, baris itu salah masuk 2026-11-16.
 *  2. Batas rentang diterapkan di DB (bukan difilter di PHP)
 *  3. Uang = integer (bukan float, bukan string)
 *  4. Tabel kosong → sum = 0, bukan null
 *  5. Nama kolom harus lolos whitelist (anti SQL injection via nama kolom)
 */
class ReportServiceTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private ReportService $service;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
        $this->service = new ReportService;
    }

    private function ctx(string $from, string $to): ReportContext
    {
        return ReportContext::fromRequest(
            Request::create('/api/reports/dashboard/summary', 'GET', ['from' => $from, 'to' => $to]),
            $this->superAdmin()
        );
    }

    private function salesQuery(): Builder
    {
        return DB::table('sales')->where('merchant_id', $this->merchant->id);
    }

    // ─────────────────────────────────────────────────────────

    public function test_sum_of_empty_table_is_integer_zero(): void
    {
        $sum = $this->service->sum($this->salesQuery(), 'grand_total_transaction');

        $this->assertIsInt($sum);
        $this->assertSame(0, $sum);
    }

    public function test_sum_returns_integer_not_float(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000);

        $sum = $this->service->sum($this->salesQuery(), 'grand_total_transaction');

        $this->assertIsInt($sum);
        $this->assertSame(10000, $sum);
    }

    public function test_total_counts_rows(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000);
        $this->insertSale('2026-11-17 11:00:00+07', 20000);

        $this->assertSame(2, $this->service->total($this->salesQuery()));
    }

    public function test_daily_buckets_use_wib_day_not_utc_day(): void
    {
        // 23:30 WIB  -> bucket 2026-11-16
        $this->insertSale('2026-11-16 23:30:00+07', 10000);
        // 00:30 WIB  -> bucket 2026-11-17
        $this->insertSale('2026-11-17 00:30:00+07', 20000);
        // 17:30 UTC == 00:30 WIB -> HARUS bucket 2026-11-17 (bukan 2026-11-16)
        $this->insertSale('2026-11-16 17:30:00+00', 4000);
        // 12:00 WIB  -> bucket 2026-11-17
        $this->insertSale('2026-11-17 12:00:00+07', 30000);

        $daily = $this->service->daily(
            $this->salesQuery(),
            'sale_at',
            'grand_total_transaction',
            $this->ctx('2026-11-16', '2026-11-17')
        );

        $this->assertSame([
            ['date' => '2026-11-16', 'value' => 10000],
            ['date' => '2026-11-17', 'value' => 54000],
        ], $daily, 'hari harus dihitung dalam WIB');

        // Kebalikan: kalau dihitung UTC, bucket 2026-11-16 jadi 34000.
        $utcBuckets = array_column($daily, 'value', 'date');
        $this->assertNotSame(34000, $utcBuckets['2026-11-16'] ?? null);
    }

    public function test_apply_range_excludes_rows_outside_the_range(): void
    {
        $this->insertSale('2026-11-16 23:30:00+07', 10000);
        $this->insertSale('2026-11-17 00:30:00+07', 20000);
        $this->insertSale('2026-11-18 10:00:00+07', 40000);

        $q = $this->service->applyRange($this->salesQuery(), 'sale_at', $this->ctx('2026-11-17', '2026-11-17'));

        $this->assertSame(1, $this->service->total($q));
        $this->assertSame(20000, $this->service->sum($q, 'grand_total_transaction'));
    }

    public function test_apply_range_is_inclusive_of_both_end_days(): void
    {
        $this->insertSale('2026-11-01 00:00:00+07', 1000);
        $this->insertSale('2026-11-17 23:59:59+07', 2000);
        $this->insertSale('2026-11-18 00:00:00+07', 4000);

        $q = $this->service->applyRange($this->salesQuery(), 'sale_at', $this->ctx('2026-11-01', '2026-11-17'));

        $this->assertSame(2, $this->service->total($q));
        $this->assertSame(3000, $this->service->sum($q, 'grand_total_transaction'));
    }

    public function test_daily_returns_empty_array_when_no_rows(): void
    {
        $daily = $this->service->daily(
            $this->salesQuery(),
            'sale_at',
            'grand_total_transaction',
            $this->ctx('2026-11-17', '2026-11-17')
        );

        $this->assertSame([], $daily);
    }

    public function test_daily_is_sorted_by_date_ascending(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 1000);
        $this->insertSale('2026-11-15 10:00:00+07', 2000);
        $this->insertSale('2026-11-16 10:00:00+07', 4000);

        $daily = $this->service->daily(
            $this->salesQuery(),
            'sale_at',
            'grand_total_transaction',
            $this->ctx('2026-11-01', '2026-11-30')
        );

        $this->assertSame(['2026-11-15', '2026-11-16', '2026-11-17'], array_column($daily, 'date'));
    }

    public function test_invalid_column_name_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);

        $this->service->sum($this->salesQuery(), 'grand_total_transaction; DROP TABLE sales');
    }

    public function test_invalid_date_column_is_rejected(): void
    {
        $this->expectException(\InvalidArgumentException::class);

        $this->service->daily(
            $this->salesQuery(),
            'sale_at) UNION SELECT 1 --',
            'grand_total_transaction',
            $this->ctx('2026-11-01', '2026-11-30')
        );
    }
}
