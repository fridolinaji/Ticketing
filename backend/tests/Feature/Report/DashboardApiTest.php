<?php

namespace Tests\Feature\Report;

use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Role;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.2 — API dashboard (8 endpoint).
 *
 * Yang dijaga:
 *  1. Semua endpoint butuh login (401) + permission (403)
 *  2. Envelope seragam: {data, meta{from,to,timezone,total,page,per_page}, summary{...}}
 *  3. Angka sesuai fixture yang dihitung manual
 *  4. ⭐ Grup tanggal = HARI WIB (bukan UTC)
 *  5. Filter outlet & tenant isolation bekerja
 *  6. ⭐ Endpoint bersifat READ-ONLY (tidak mengubah data)
 */
class DashboardApiTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const SUMMARY = '/api/reports/dashboard/summary';
    private const OPERATOR = '/api/reports/dashboard/operator';
    private const VISITOR = '/api/reports/dashboard/visitor-graph';
    private const VISITOR_OP = '/api/reports/dashboard/visitor-graph-operator';
    private const TX_GRAPH = '/api/reports/dashboard/transaction-graph';
    private const TICKET_GRAPH = '/api/reports/dashboard/ticket-graph';
    private const TICKET_MERCHANT = '/api/reports/dashboard/ticket-merchant';
    private const TICKET_MERCHANT_OP = '/api/reports/dashboard/ticket-merchant-operator';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

    // ── Auth & permission ───────────────────────────────────

    public function test_all_endpoints_require_authentication(): void
    {
        foreach ([
            self::SUMMARY, self::OPERATOR, self::VISITOR, self::VISITOR_OP,
            self::TX_GRAPH, self::TICKET_GRAPH, self::TICKET_MERCHANT, self::TICKET_MERCHANT_OP,
        ] as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_revenue_endpoint_denies_user_without_permission(): void
    {
        // Role 'Outlet' punya report.transaction & report.card, TIDAK report.revenue.
        $user = $this->userWithRole('Outlet');

        $this->actingAs($user)->getJson(self::SUMMARY)->assertStatus(403);
    }

    public function test_card_endpoint_denies_user_without_permission(): void
    {
        // Role 'Operator' punya report.card. Role 'Outlet' juga. Cari yang tidak punya.
        $user = $this->userWithRole('Operator');
        $user->forceFill(['role_name' => 'TanpaPermission'])->save();

        $this->actingAs($user->fresh())->getJson(self::TX_GRAPH)->assertStatus(403);
    }

    public function test_revenue_endpoint_allowed_for_operator_role(): void
    {
        $this->actingAs($this->userWithRole('Operator'))
            ->getJson(self::SUMMARY)
            ->assertStatus(200);
    }

    // ── Summary ─────────────────────────────────────────────

    public function test_summary_returns_envelope_with_correct_totals(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000);
        $this->insertSale('2026-11-17 11:00:00+07', 20000);
        $this->insertSale('2026-11-18 10:00:00+07', 40000);

        $response = $this->actingAs($this->superAdmin())
            ->getJson(self::SUMMARY.'?from=2026-11-17&to=2026-11-17')
            ->assertStatus(200);

        $summary = $response->json('summary');

        $this->assertSame(30000, $summary['total_revenue']);
        $this->assertSame(2, $summary['total_sales']);
        $this->assertSame(0, $summary['total_tickets']);
    }

    public function test_summary_meta_contains_range_and_wib_timezone(): void
    {
        $response = $this->actingAs($this->superAdmin())
            ->getJson(self::SUMMARY.'?from=2026-11-01&to=2026-11-17')
            ->assertStatus(200);

        $meta = $response->json('meta');

        $this->assertSame('2026-11-01', $meta['from']);
        $this->assertSame('2026-11-17', $meta['to']);
        $this->assertSame('Asia/Jakarta', $meta['timezone']);
        $this->assertSame(1, $meta['page']);
        $this->assertSame(25, $meta['per_page']);
        $this->assertArrayHasKey('total', $meta);
    }

    public function test_summary_counts_tickets_and_visitors(): void
    {
        $t1 = $this->insertTicket('2026-11-17 10:00:00+07', 10000);
        $t2 = $this->insertTicket('2026-11-17 11:00:00+07', 20000);
        $this->insertUsage($t1, 'redeem', '2026-11-17 10:05:00+07');
        $this->insertUsage($t2, 'redeem', '2026-11-17 11:05:00+07');
        $this->insertUsage($t2, 'exit', '2026-11-17 11:30:00+07');

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::SUMMARY.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(2, $summary['total_tickets']);
        $this->assertSame(2, $summary['total_visitors'], 'visitor = tiket yang di-redeem');
    }

    public function test_summary_is_read_only(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000);

        $before = [
            'sales'    => DB::table('sales')->count(),
            'tickets'  => DB::table('tickets')->count(),
            'usages'   => DB::table('ticket_usages')->count(),
        ];

        $this->actingAs($this->superAdmin())->getJson(self::SUMMARY)->assertStatus(200);

        $after = [
            'sales'    => DB::table('sales')->count(),
            'tickets'  => DB::table('tickets')->count(),
            'usages'   => DB::table('ticket_usages')->count(),
        ];

        $this->assertSame($before, $after);
    }

    // ── Operator breakdown ──────────────────────────────────

    public function test_operator_breakdown_groups_by_outlet(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, $this->outletA, $this->terminalA);
        $this->insertSale('2026-11-17 11:00:00+07', 20000, $this->outletB, $this->terminalB);
        $this->insertSale('2026-11-17 12:00:00+07', 40000, $this->outletB, $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OPERATOR.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $byOutlet = collect($data)->keyBy('outlet_code');

        $this->assertCount(2, $data);
        $this->assertSame(10000, $byOutlet['TKL-ECOPARK']['revenue']);
        $this->assertSame(1, $byOutlet['TKL-ECOPARK']['sales_count']);
        $this->assertSame(60000, $byOutlet['OUTLET-2']['revenue']);
        $this->assertSame(2, $byOutlet['OUTLET-2']['sales_count']);
    }

    public function test_outlet_filter_limits_breakdown(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 10000, $this->outletA, $this->terminalA);
        $this->insertSale('2026-11-17 11:00:00+07', 20000, $this->outletB, $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::OPERATOR.'?from=2026-11-17&to=2026-11-17&outlet_id='.$this->outletB->id)
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('OUTLET-2', $data[0]['outlet_code']);
        $this->assertSame(20000, $data[0]['revenue']);
    }

    // ── Visitor graph ───────────────────────────────────────

    public function test_visitor_graph_buckets_by_wib_day(): void
    {
        // 23:30 WIB (16 Nov) dan 17:30 UTC (= 00:30 WIB, 17 Nov)
        $t1 = $this->insertTicket('2026-11-16 23:30:00+07', 10000);
        $t2 = $this->insertTicket('2026-11-16 17:30:00+00', 20000);
        $this->insertUsage($t1, 'redeem', '2026-11-16 23:35:00+07');
        $this->insertUsage($t2, 'redeem', '2026-11-16 17:35:00+00');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::VISITOR.'?from=2026-11-16&to=2026-11-17')
            ->json('data');

        $byDate = collect($data)->keyBy('date');

        $this->assertSame(1, $byDate['2026-11-16']['visitors']);
        $this->assertSame(1, $byDate['2026-11-17']['visitors'],
            'transaksi 17:30 UTC = 00:30 WIB harus masuk bucket 17 Nov');
        $this->assertSame(10000, $byDate['2026-11-16']['tickets_amount']);
        $this->assertSame(20000, $byDate['2026-11-17']['tickets_amount']);
    }

    public function test_visitor_graph_operator_groups_by_date_and_outlet(): void
    {
        $t1 = $this->insertTicket('2026-11-17 10:00:00+07', 10000, $this->productA, $this->outletA, $this->terminalA);
        $t2 = $this->insertTicket('2026-11-17 11:00:00+07', 20000, $this->productA, $this->outletB, $this->terminalB);
        $this->insertUsage($t1, 'redeem', '2026-11-17 10:05:00+07');
        $this->insertUsage($t2, 'redeem', '2026-11-17 11:05:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::VISITOR_OP.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);
        $this->assertSame('2026-11-17', $data[0]['date']);
        $this->assertSame(1, $data[0]['visitors']);
        $this->assertSame(1, $data[1]['visitors']);
        $this->assertNotSame($data[0]['outlet_code'], $data[1]['outlet_code']);
    }

    // ── Transaction graph ───────────────────────────────────

    public function test_transaction_graph_groups_by_type(): void
    {
        $this->insertCardTransaction('topup', 50000, '2026-11-17 10:00:00+07');
        $this->insertCardTransaction('topup', 20000, '2026-11-17 11:00:00+07');
        $this->insertCardTransaction('deduct', 15000, '2026-11-17 12:00:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TX_GRAPH.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $byType = collect($data)->keyBy('transaction_type');

        $this->assertSame(2, $byType['topup']['count']);
        $this->assertSame(70000, $byType['topup']['amount']);
        $this->assertSame(1, $byType['deduct']['count']);
        $this->assertSame(15000, $byType['deduct']['amount']);
    }

    // ── Ticket graph ────────────────────────────────────────

    public function test_ticket_graph_groups_by_product(): void
    {
        $this->insertTicket('2026-11-17 10:00:00+07', 10000, $this->productA);
        $this->insertTicket('2026-11-17 11:00:00+07', 20000, $this->productA);
        $this->insertTicket('2026-11-17 12:00:00+07', 50000, $this->productB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TICKET_GRAPH.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $byCode = collect($data)->keyBy('product_code');

        $this->assertSame(2, $byCode['WHA-DRAGON-ROLLER']['count']);
        $this->assertSame(30000, $byCode['WHA-DRAGON-ROLLER']['amount']);
        $this->assertSame(1, $byCode['WHA-HUTAN-JATI']['count']);
        $this->assertSame(50000, $byCode['WHA-HUTAN-JATI']['amount']);
    }

    // ── Merchant scope ──────────────────────────────────────

    public function test_ticket_merchant_scopes_to_own_merchant_for_non_superadmin(): void
    {
        $this->insertTicket('2026-11-17 10:00:00+07', 10000);

        $data = $this->actingAs($this->userWithRole('Operator'))
            ->getJson(self::TICKET_MERCHANT.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame($this->merchant->id, $data[0]['merchant_id']);
    }

    public function test_ticket_merchant_operator_groups_by_merchant_and_outlet(): void
    {
        $this->insertTicket('2026-11-17 10:00:00+07', 10000, $this->productA, $this->outletA, $this->terminalA);
        $this->insertTicket('2026-11-17 11:00:00+07', 20000, $this->productA, $this->outletB, $this->terminalB);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TICKET_MERCHANT_OP.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);
        $this->assertSame($this->merchant->id, $data[0]['merchant_id']);
        $this->assertSame(1, $data[0]['tickets']);
        $this->assertSame(1, $data[1]['tickets']);
    }

    // ─────────────────────────────────────────────────────────

    private function userWithRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();
        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();

        return $user->fresh();
    }
}
