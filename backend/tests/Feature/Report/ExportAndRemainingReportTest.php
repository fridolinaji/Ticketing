<?php

namespace Tests\Feature\Report;

use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.6b — Laporan penutup (4 laporan) + export CSV (2 endpoint).
 *
 *  1. `ticket-report`              — tiket per produk × status
 *  2. `topup-refund-report`        — topup vs refund per kartu
 *  3. `void-report`                — void transaksi
 *  4. `void-card-transaction-report` — void mutasi kartu
 *  5. `get-export-transactions`    — CSV streaming transaksi
 *  6. `product-report-ratio`       — CSV rasio produk
 */
class ExportAndRemainingReportTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const TICKET = '/api/reports/others/ticket-report';
    private const TOPUP_REFUND = '/api/reports/others/topup-refund-report';
    private const VOID = '/api/reports/others/void-report';
    private const VOID_CARD = '/api/reports/others/void-card-transaction-report';
    private const EXPORT_TX = '/api/reports/export/transactions';
    private const EXPORT_RATIO = '/api/reports/export/product-ratio';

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

    public function test_all_json_endpoints_allowed_for_finance_role(): void
    {
        $user = $this->userWithRole('Finance');

        foreach ([self::TICKET, self::TOPUP_REFUND, self::VOID, self::VOID_CARD] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    /** @return array<int, string> */
    private function urls(): array
    {
        return [
            self::TICKET, self::TOPUP_REFUND, self::VOID, self::VOID_CARD,
            self::EXPORT_TX, self::EXPORT_RATIO,
        ];
    }

    // ── ticket-report ───────────────────────────────────────

    public function test_ticket_report_groups_by_product_and_status(): void
    {
        $this->insertTicket('2026-11-17 09:00:00+07', 15000, product: $this->productA, status: 'active');
        $this->insertTicket('2026-11-17 09:30:00+07', 15000, product: $this->productA, status: 'active');
        $this->insertTicket('2026-11-17 10:00:00+07', 20000, product: $this->productB, status: 'expired');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TICKET.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $row = collect($data)->firstWhere('product_code', 'WHA-DRAGON-ROLLER');
        $this->assertSame('active', $row['status']);
        $this->assertSame(2, $row['ticket_count']);
        $this->assertSame(30000, $row['amount_total']);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::TICKET.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(3, $summary['ticket_count']);
        $this->assertSame(50000, $summary['amount_total']);
        $this->assertSame(2, $summary['product_count']);
    }

    // ── topup-refund-report ─────────────────────────────────

    public function test_topup_refund_report_combines_topup_and_refund_per_card(): void
    {
        $card = $this->insertCard('CARD-TR', 40000);

        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'refund', +10000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 50000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TOPUP_REFUND.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $row = $data[0];

        $this->assertSame('CARD-TR', $row['card_uid']);
        $this->assertSame(1, $row['topup_count']);
        $this->assertSame(50000, $row['topup_total']);
        $this->assertSame(1, $row['refund_count']);
        $this->assertSame(10000, $row['refund_total']);
        $this->assertSame(40000, $row['net_amount']);
    }

    // ── void-report ─────────────────────────────────────────

    public function test_void_report_lists_void_transactions(): void
    {
        $card = $this->insertCard('CARD-VOID', 0);

        DB::table('void_transactions')->insert([
            'merchant_id' => $this->merchant->id, 'card_id' => $card->id, 'ref_type' => 'sale',
            'ref_id' => 1, 'amount' => 25000, 'reason' => 'Salah input', 'created_by' => null,
            'created_at' => '2026-11-17 10:00:00+07',
        ]);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::VOID.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('CARD-VOID', $data[0]['card_uid']);
        $this->assertSame('sale', $data[0]['ref_type']);
        $this->assertSame(25000, $data[0]['amount']);
        $this->assertSame('Salah input', $data[0]['reason']);
        $this->assertSame('2026-11-17 10:00:00', $data[0]['created_at']);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::VOID.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(1, $summary['void_count']);
        $this->assertSame(25000, $summary['total_amount']);
    }

    // ── void-card-transaction-report ────────────────────────

    public function test_void_card_transaction_report_lists_card_voids(): void
    {
        $card = $this->insertCard('CARD-VOID', 0);

        $this->insertCardTransaction($card, 'void', -25000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 25000, reffNo: 'VOID-1');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::VOID_CARD.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('void', $data[0]['transaction_type']);
        $this->assertSame(25000, $data[0]['amount']);
        $this->assertSame(-25000, $data[0]['diff']);
        $this->assertSame('VOID-1', $data[0]['reff_no']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $data[0]['terminal_code']);
    }

    // ── export CSV ──────────────────────────────────────────

    public function test_export_transactions_returns_csv_with_header_and_rows(): void
    {
        $this->insertSale('2026-11-17 10:00:00+07', 40000, invoiceNo: 'INV-X1', paymentMethod: 'cash');
        $this->insertSale('2026-11-17 11:00:00+07', 30000, invoiceNo: 'INV-X2', paymentMethod: 'qris');

        $response = $this->actingAs($this->superAdmin())
            ->get(self::EXPORT_TX.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertStringContainsString('text/csv', (string) $response->headers->get('Content-Type'));

        $csv = $response->streamedContent();
        $lines = array_values(array_filter(explode("\n", trim($csv))));

        $this->assertStringContainsString('invoice_no', $lines[0]);
        $this->assertStringContainsString('INV-X1', $csv);
        $this->assertStringContainsString('INV-X2', $csv);
        $this->assertStringContainsString('40000', $csv);
        // ⭐ transaksi di luar rentang tidak ikut ter-export
        $this->assertStringNotContainsString('OUT-OF-RANGE', $csv);
        $this->assertCount(3, $lines, '1 header + 2 baris data');
    }

    public function test_export_transactions_excludes_rows_outside_the_wib_range(): void
    {
        $this->insertSale('2026-11-16 23:30:00+07', 10000, invoiceNo: 'OUT-OF-RANGE');
        $this->insertSale('2026-11-17 00:30:00+07', 20000, invoiceNo: 'IN-RANGE');

        $csv = $this->actingAs($this->superAdmin())
            ->get(self::EXPORT_TX.'?from=2026-11-17&to=2026-11-17')
            ->streamedContent();

        $this->assertStringContainsString('IN-RANGE', $csv);
        $this->assertStringNotContainsString('OUT-OF-RANGE', $csv);
    }

    public function test_export_product_ratio_returns_csv_with_ratio(): void
    {
        $sale = $this->insertSale('2026-11-17 10:00:00+07', 50000);
        $this->insertSaleItem($sale, $this->productA, 2, 15000, 30000);
        $this->insertSaleItem($sale, $this->productB, 1, 20000, 20000);

        $response = $this->actingAs($this->superAdmin())
            ->get(self::EXPORT_RATIO.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertStringContainsString('text/csv', (string) $response->headers->get('Content-Type'));

        $csv = $response->streamedContent();
        $this->assertStringContainsString('product_code', $csv);
        $this->assertStringContainsString('ratio', $csv);
        $this->assertStringContainsString('60.00', $csv);
        $this->assertStringContainsString('40.00', $csv);
    }

    // ── Scoping & read-only ─────────────────────────────────

    public function test_reports_scope_non_superadmin_to_own_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);

        DB::table('void_transactions')->insert([
            'merchant_id' => $other->id, 'card_id' => null, 'ref_type' => 'sale', 'ref_id' => 1,
            'amount' => 999999, 'reason' => 'Tenant lain', 'created_by' => null, 'created_at' => now(),
        ]);

        $response = $this->actingAs($this->userWithRole('Finance'))
            ->getJson(self::VOID.'?from=2026-11-17&to=2026-11-17');

        $response->assertStatus(200);
        $this->assertSame('single', $response->json('meta.merchant_scope'));
        $this->assertSame(0, $response->json('summary.void_count'));
    }

    public function test_reports_are_read_only(): void
    {
        $this->insertTicket('2026-11-17 09:00:00+07', 15000);

        $before = DB::table('tickets')->orderBy('id')->get()->toArray();

        foreach ($this->urls() as $url) {
            $this->actingAs($this->superAdmin())->get($url.'?from=2026-11-17&to=2026-11-17')->assertStatus(200);
        }

        $this->assertEquals($before, DB::table('tickets')->orderBy('id')->get()->toArray(),
            'laporan TIDAK boleh mengubah tiket');
    }
}
