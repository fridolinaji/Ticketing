<?php

namespace Tests\Feature\Report;

use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.3 — Laporan pendapatan (4 endpoint).
 *
 * Yang dijaga:
 *  1. Semua endpoint butuh login (401) + permission `report.revenue` (403)
 *  2. `revenue-report` — akuntansi TERPISAH per invoice (sales/rental/refund/void/
 *     voucher/tax/service charge) + summary jumlah per komponen
 *  3. `outlet-revenue-report` — grup per outlet + revenue share
 *  4. `product-report` — grup per produk + rasio kontribusi
 *  5. `terminal-report` — grup per terminal
 *  6. ⭐ Uang SELALU integer (bukan string/float) + rasio 2 desimal
 *  7. ⭐ Rentang tanggal WIB (batas tengah malam)
 *  8. ⭐ READ-ONLY (tidak ada mutasi ledger)
 */
class RevenueReportTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const REVENUE = '/api/reports/revenue/revenue-report';
    private const OUTLET_REVENUE = '/api/reports/revenue/outlet-revenue-report';
    private const PRODUCT = '/api/reports/revenue/product-report';
    private const TERMINAL = '/api/reports/revenue/terminal-report';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

    // ── Auth & permission ───────────────────────────────────

    public function test_all_endpoints_require_authentication(): void
    {
        foreach ([self::REVENUE, self::OUTLET_REVENUE, self::PRODUCT, self::TERMINAL] as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_all_endpoints_deny_user_without_report_revenue_permission(): void
    {
        // Role 'Outlet' punya report.transaction & report.card, TIDAK report.revenue.
        $user = $this->userWithRole('Outlet');

        foreach ([self::REVENUE, self::OUTLET_REVENUE, self::PRODUCT, self::TERMINAL] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(403);
        }
    }

    public function test_all_endpoints_allowed_for_finance_role(): void
    {
        $user = $this->userWithRole('Finance');

        foreach ([self::REVENUE, self::OUTLET_REVENUE, self::PRODUCT, self::TERMINAL] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    public function test_all_endpoints_allowed_for_operator_role(): void
    {
        $user = $this->userWithRole('Operator');

        foreach ([self::REVENUE, self::OUTLET_REVENUE, self::PRODUCT, self::TERMINAL] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    // ── revenue-report ──────────────────────────────────────

    public function test_revenue_report_lists_invoice_rows_with_split_accounting(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, invoiceNo: 'INV-A', extra: [
            'sales_total'            => 9000,
            'rental_deposit_total'   => 2000,
            'voucher_amount'         => 500,
            'tax_value'              => 1000,
            'service_charge'         => 500,
            'void_total'             => 100,
            'grand_total_transaction' => 10000,
            'grand_total_with_rental' => 12000,
            'grand_total_refund'     => 300,
            'payment_method'         => 'qris',
        ]);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $row = $data[0];

        $this->assertSame('INV-A', $row['invoice_no']);
        $this->assertSame('2026-11-17 10:00:00', $row['sale_at']);
        $this->assertSame('taman-kyai-langgeng-1-0051', $row['outlet_code']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $row['terminal_code']);
        $this->assertSame('qris', $row['payment_method']);

        // ⭐ Akuntansi dipisah — tiap komponen tampil sendiri
        $this->assertSame(9000, $row['sales_total']);
        $this->assertSame(2000, $row['rental_deposit_total']);
        $this->assertSame(500, $row['voucher_amount']);
        $this->assertSame(1000, $row['tax_value']);
        $this->assertSame(500, $row['service_charge']);
        $this->assertSame(100, $row['void_total']);
        $this->assertSame(10000, $row['grand_total_transaction']);
        $this->assertSame(12000, $row['grand_total_with_rental']);
        $this->assertSame(300, $row['grand_total_refund']);
    }

    public function test_revenue_report_summary_sums_each_accounting_component(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, invoiceNo: 'INV-A', extra: [
            'sales_total' => 9000, 'rental_deposit_total' => 2000,
            'voucher_amount' => 500, 'tax_value' => 1000, 'service_charge' => 500,
            'void_total' => 100, 'grand_total_transaction' => 10000,
            'grand_total_with_rental' => 12000, 'grand_total_refund' => 300,
        ]);
        $this->insertSale('2026-11-17 11:00:00+07', 5000, invoiceNo: 'INV-B', extra: [
            'sales_total' => 4000, 'rental_deposit_total' => 1000,
            'voucher_amount' => 0, 'tax_value' => 0, 'service_charge' => 0,
            'void_total' => 0, 'grand_total_transaction' => 5000,
            'grand_total_with_rental' => 6000, 'grand_total_refund' => 0,
        ]);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(2, $summary['transaction_count']);
        $this->assertSame(13000, $summary['total_sales']);
        $this->assertSame(3000, $summary['total_rental_deposit']);
        $this->assertSame(500, $summary['total_voucher']);
        $this->assertSame(1000, $summary['total_tax']);
        $this->assertSame(500, $summary['total_service_charge']);
        $this->assertSame(100, $summary['total_void']);
        $this->assertSame(15000, $summary['total_grand_transaction']);
        $this->assertSame(18000, $summary['total_grand_with_rental']);
        $this->assertSame(300, $summary['total_refund']);
    }

    public function test_revenue_report_money_values_are_integers_not_strings(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        foreach (['sales_total', 'voucher_amount', 'tax_value', 'service_charge',
            'void_total', 'grand_total_transaction', 'grand_total_with_rental'] as $key) {
            $this->assertIsInt($row[$key], "kolom {$key} harus integer, bukan string/float");
        }
    }

    public function test_revenue_report_excludes_rows_outside_the_wib_range(): void
    {
        // 2026-11-16 23:30 WIB = di luar rentang 17 Nov
        $this->insertSale('2026-11-16 23:30:00+07', 10000, invoiceNo: 'INV-SEBELUM');
        // 2026-11-17 00:30 WIB = DALAM rentang 17 Nov (batas tengah malam WIB)
        $this->insertSale('2026-11-17 00:30:00+07', 20000, invoiceNo: 'INV-MALAM');
        // 2026-11-18 10:00 WIB = di luar rentang
        $this->insertSale('2026-11-18 10:00:00+07', 40000, invoiceNo: 'INV-SESUDAH');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('INV-MALAM', $data[0]['invoice_no']);
    }

    public function test_revenue_report_is_read_only(): void
    {
        $saleId = $this->insertSale('2026-11-17 10:00:00+07', 10000, invoiceNo: 'INV-A');
        $before = DB::table('sales')->where('id', $saleId)->first();

        $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->assertStatus(200);

        $after = DB::table('sales')->where('id', $saleId)->first();
        $this->assertEquals($before, $after, 'laporan TIDAK boleh mengubah ledger');
    }

    // ── outlet-revenue-report ───────────────────────────────

    public function test_outlet_revenue_report_groups_by_outlet(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, outlet: $this->outletA, terminal: $this->terminalA);
        $this->insertSale('2026-11-17 11:00:00+07', 20000, outlet: $this->outletB, terminal: $this->terminalB);
        $this->insertSale('2026-11-17 12:00:00+07', 40000, outlet: $this->outletB, terminal: $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OUTLET_REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byCode = collect($data)->keyBy('outlet_code');

        $this->assertSame(1, $byCode['taman-kyai-langgeng-1-0051']['transaction_count']);
        $this->assertSame(10000, $byCode['taman-kyai-langgeng-1-0051']['grand_total_transaction']);

        $this->assertSame(2, $byCode['OUTLET-2']['transaction_count']);
        $this->assertSame(60000, $byCode['OUTLET-2']['grand_total_transaction']);
    }

    public function test_outlet_revenue_report_includes_revenue_share(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 100000, outlet: $this->outletA, terminal: $this->terminalA);
        // Aturan level OUTLET (product_id null)
        $this->insertRevenueShare($this->outletA, null, '10.00', 10000);
        // Aturan level PRODUK
        $this->insertRevenueShare($this->outletA, $this->productA, '5.00', 5000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OUTLET_REVENUE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $row = collect($data)->firstWhere('outlet_code', 'taman-kyai-langgeng-1-0051');

        $this->assertSame(10.0, $row['revenue_share_percentage']);
        $this->assertSame(10000, $row['revenue_share_amount']);
        $this->assertSame(5000, $row['product_share_amount']);
    }

    // ── product-report ──────────────────────────────────────

    public function test_product_report_groups_by_product_with_ratio(): void
    {
        $saleA = $this->insertSale('2026-11-17 10:00:00+07', 50000);
        $this->insertSaleItem($saleA, $this->productA, 2, 15000, 30000);
        $this->insertSaleItem($saleA, $this->productB, 1, 20000, 20000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::PRODUCT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byCode = collect($data)->keyBy('product_code');

        $this->assertSame('WHA-DRAGON-ROLLER', $byCode['WHA-DRAGON-ROLLER']['product_code']);
        $this->assertSame(2, $byCode['WHA-DRAGON-ROLLER']['quantity_total']);
        $this->assertSame(30000, $byCode['WHA-DRAGON-ROLLER']['subtotal_total']);
        $this->assertSame(60.0, $byCode['WHA-DRAGON-ROLLER']['ratio']);

        $this->assertSame(20000, $byCode['WHA-HUTAN-JATI']['subtotal_total']);
        $this->assertSame(40.0, $byCode['WHA-HUTAN-JATI']['ratio']);
    }

    public function test_product_report_sums_discount_and_counts_transactions(): void
    {
        $saleA = $this->insertSale('2026-11-17 10:00:00+07', 50000);
        $this->insertSaleItem($saleA, $this->productA, 2, 15000, 30000, 2000);
        $saleB = $this->insertSale('2026-11-17 11:00:00+07', 15000);
        $this->insertSaleItem($saleB, $this->productA, 1, 15000, 15000);

        $row = collect($this->actingAs($this->superAdmin())
            ->getJson(self::PRODUCT.'?from=2026-11-17&to=2026-11-17')
            ->json('data'))->firstWhere('product_code', 'WHA-DRAGON-ROLLER');

        $this->assertSame(3, $row['quantity_total']);
        $this->assertSame(45000, $row['subtotal_total']);
        $this->assertSame(2000, $row['discount_total']);
        $this->assertSame(2, $row['transaction_count']);
    }

    public function test_product_report_ratio_is_zero_when_no_sales(): void
    {
        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::PRODUCT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertSame([], $data);
    }

    // ── terminal-report ─────────────────────────────────────

    public function test_terminal_report_groups_by_terminal(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, outlet: $this->outletA, terminal: $this->terminalA);
        $this->insertSale('2026-11-17 11:00:00+07', 20000, outlet: $this->outletB, terminal: $this->terminalB);
        $this->insertSale('2026-11-17 12:00:00+07', 30000, outlet: $this->outletB, terminal: $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TERMINAL.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byCode = collect($data)->keyBy('terminal_code');

        $this->assertSame(1, $byCode['pos-taman-kyai-langgeng-1-0051']['transaction_count']);
        $this->assertSame(10000, $byCode['pos-taman-kyai-langgeng-1-0051']['grand_total_transaction']);
        $this->assertSame('taman-kyai-langgeng-1-0051', $byCode['pos-taman-kyai-langgeng-1-0051']['outlet_code']);

        $this->assertSame(2, $byCode['GATE02']['transaction_count']);
        $this->assertSame(50000, $byCode['GATE02']['grand_total_transaction']);
        $this->assertSame('OUTLET-2', $byCode['GATE02']['outlet_code']);
    }

    // ── scoping & filter ───────────────────────────────────

    public function test_revenue_report_respects_outlet_filter(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, outlet: $this->outletA, terminal: $this->terminalA);
        $this->insertSale('2026-11-17 11:00:00+07', 20000, outlet: $this->outletB, terminal: $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17&outlet_id='.$this->outletB->id)
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('OUTLET-2', $data[0]['outlet_code']);
    }

    public function test_revenue_report_for_non_superadmin_is_scoped_to_own_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);
        $otherOutlet = \App\Models\Outlet::create([
            'merchant_id' => $other->id, 'code' => 'LAIN-1', 'name' => 'Outlet Lain', 'active' => true,
        ]);

        DB::table('sales')->insert([
            'merchant_id' => $other->id, 'outlet_id' => $otherOutlet->id, 'terminal_id' => null,
            'invoice_no' => 'INV-LAIN', 'sale_at' => '2026-11-17 10:00:00+07',
            'sales_total' => 999999, 'rental_deposit_total' => 0, 'rental_deposit_refund_total' => 0,
            'voucher_amount' => 0, 'tax_value' => 0, 'service_charge' => 0, 'void_total' => 0,
            'grand_total_transaction' => 999999, 'grand_total_with_rental' => 999999,
            'grand_total_pending_fund' => 0, 'grand_total_refund' => 0,
            'payment_method' => 'cash', 'created_at' => now(),
        ]);

        $user = $this->userWithRole('Finance');

        $response = $this->actingAs($user)
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertSame('single', $response->json('meta.merchant_scope'));
        $this->assertSame($this->merchant->id, $response->json('meta.merchant_id'));

        foreach ($response->json('data') as $row) {
            $this->assertNotSame('INV-LAIN', $row['invoice_no']);
        }
    }

    public function test_revenue_report_rejects_outlet_from_another_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);
        $otherOutlet = \App\Models\Outlet::create([
            'merchant_id' => $other->id, 'code' => 'LAIN-1', 'name' => 'Outlet Lain', 'active' => true,
        ]);

        $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17&outlet_id='.$otherOutlet->id)
            ->assertStatus(422)
            ->assertJsonValidationErrors('outlet_id');
    }

    public function test_revenue_report_supports_pagination(): void
    {
        foreach (range(1, 5) as $i) {
            $this->insertSale('2026-11-17 10:00:00+07', 1000 * $i, invoiceNo: 'INV-'.$i);
        }

        $response = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-17&per_page=2&page=2');

        $this->assertCount(2, $response->json('data'));
        $this->assertSame(5, $response->json('meta.total'));
        $this->assertSame(2, $response->json('meta.page'));
        $this->assertSame(2, $response->json('meta.per_page'));
    }

    public function test_revenue_report_rejects_from_after_to(): void
    {
        $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE.'?from=2026-11-17&to=2026-11-01')
            ->assertStatus(422)
            ->assertJsonValidationErrors('from');
    }
}
