<?php

namespace Tests\Feature\Report;

use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.5 — Laporan kasir & uang (5 endpoint).
 *
 * Yang dijaga:
 *  1. Auth (401) + permission per endpoint
 *     - laporan kasir & penjualan non-tunai -> `report.revenue`
 *     - saldo mengambang                    -> `report.floating`
 *  2. `cashier-report` — rekap per kasir (atribusi lewat `sales.cashier_session_id`)
 *  3. `daily-cashier-report` — rekap per HARI × kasir (bucket WIB)
 *  4. `daily-sales-report` — rekap penjualan per HARI (bucket WIB)
 *  5. `floating-money-report` — saldo mengambang = uang masuk − saldo terpakai
 *  6. `non-cash-payment-report` — QRIS/debit/e-wallet
 *  7. ⭐ Uang integer, rentang WIB, READ-ONLY
 */
class CashierReportTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const CASHIER = '/api/reports/cashier/cashier-report';
    private const DAILY_CASHIER = '/api/reports/cashier/daily-cashier-report';
    private const DAILY_SALES = '/api/reports/cashier/daily-sales-report';
    private const FLOATING = '/api/reports/money/floating-money-report';
    private const NON_CASH = '/api/reports/money/non-cash-payment-report';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

    /** Role nyata tanpa permission apa pun (semua role bawaan punya >= 1). */
    private function userWithoutAnyPermission(): \App\Models\User
    {
        $role = \App\Models\Role::create([
            'merchant_id'   => $this->merchant->id,
            'code'          => 'TanpaIzin',
            'name'          => 'Tanpa Izin',
            'landing_route' => '/dashboard',
            'is_system'     => false,
        ]);

        $user = $this->superAdmin();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'TanpaIzin'])->save();

        return $user->fresh();
    }

    // ── Auth & permission ───────────────────────────────────

    public function test_all_endpoints_require_authentication(): void
    {
        foreach ([self::CASHIER, self::DAILY_CASHIER, self::DAILY_SALES, self::FLOATING, self::NON_CASH] as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_endpoints_deny_user_without_permission(): void
    {
        $user = $this->userWithoutAnyPermission();

        foreach ([self::CASHIER, self::DAILY_CASHIER, self::DAILY_SALES, self::FLOATING, self::NON_CASH] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(403);
        }
    }

    public function test_cashier_reports_allowed_for_finance_role(): void
    {
        $user = $this->userWithRole('Finance');

        foreach ([self::CASHIER, self::DAILY_CASHIER, self::DAILY_SALES, self::NON_CASH] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    public function test_floating_money_report_allowed_for_finance_role(): void
    {
        $this->actingAs($this->userWithRole('Finance'))
            ->getJson(self::FLOATING)->assertStatus(200);
    }

    public function test_floating_money_report_denied_for_outlet_role(): void
    {
        // ⭐ Role Outlet TIDAK punya `report.floating` (punya card + transaction).
        $this->actingAs($this->userWithRole('Outlet'))
            ->getJson(self::FLOATING)->assertStatus(403);
    }

    // ── cashier-report ──────────────────────────────────────

    public function test_cashier_report_groups_by_cashier_with_shift_and_sales_totals(): void
    {
        $kasir1 = $this->insertCashierUser('kasir1');
        $kasir2 = $this->insertCashierUser('kasir2');

        $s1 = $this->insertCashierSession($kasir1, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 100000, closingCash: 150000, expectedCash: 150000, difference: 0);
        $s2 = $this->insertCashierSession($kasir2, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 50000, closingCash: 80000, expectedCash: 80000, difference: 0);

        $this->insertSale('2026-11-17 10:00:00+07', 40000, paymentMethod: 'cash', cashierSessionId: $s1);
        $this->insertSale('2026-11-17 11:00:00+07', 10000, paymentMethod: 'qris', cashierSessionId: $s1);
        $this->insertSale('2026-11-17 12:00:00+07', 30000, paymentMethod: 'cash', cashierSessionId: $s2);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::CASHIER.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byUser = collect($data)->keyBy('username');

        $row = $byUser['kasir1'];
        $this->assertSame(1, $row['session_count']);
        $this->assertSame(2, $row['sales_count']);
        $this->assertSame(50000, $row['sales_total']);
        $this->assertSame(40000, $row['cash_total']);
        $this->assertSame(10000, $row['non_cash_total']);
        $this->assertSame(100000, $row['opening_cash_total']);
        $this->assertSame(150000, $row['closing_cash_total']);
        $this->assertSame(0, $row['difference_total']);

        $row2 = $byUser['kasir2'];
        $this->assertSame(1, $row2['session_count']);
        $this->assertSame(1, $row2['sales_count']);
        $this->assertSame(30000, $row2['sales_total']);
        $this->assertSame(50000, $row2['opening_cash_total']);
    }

    public function test_cashier_report_excludes_sessions_outside_the_wib_range(): void
    {
        $kasir = $this->insertCashierUser('kasir1');

        // 16 Nov 23:30 WIB → di luar rentang 17 Nov
        $this->insertCashierSession($kasir, '2026-11-16 23:30:00+07', '2026-11-17 01:00:00+07');
        // 17 Nov 00:30 WIB → DALAM rentang
        $this->insertCashierSession($kasir, '2026-11-17 00:30:00+07', '2026-11-17 08:00:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::CASHIER.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame(1, $data[0]['session_count']);
    }

    /**
     * ⭐ REGRESI — bug fan-out.
     *
     * Join `sales` ke `cashier_sessions` menggandakan baris session. Kalau cash
     * shift ikut dijumlahkan di GROUP BY yang sama, `opening_cash` jadi
     * TERHINDAR berkali-kali. Test ini mengunci: cash shift = jumlah shift
     * (2 sesi), BUKAN jumlah shift × jumlah penjualan.
     */
    public function test_cashier_report_cash_totals_are_not_multiplied_by_sales_count(): void
    {
        $kasir = $this->insertCashierUser('kasir1');

        $s1 = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-17 12:00:00+07',
            openingCash: 100000, closingCash: 120000, expectedCash: 120000, difference: 0);
        $s2 = $this->insertCashierSession($kasir, '2026-11-17 12:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 50000, closingCash: 60000, expectedCash: 60000, difference: 0);

        // 3 penjualan di sesi pertama
        $this->insertSale('2026-11-17 09:00:00+07', 10000, cashierSessionId: $s1);
        $this->insertSale('2026-11-17 10:00:00+07', 20000, cashierSessionId: $s1);
        $this->insertSale('2026-11-17 11:00:00+07', 30000, cashierSessionId: $s1);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::CASHIER.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        $this->assertSame(2, $row['session_count']);
        $this->assertSame(3, $row['sales_count']);
        $this->assertSame(60000, $row['sales_total']);
        // ⭐ 100000 + 50000 — bukan (100000 + 50000) x 3 penjualan
        $this->assertSame(150000, $row['opening_cash_total']);
        $this->assertSame(180000, $row['closing_cash_total']);
    }

    public function test_cashier_report_money_values_are_integers(): void
    {
        $kasir = $this->insertCashierUser('kasir1');
        $s = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 100000, closingCash: 150000, expectedCash: 150000, difference: 0);
        $this->insertSale('2026-11-17 10:00:00+07', 40000, cashierSessionId: $s);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::CASHIER.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        foreach (['sales_total', 'cash_total', 'non_cash_total', 'opening_cash_total',
            'closing_cash_total', 'expected_cash_total', 'difference_total'] as $key) {
            $this->assertIsInt($row[$key], "kolom {$key} harus integer");
        }
    }

    // ── daily-cashier-report ────────────────────────────────

    public function test_daily_cashier_report_buckets_by_wib_day_and_cashier(): void
    {
        $kasir = $this->insertCashierUser('kasir1');

        $s1 = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 100000, closingCash: 150000, expectedCash: 150000, difference: 0);
        $this->insertSale('2026-11-17 10:00:00+07', 40000, cashierSessionId: $s1);

        // 16 Nov 23:30 WIB → bucket 16 Nov
        $s2 = $this->insertCashierSession($kasir, '2026-11-16 23:30:00+07', '2026-11-17 01:00:00+07');
        $this->insertSale('2026-11-16 23:45:00+07', 7000, cashierSessionId: $s2);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::DAILY_CASHIER.'?from=2026-11-16&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byDate = collect($data)->keyBy('date');

        $this->assertSame('2026-11-16', $byDate['2026-11-16']['date']);
        $this->assertSame(7000, $byDate['2026-11-16']['sales_total']);
        $this->assertSame(1, $byDate['2026-11-16']['session_count']);

        $this->assertSame('2026-11-17', $byDate['2026-11-17']['date']);
        $this->assertSame(40000, $byDate['2026-11-17']['sales_total']);
    }

    // ── daily-sales-report ──────────────────────────────────

    public function test_daily_sales_report_buckets_by_wib_day(): void
    {
        // 16 Nov 23:30 WIB
        $this->insertSale('2026-11-16 23:30:00+07', 10000, paymentMethod: 'cash');
        // 17 Nov 00:30 WIB
        $this->insertSale('2026-11-17 00:30:00+07', 20000, paymentMethod: 'qris');
        // 17 Nov 12:00 WIB
        $this->insertSale('2026-11-17 12:00:00+07', 5000, paymentMethod: 'cash');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::DAILY_SALES.'?from=2026-11-16&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byDate = collect($data)->keyBy('date');

        $this->assertSame(1, $byDate['2026-11-16']['transaction_count']);
        $this->assertSame(10000, $byDate['2026-11-16']['sales_total']);
        $this->assertSame(10000, $byDate['2026-11-16']['cash_total']);
        $this->assertSame(0, $byDate['2026-11-16']['non_cash_total']);

        $this->assertSame(2, $byDate['2026-11-17']['transaction_count']);
        $this->assertSame(25000, $byDate['2026-11-17']['sales_total']);
        $this->assertSame(5000, $byDate['2026-11-17']['cash_total']);
        $this->assertSame(20000, $byDate['2026-11-17']['non_cash_total']);
    }

    public function test_daily_sales_report_sorts_by_date_ascending(): void
    {
        $this->insertSale('2026-11-17 12:00:00+07', 5000);
        $this->insertSale('2026-11-16 12:00:00+07', 10000);
        $this->insertSale('2026-11-15 12:00:00+07', 2000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::DAILY_SALES.'?from=2026-11-15&to=2026-11-17')
            ->json('data');

        $this->assertSame(['2026-11-15', '2026-11-16', '2026-11-17'], array_column($data, 'date'));
    }

    // ── floating-money-report ───────────────────────────────

    public function test_floating_money_report_calculates_money_in_minus_money_used(): void
    {
        $card = $this->insertCard('CARD-FLOAT', 38000);

        // Uang masuk: topup 50000
        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 0);
        // Saldo terpakai: deduct 12000
        $this->insertCardTransaction($card, 'deduct', -12000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 50000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::FLOATING.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $row = $data[0];

        $this->assertSame('taman-kyai-langgeng-1-0051', $row['outlet_code']);
        $this->assertSame(50000, $row['topup_total']);
        $this->assertSame(12000, $row['deduct_total']);
        // ⭐ saldo mengambang = uang masuk − saldo terpakai
        $this->assertSame(38000, $row['floating_money']);
        $this->assertSame(1, $row['card_count']);
    }

    public function test_floating_money_report_can_be_negative_when_more_spent_than_paid(): void
    {
        $card = $this->insertCard('CARD-FLOAT', 0);

        $this->insertCardTransaction($card, 'topup', +10000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'deduct', -25000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 10000);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::FLOATING.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        $this->assertSame(-15000, $row['floating_money']);
    }

    public function test_floating_money_report_excludes_movement_outside_the_wib_range(): void
    {
        $card = $this->insertCard('CARD-FLOAT', 38000);

        $this->insertCardTransaction($card, 'topup', +9999, '2026-11-16 23:30:00+07',
            $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 00:30:00+07',
            $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'deduct', -12000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 50000);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::FLOATING.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        $this->assertSame(50000, $row['topup_total']);
        $this->assertSame(38000, $row['floating_money']);
    }

    // ── non-cash-payment-report ─────────────────────────────

    public function test_non_cash_payment_report_lists_only_non_cash_methods(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 60000, paymentMethod: 'cash');
        $this->insertSale('2026-11-17 11:00:00+07', 30000, paymentMethod: 'qris');
        $this->insertSale('2026-11-17 12:00:00+07', 10000, paymentMethod: 'debit');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::NON_CASH.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);
        $this->assertSame(['debit', 'qris'], array_column($data, 'payment_method'));

        $byMethod = collect($data)->keyBy('payment_method');

        $this->assertSame(1, $byMethod['qris']['transaction_count']);
        $this->assertSame(30000, $byMethod['qris']['total_amount']);
        // rasio = bagian dari TOTAL seluruh penjualan (100000)
        $this->assertSame(30.0, $byMethod['qris']['ratio']);
        $this->assertSame(10.0, $byMethod['debit']['ratio']);
    }

    public function test_non_cash_payment_report_summary_shows_cash_for_comparison(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 60000, paymentMethod: 'cash');
        $this->insertSale('2026-11-17 11:00:00+07', 30000, paymentMethod: 'qris');

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::NON_CASH.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(1, $summary['transaction_count']);
        $this->assertSame(30000, $summary['total_amount']);
        $this->assertSame(60000, $summary['cash_total']);
        $this->assertSame(90000, $summary['total_sales']);
        $this->assertSame(1, $summary['method_count']);
    }

    // ── Scoping & read-only ─────────────────────────────────

    public function test_cashier_reports_scope_non_superadmin_to_own_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);

        DB::table('sales')->insert([
            'merchant_id' => $other->id, 'outlet_id' => null, 'terminal_id' => null,
            'cashier_session_id' => null, 'invoice_no' => 'INV-LAIN', 'sale_at' => '2026-11-17 10:00:00+07',
            'sales_total' => 999999, 'rental_deposit_total' => 0, 'rental_deposit_refund_total' => 0,
            'voucher_amount' => 0, 'tax_value' => 0, 'service_charge' => 0, 'void_total' => 0,
            'grand_total_transaction' => 999999, 'grand_total_with_rental' => 999999,
            'grand_total_pending_fund' => 0, 'grand_total_refund' => 0,
            'payment_method' => 'cash', 'created_at' => now(),
        ]);

        $response = $this->actingAs($this->userWithRole('Finance'))
            ->getJson(self::DAILY_SALES.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertSame('single', $response->json('meta.merchant_scope'));
        $this->assertSame($this->merchant->id, $response->json('meta.merchant_id'));

        foreach ($response->json('data') as $row) {
            $this->assertNotSame(999999, $row['sales_total'], 'transaksi tenant lain tidak boleh terlihat');
        }
    }

    public function test_cashier_reports_are_read_only(): void
    {
        $kasir = $this->insertCashierUser('kasir1');
        $s = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07',
            openingCash: 100000, closingCash: 150000, expectedCash: 150000, difference: 0);
        $this->insertSale('2026-11-17 10:00:00+07', 40000, cashierSessionId: $s);

        $beforeSales = DB::table('sales')->orderBy('id')->get()->toArray();
        $beforeSessions = DB::table('cashier_sessions')->orderBy('id')->get()->toArray();

        foreach ([self::CASHIER, self::DAILY_CASHIER, self::DAILY_SALES, self::NON_CASH] as $url) {
            $this->actingAs($this->superAdmin())->getJson($url.'?from=2026-11-17&to=2026-11-17')->assertStatus(200);
        }

        $this->assertEquals($beforeSales, DB::table('sales')->orderBy('id')->get()->toArray(),
            'laporan kasir TIDAK boleh mengubah transaksi');
        $this->assertEquals($beforeSessions, DB::table('cashier_sessions')->orderBy('id')->get()->toArray(),
            'laporan kasir TIDAK boleh mengubah sesi shift');
    }
}
