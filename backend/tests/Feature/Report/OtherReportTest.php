<?php

namespace Tests\Feature\Report;

use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.6a — Laporan lain (6 endpoint).
 *
 *  1. `operator-product-report`     — pendapatan per operator(kasir) × produk
 *  2. `payout-report`               — mutasi kas (cash bank) per outlet
 *  3. `redeem-revenue-report`       — pendapatan redeem per produk
 *  4. `rental-deposit-refund-report` — refund deposit sewa
 *  5. `revenue-share-report`        — aturan & akumulasi bagi hasil
 *  6. `terminal-card-report`        — kartu per terminal
 *
 * Yang dijaga: auth (401) · permission (403) · uang integer · rentang WIB ·
 * tenant isolation · READ-ONLY.
 */
class OtherReportTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const OPERATOR_PRODUCT = '/api/reports/others/operator-product-report';
    private const PAYOUT = '/api/reports/others/payout-report';
    private const REDEEM = '/api/reports/others/redeem-revenue-report';
    private const RENTAL_REFUND = '/api/reports/others/rental-deposit-refund-report';
    private const REVENUE_SHARE = '/api/reports/others/revenue-share-report';
    private const TERMINAL_CARD = '/api/reports/others/terminal-card-report';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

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
        foreach ($this->urls() as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_all_endpoints_deny_user_without_permission(): void
    {
        $user = $this->userWithoutAnyPermission();

        foreach ($this->urls() as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(403);
        }
    }

    public function test_all_endpoints_allowed_for_finance_role(): void
    {
        $user = $this->userWithRole('Finance');

        foreach ($this->urls() as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    /** @return array<int, string> */
    private function urls(): array
    {
        return [
            self::OPERATOR_PRODUCT, self::PAYOUT, self::REDEEM,
            self::RENTAL_REFUND, self::REVENUE_SHARE, self::TERMINAL_CARD,
        ];
    }

    // ── operator-product-report ─────────────────────────────

    public function test_operator_product_report_groups_by_operator_and_product(): void
    {
        $kasir = $this->insertCashierUser('kasir1');
        $session = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-17 16:00:00+07');

        $saleA = $this->insertSale('2026-11-17 10:00:00+07', 50000, cashierSessionId: $session);
        $this->insertSaleItem($saleA, $this->productA, 2, 15000, 30000);
        $this->insertSaleItem($saleA, $this->productB, 1, 20000, 20000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OPERATOR_PRODUCT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $row = collect($data)->firstWhere('product_code', 'WHA-DRAGON-ROLLER');
        $this->assertSame('kasir1', $row['username']);
        $this->assertSame(2, $row['quantity_total']);
        $this->assertSame(30000, $row['subtotal_total']);
        $this->assertSame(1, $row['transaction_count']);
    }

    public function test_operator_product_report_excludes_sales_without_cashier_session(): void
    {
        $sale = $this->insertSale('2026-11-17 10:00:00+07', 50000);
        $this->insertSaleItem($sale, $this->productA, 1, 15000, 15000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OPERATOR_PRODUCT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        // ⭐ penjualan tanpa shift kasir tidak punya operator -> tidak muncul
        $this->assertSame([], $data);
    }

    // ── payout-report ───────────────────────────────────────

    public function test_payout_report_groups_cash_bank_by_outlet_and_direction(): void
    {
        DB::table('cash_banks')->insert([
            ['merchant_id' => $this->merchant->id, 'outlet_id' => $this->outletA->id,
             'direction' => 'in', 'amount' => 500000, 'description' => 'Setoran kasir', 'created_by' => null,
             'created_at' => '2026-11-17 10:00:00+07'],
            ['merchant_id' => $this->merchant->id, 'outlet_id' => $this->outletA->id,
             'direction' => 'out', 'amount' => 200000, 'description' => 'Bayar ke vendor', 'created_by' => null,
             'created_at' => '2026-11-17 11:00:00+07'],
            ['merchant_id' => $this->merchant->id, 'outlet_id' => $this->outletB->id,
             'direction' => 'out', 'amount' => 75000, 'description' => 'Operasional', 'created_by' => null,
             'created_at' => '2026-11-17 12:00:00+07'],
        ]);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::PAYOUT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(3, $data);

        $in = collect($data)->firstWhere('direction', 'in');
        $this->assertSame('taman-kyai-langgeng-1-0051', $in['outlet_code']);
        $this->assertSame(500000, $in['total_amount']);
        $this->assertSame(1, $in['transaction_count']);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::PAYOUT.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(500000, $summary['total_in']);
        $this->assertSame(275000, $summary['total_out']);
        $this->assertSame(225000, $summary['net_amount']);
    }

    // ── redeem-revenue-report ───────────────────────────────

    public function test_redeem_revenue_report_groups_by_product(): void
    {
        $ticketA = $this->insertTicket('2026-11-17 09:00:00+07', product: $this->productA, amount: 15000);
        $ticketB = $this->insertTicket('2026-11-17 09:30:00+07', product: $this->productA, amount: 15000);
        $ticketC = $this->insertTicket('2026-11-17 10:00:00+07', product: $this->productB, amount: 20000);

        $this->insertUsage($ticketA, 'redeem', '2026-11-17 10:00:00+07');
        $this->insertUsage($ticketB, 'redeem', '2026-11-17 10:30:00+07');
        $this->insertUsage($ticketC, 'redeem', '2026-11-17 11:00:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REDEEM.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $row = collect($data)->firstWhere('product_code', 'WHA-DRAGON-ROLLER');
        $this->assertSame(2, $row['redeem_count']);
        $this->assertSame(30000, $row['amount_total']);
    }

    public function test_redeem_revenue_report_only_counts_redeem_not_exit(): void
    {
        $ticket = $this->insertTicket('2026-11-17 09:00:00+07', product: $this->productA, amount: 15000);

        $this->insertUsage($ticket, 'redeem', '2026-11-17 10:00:00+07');
        $this->insertUsage($ticket, 'exit', '2026-11-17 10:30:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REDEEM.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame(1, $data[0]['redeem_count']);
    }

    // ── rental-deposit-refund-report ────────────────────────

    public function test_rental_deposit_refund_report_lists_refunds(): void
    {
        $card = $this->insertCard('CARD-RNT', 0);
        $sale = $this->insertSale('2026-11-17 09:00:00+07', 30000);

        $depositId = DB::table('rental_deposits')->insertGetId([
            'merchant_id' => $this->merchant->id, 'card_id' => $card->id, 'sale_id' => $sale,
            'amount' => 20000, 'status' => 'refunded', 'created_at' => '2026-11-17 09:00:00+07',
        ]);

        DB::table('rental_deposit_refunds')->insert([
            'merchant_id' => $this->merchant->id, 'rental_deposit_id' => $depositId, 'card_id' => $card->id,
            'amount' => 20000, 'reason' => 'Pelanggan batal', 'created_at' => '2026-11-17 12:00:00+07',
        ]);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::RENTAL_REFUND.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('CARD-RNT', $data[0]['card_uid']);
        $this->assertSame(20000, $data[0]['amount']);
        $this->assertSame(20000, $data[0]['deposit_amount']);
        $this->assertSame('Pelanggan batal', $data[0]['reason']);
        $this->assertSame('2026-11-17 12:00:00', $data[0]['created_at']);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::RENTAL_REFUND.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(1, $summary['refund_count']);
        $this->assertSame(20000, $summary['total_amount']);
    }

    // ── revenue-share-report ────────────────────────────────

    public function test_revenue_share_report_lists_rules_with_amount_earned(): void
    {
        $this->insertRevenueShare($this->outletA, null, '10.00', 10000);
        $this->insertRevenueShare($this->outletA, $this->productA, '5.00', 5000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE_SHARE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $outletLevel = collect($data)->firstWhere('product_code', null);
        $this->assertSame('taman-kyai-langgeng-1-0051', $outletLevel['outlet_code']);
        $this->assertSame(10.0, $outletLevel['percentage']);
        $this->assertSame(10000, $outletLevel['amount_earned']);

        $productLevel = collect($data)->firstWhere('product_code', 'WHA-DRAGON-ROLLER');
        $this->assertSame(5.0, $productLevel['percentage']);
        $this->assertSame(5000, $productLevel['amount_earned']);
    }

    public function test_revenue_share_report_summary_sums_amount_earned(): void
    {
        $this->insertRevenueShare($this->outletA, null, '10.00', 10000);
        $this->insertRevenueShare($this->outletA, $this->productA, '5.00', 5000);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::REVENUE_SHARE.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(2, $summary['rule_count']);
        $this->assertSame(15000, $summary['total_amount_earned']);
        $this->assertSame(1, $summary['outlet_count']);
    }

    // ── terminal-card-report ────────────────────────────────

    public function test_terminal_card_report_groups_cards_by_terminal(): void
    {
        $cardA = $this->insertCard('CARD-A', 30000);
        $cardB = $this->insertCard('CARD-B', 10000);

        $this->insertCardTransaction($cardA, 'topup', +30000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($cardA, 'deduct', -20000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 30000);
        $this->insertCardTransaction($cardB, 'topup', +10000, '2026-11-17 12:00:00+07',
            $this->terminalB, $this->outletB, 0);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TERMINAL_CARD.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $gate1 = collect($data)->firstWhere('terminal_code', 'pos-taman-kyai-langgeng-1-0051');
        $this->assertSame('taman-kyai-langgeng-1-0051', $gate1['outlet_code']);
        $this->assertSame(1, $gate1['card_count']);
        $this->assertSame(2, $gate1['transaction_count']);
        $this->assertSame(30000, $gate1['topup_total']);
        $this->assertSame(20000, $gate1['deduct_total']);
        $this->assertSame(10000, $gate1['net_change']);
    }

    // ── Scoping & read-only ─────────────────────────────────

    public function test_reports_scope_non_superadmin_to_own_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);

        DB::table('cash_banks')->insert([
            'merchant_id' => $other->id, 'outlet_id' => null, 'direction' => 'in',
            'amount' => 999999, 'description' => 'Tenant lain', 'created_by' => null, 'created_at' => now(),
        ]);

        $response = $this->actingAs($this->userWithRole('Finance'))
            ->getJson(self::PAYOUT.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertSame('single', $response->json('meta.merchant_scope'));
        $this->assertSame($this->merchant->id, $response->json('meta.merchant_id'));
        $this->assertSame(0, $response->json('summary.total_in'));
    }

    public function test_reports_are_read_only(): void
    {
        $kasir = $this->insertCashierUser('kasir1');
        $session = $this->insertCashierSession($kasir, '2026-11-17 08:00:00+07', '2026-11-11 16:00:00+07');
        $sale = $this->insertSale('2026-11-17 10:00:00+07', 50000, cashierSessionId: $session);
        $this->insertSaleItem($sale, $this->productA, 1, 15000, 15000);

        $before = DB::table('sales')->orderBy('id')->get()->toArray();
        $beforeCash = DB::table('cash_banks')->orderBy('id')->get()->toArray();

        foreach ($this->urls() as $url) {
            $this->actingAs($this->superAdmin())->getJson($url.'?from=2026-11-17&to=2026-11-17')->assertStatus(200);
        }

        $this->assertEquals($before, DB::table('sales')->orderBy('id')->get()->toArray(),
            'laporan TIDAK boleh mengubah transaksi');
        $this->assertEquals($beforeCash, DB::table('cash_banks')->orderBy('id')->get()->toArray(),
            'laporan TIDAK boleh mengubah mutasi kas');
    }
}
