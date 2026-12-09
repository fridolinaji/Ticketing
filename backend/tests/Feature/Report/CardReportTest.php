<?php

namespace Tests\Feature\Report;

use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F4.4 — Laporan kartu (3 endpoint).
 *
 * Yang dijaga:
 *  1. Semua endpoint butuh login (401) + permission `report.card` (403)
 *  2. `card-balance-report` — saldo kartu + mutasi per tipe (topup/deduct/refund/void)
 *  3. `card-session-report` — sesi kartu per gerbang
 *  4. `card-transaction-report` — mutasi kartu detail + rekap per tipe
 *  5. ⭐ `amount` = magnitudo positif · `diff` = bertanda (konvensi CardLedger)
 *  6. ⭐ Uang integer, rentang WIB, READ-ONLY
 */
class CardReportTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    private const BALANCE = '/api/reports/card/card-balance-report';
    private const SESSION = '/api/reports/card/card-session-report';
    private const TRANSACTION = '/api/reports/card/card-transaction-report';

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

    // ── Auth & permission ───────────────────────────────────

    public function test_all_endpoints_require_authentication(): void
    {
        foreach ([self::BALANCE, self::SESSION, self::TRANSACTION] as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_all_endpoints_deny_user_without_report_card_permission(): void
    {
        // ⭐ Semua role bawaan (SuperAdmin/Operator/Finance/Outlet) MEMILIKI
        // report.card → harus dibuat role nyata tanpa permission apa pun.
        // (Role dengan `role_name` ngawur hanya menguji jalur fail-closed,
        //  bukan matriks permission.)
        $role = \App\Models\Role::create([
            'merchant_id'   => $this->merchant->id,
            'code'          => 'TanpaIzin',
            'name'          => 'Tanpa Izin',
            'landing_route' => '/dashboard',
            'is_system'     => false,
        ]);

        $user = $this->superAdmin();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'TanpaIzin'])->save();

        foreach ([self::BALANCE, self::SESSION, self::TRANSACTION] as $url) {
            $this->actingAs($user->fresh())->getJson($url)->assertStatus(403);
        }
    }

    public function test_all_endpoints_allowed_for_outlet_role(): void
    {
        // Role 'Outlet' MEMILIKI report.card.
        $user = $this->userWithRole('Outlet');

        foreach ([self::BALANCE, self::SESSION, self::TRANSACTION] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(200);
        }
    }

    // ── card-balance-report ─────────────────────────────────

    public function test_card_balance_report_lists_cards_with_movement_per_type(): void
    {
        $card = $this->insertCard('CARD-001', 50000, cardNumber: '0001');

        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, prevBalance: 0);
        $this->insertCardTransaction($card, 'deduct', -15000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, prevBalance: 50000);
        $this->insertCardTransaction($card, 'refund', +5000, '2026-11-17 12:00:00+07',
            $this->terminalA, $this->outletA, prevBalance: 35000);
        $this->insertCardTransaction($card, 'void', -2000, '2026-11-17 13:00:00+07',
            $this->terminalA, $this->outletA, prevBalance: 40000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $row = $data[0];

        $this->assertSame('CARD-001', $row['card_uid']);
        $this->assertSame('0001', $row['card_number']);
        $this->assertSame(50000, $row['balance_cached']);
        $this->assertSame('active', $row['status']);

        // ⭐ Per tipe: magnitudo positif
        $this->assertSame(50000, $row['topup_total']);
        $this->assertSame(15000, $row['deduct_total']);
        $this->assertSame(5000, $row['refund_total']);
        $this->assertSame(2000, $row['void_total']);

        // ⭐ Net = perubahan saldo bertanda dalam rentang
        $this->assertSame(38000, $row['net_change']);
        $this->assertSame(4, $row['transaction_count']);
    }

    public function test_card_balance_report_summary_sums_all_cards(): void
    {
        $cardA = $this->insertCard('CARD-A', 30000);
        $cardB = $this->insertCard('CARD-B', 10000);

        $this->insertCardTransaction($cardA, 'topup', +30000, '2026-11-17 10:00:00+07', $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($cardB, 'deduct', -10000, '2026-11-17 11:00:00+07', $this->terminalB, $this->outletB, 20000);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(2, $summary['card_count']);
        $this->assertSame(30000, $summary['total_topup']);
        $this->assertSame(10000, $summary['total_deduct']);
        $this->assertSame(0, $summary['total_refund']);
        $this->assertSame(0, $summary['total_void']);
        $this->assertSame(20000, $summary['net_change']);
    }

    public function test_card_balance_report_excludes_movement_outside_the_wib_range(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        // 16 Nov 23:30 WIB → di luar rentang 17 Nov
        $this->insertCardTransaction($card, 'topup', +10000, '2026-11-16 23:30:00+07', $this->terminalA, $this->outletA, 0);
        // 17 Nov 00:30 WIB → DALAM rentang
        $this->insertCardTransaction($card, 'topup', +20000, '2026-11-17 00:30:00+07', $this->terminalA, $this->outletA, 0);

        $row = collect($this->actingAs($this->superAdmin())
            ->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17')
            ->json('data'))->first();

        $this->assertSame(20000, $row['topup_total']);
        $this->assertSame(20000, $row['net_change']);
        $this->assertSame(1, $row['transaction_count']);
    }

    public function test_card_balance_report_money_values_are_integers(): void
    {
        $card = $this->insertCard('CARD-001', 50000);
        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07', $this->terminalA, $this->outletA, 0);

        $row = $this->actingAs($this->superAdmin())
            ->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17')
            ->json('data.0');

        foreach (['balance_cached', 'topup_total', 'deduct_total', 'refund_total',
            'void_total', 'net_change'] as $key) {
            $this->assertIsInt($row[$key], "kolom {$key} harus integer");
        }
    }

    // ── card-session-report ─────────────────────────────────

    public function test_card_session_report_lists_sessions_with_terminal(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        $this->insertCardSession($card, 'SES-001', 50000, 35000, '2026-11-17 10:05:00+07',
            $this->terminalA, '2026-11-17 10:05:00+07');
        $this->insertCardSession($card, 'SES-002', 35000, 35000, '2026-11-17 11:05:00+07',
            $this->terminalB, '2026-11-17 11:05:00+07');

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::SESSION.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $byId = collect($data)->keyBy('session_id');

        $this->assertSame('CARD-001', $byId['SES-001']['card_uid']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $byId['SES-001']['terminal_code']);
        $this->assertSame(50000, $byId['SES-001']['initial_balance']);
        $this->assertSame(35000, $byId['SES-001']['last_balance']);
        $this->assertSame(-15000, $byId['SES-001']['diff']);
        $this->assertSame('2026-11-17 10:05:00', $byId['SES-001']['synced_at']);
    }

    public function test_card_session_report_excludes_sessions_outside_the_wib_range(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        $this->insertCardSession($card, 'SES-LAMA', 50000, 50000, '2026-11-16 23:30:00+07', $this->terminalA);
        $this->insertCardSession($card, 'SES-BARU', 50000, 50000, '2026-11-17 00:30:00+07', $this->terminalA);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::SESSION.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('SES-BARU', $data[0]['session_id']);
    }

    public function test_card_session_report_summary_counts_sessions(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        $this->insertCardSession($card, 'SES-001', 50000, 35000, '2026-11-17 10:05:00+07', $this->terminalA);
        $this->insertCardSession($card, 'SES-002', 35000, 30000, '2026-11-17 11:05:00+07', $this->terminalA);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::SESSION.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(2, $summary['session_count']);
        $this->assertSame(85000, $summary['total_initial_balance']);
        $this->assertSame(65000, $summary['total_last_balance']);
        $this->assertSame(-20000, $summary['total_diff']);
    }

    // ── card-transaction-report ─────────────────────────────

    public function test_card_transaction_report_lists_mutations_with_type(): void
    {
        $card = $this->insertCard('CARD-001', 50000, cardNumber: '0001');

        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07',
            $this->terminalA, $this->outletA, 0, reffNo: 'TRX-A', kodeGate: 3);
        $this->insertCardTransaction($card, 'deduct', -15000, '2026-11-17 11:00:00+07',
            $this->terminalA, $this->outletA, 50000, reffNo: 'TRX-B', kodeGate: 3);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TRANSACTION.'?from=2026-11-17&to=2026-11-17')
            ->json('data');

        $this->assertCount(2, $data);

        $row = $data[0];
        $this->assertSame('topup', $row['transaction_type']);
        $this->assertSame('CARD-001', $row['card_uid']);
        $this->assertSame('0001', $row['card_number']);
        $this->assertSame(50000, $row['amount']);
        $this->assertSame(0, $row['prev_balance']);
        $this->assertSame(50000, $row['last_balance']);
        $this->assertSame(50000, $row['diff']);
        $this->assertSame('TRX-A', $row['reff_no']);
        $this->assertSame(3, $row['kode_gate']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $row['terminal_code']);
        $this->assertSame('2026-11-17 10:00:00', $row['created_at']);
    }

    public function test_card_transaction_report_summary_breaks_down_by_type(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07', $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'topup', +20000, '2026-11-17 10:30:00+07', $this->terminalA, $this->outletA, 50000);
        $this->insertCardTransaction($card, 'deduct', -15000, '2026-11-17 11:00:00+07', $this->terminalA, $this->outletA, 70000);

        $summary = $this->actingAs($this->superAdmin())
            ->getJson(self::TRANSACTION.'?from=2026-11-17&to=2026-11-17')
            ->json('summary');

        $this->assertSame(3, $summary['transaction_count']);
        $this->assertSame(85000, $summary['total_amount']);
        $this->assertSame(55000, $summary['net_change']);

        $this->assertSame(2, $summary['by_type']['topup']['transaction_count']);
        $this->assertSame(70000, $summary['by_type']['topup']['total_amount']);
        $this->assertSame(70000, $summary['by_type']['topup']['net_change']);

        $this->assertSame(1, $summary['by_type']['deduct']['transaction_count']);
        $this->assertSame(15000, $summary['by_type']['deduct']['total_amount']);
        $this->assertSame(-15000, $summary['by_type']['deduct']['net_change']);
    }

    public function test_card_transaction_report_can_filter_by_type(): void
    {
        $card = $this->insertCard('CARD-001', 50000);

        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07', $this->terminalA, $this->outletA, 0);
        $this->insertCardTransaction($card, 'deduct', -15000, '2026-11-17 11:00:00+07', $this->terminalA, $this->outletA, 50000);

        $data = $this->actingAs($this->superAdmin())
            ->getJson(self::TRANSACTION.'?from=2026-11-17&to=2026-11-17&type=topup')
            ->json('data');

        $this->assertCount(1, $data);
        $this->assertSame('topup', $data[0]['transaction_type']);
    }

    public function test_card_transaction_report_rejects_unknown_type(): void
    {
        $this->actingAs($this->superAdmin())
            ->getJson(self::TRANSACTION.'?type=ngawur')
            ->assertStatus(422)
            ->assertJsonValidationErrors('type');
    }

    // ── Scoping & read-only ─────────────────────────────────

    public function test_card_reports_scope_non_superadmin_to_own_tenant(): void
    {
        $other = \App\Models\Merchant::create(['code' => 'LAIN', 'name' => 'Tenant Lain', 'active' => true]);

        $otherCard = \App\Models\Card::create([
            'merchant_id' => $other->id, 'card_uid' => 'CARD-LAIN', 'card_number' => '9999',
            'card_type' => 1, 'status' => 'active', 'is_block' => false, 'balance_cached' => 777777,
        ]);
        DB::table('card_transactions')->insert([
            'merchant_id' => $other->id, 'card_id' => $otherCard->id, 'terminal_id' => null,
            'outlet_id' => null, 'transaction_type' => 'topup', 'kode_gate' => null,
            'amount' => 777777, 'prev_balance' => 0, 'last_balance' => 777777, 'diff' => 777777,
            'reff_no' => null, 'created_at' => '2026-11-17 10:00:00+07',
        ]);

        $user = $this->userWithRole('Outlet');

        $response = $this->actingAs($user)->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17');
        $response->assertStatus(200);
        $this->assertSame('single', $response->json('meta.merchant_scope'));
        $this->assertSame($this->merchant->id, $response->json('meta.merchant_id'));

        foreach ($response->json('data') as $row) {
            $this->assertNotSame('CARD-LAIN', $row['card_uid'], 'kartu tenant lain tidak boleh terlihat');
        }
    }

    public function test_card_reports_are_read_only(): void
    {
        $card = $this->insertCard('CARD-001', 50000);
        $this->insertCardTransaction($card, 'topup', +50000, '2026-11-17 10:00:00+07', $this->terminalA, $this->outletA, 0);

        $before = DB::table('card_transactions')->orderBy('id')->get()->toArray();

        $this->actingAs($this->superAdmin())->getJson(self::TRANSACTION.'?from=2026-11-17&to=2026-11-17')->assertStatus(200);
        $this->actingAs($this->superAdmin())->getJson(self::BALANCE.'?from=2026-11-17&to=2026-11-17')->assertStatus(200);

        $after = DB::table('card_transactions')->orderBy('id')->get()->toArray();
        $this->assertEquals($before, $after, 'laporan kartu TIDAK boleh mengubah ledger');

        $this->assertSame(50000, (int) $card->fresh()->balance_cached, 'saldo kartu tidak boleh berubah');
    }
}
