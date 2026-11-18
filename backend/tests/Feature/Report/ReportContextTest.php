<?php

namespace Tests\Feature\Report;

use App\Models\Outlet;
use App\Models\Role;
use App\Models\User;
use App\Support\Report\ReportContext;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;
use Tests\TestCase;

/**
 * ⭐ F4.2 — ReportContext.
 *
 * Yang dijaga:
 *  1. Rentang tanggal default = HARI INI di WIB (bukan UTC, bukan waktu server)
 *  2. Format tanggal tidak valid / from > to / rentang kelewat jauh → ditolak
 *  3. Paginasi dibatasi (per_page maks, page >= 1)
 *  4. ⭐ Tenant isolation: user biasa TIDAK bisa berganti merchant
 *  5. ⭐ Tenant isolation: outlet/terminal milik tenant lain DITOLAK
 *  6. Meta selalu menyebut timezone Asia/Jakarta
 */
class ReportContextTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->seedReportFixtures();
    }

    private function request(array $query = []): Request
    {
        return Request::create('/api/reports/dashboard/summary', 'GET', $query);
    }

    private function context(array $query = []): ReportContext
    {
        return ReportContext::fromRequest($this->request($query), $this->superAdmin());
    }

    // ─────────────────────────────────────────────────────────

    public function test_default_range_is_today_in_wib(): void
    {
        $ctx = $this->context();

        $expected = now('Asia/Jakarta')->toDateString();

        $this->assertSame($expected, $ctx->from->toDateString());
        $this->assertSame($expected, $ctx->to->toDateString());
        $this->assertSame('Asia/Jakarta', $ctx->from->getTimezone()->getName());
    }

    public function test_range_is_parsed_from_request(): void
    {
        $ctx = $this->context(['from' => '2026-11-01', 'to' => '2026-11-17']);

        $this->assertSame('2026-11-01', $ctx->from->toDateString());
        $this->assertSame('2026-11-17', $ctx->to->toDateString());
        $this->assertSame(17, $ctx->rangeDays());
    }

    public function test_only_from_given_uses_same_day_for_to(): void
    {
        $ctx = $this->context(['from' => '2026-11-05']);

        $this->assertSame('2026-11-05', $ctx->from->toDateString());
        $this->assertSame('2026-11-05', $ctx->to->toDateString());
    }

    public function test_only_to_given_uses_same_day_for_from(): void
    {
        $ctx = $this->context(['to' => '2026-11-09']);

        $this->assertSame('2026-11-09', $ctx->from->toDateString());
        $this->assertSame('2026-11-09', $ctx->to->toDateString());
    }

    public function test_invalid_date_format_is_rejected(): void
    {
        $this->expectException(ValidationException::class);

        $this->context(['from' => '17-11-2026']);
    }

    public function test_from_after_to_is_rejected(): void
    {
        $this->expectException(ValidationException::class);

        $this->context(['from' => '2026-11-17', 'to' => '2026-11-01']);
    }

    public function test_range_longer_than_limit_is_rejected(): void
    {
        $this->expectException(ValidationException::class);

        $this->context(['from' => '2020-01-01', 'to' => '2026-11-17']);
    }

    public function test_pagination_defaults(): void
    {
        $ctx = $this->context();

        $this->assertSame(1, $ctx->page);
        $this->assertSame(25, $ctx->perPage);
    }

    public function test_per_page_above_maximum_is_rejected(): void
    {
        $this->expectException(ValidationException::class);

        $this->context(['per_page' => 5000]);
    }

    public function test_page_below_one_is_rejected(): void
    {
        $this->expectException(ValidationException::class);

        $this->context(['page' => 0]);
    }

    // ── Tenant isolation ────────────────────────────────────

    public function test_non_superadmin_cannot_switch_merchant(): void
    {
        $other = \App\Models\Merchant::create([
            'code'  => 'OTHER-CO',
            'name'  => 'Merchant Lain',
            'active' => true,
        ]);

        $operator = $this->operatorUser();

        $ctx = ReportContext::fromRequest(
            $this->request(['merchant_id' => $other->id]),
            $operator
        );

        // Merchant milik sendiri yang dipakai, param luar diabaikan.
        $this->assertSame($this->merchant->id, $ctx->merchantId);
    }

    public function test_superadmin_can_select_merchant(): void
    {
        $other = \App\Models\Merchant::create([
            'code'   => 'OTHER-CO',
            'name'   => 'Merchant Lain',
            'active' => true,
        ]);

        $ctx = $this->context(['merchant_id' => $other->id]);

        $this->assertSame($other->id, $ctx->merchantId);
    }

    public function test_superadmin_without_merchant_filter_scopes_to_all(): void
    {
        $ctx = $this->context();

        $this->assertNull($ctx->merchantId, 'SuperAdmin tanpa filter = semua merchant');
    }

    public function test_outlet_from_another_tenant_is_rejected(): void
    {
        $other = \App\Models\Merchant::create([
            'code'   => 'OTHER-CO',
            'name'   => 'Merchant Lain',
            'active' => true,
        ]);
        $foreignOutlet = Outlet::create([
            'merchant_id' => $other->id,
            'code'        => 'FOREIGN',
            'name'        => 'Outlet Asing',
            'active'      => true,
        ]);

        $this->expectException(ValidationException::class);

        $this->context(['outlet_id' => $foreignOutlet->id]);
    }

    public function test_terminal_from_another_tenant_is_rejected(): void
    {
        $other = \App\Models\Merchant::create([
            'code'   => 'OTHER-CO',
            'name'   => 'Merchant Lain',
            'active' => true,
        ]);
        $foreignOutlet = Outlet::create([
            'merchant_id' => $other->id,
            'code'        => 'FOREIGN',
            'name'        => 'Outlet Asing',
            'active'      => true,
        ]);
        $foreignTerminal = \App\Models\Terminal::create([
            'merchant_id'      => $other->id,
            'outlet_id'        => $foreignOutlet->id,
            'terminal_type_id' => \App\Models\TerminalType::where('code', '2')->firstOrFail()->id,
            'terminal_code'    => 'FOREIGN-GATE',
            'name'             => 'Gate Asing',
            'online'           => false,
            'active'           => true,
        ]);

        $this->expectException(ValidationException::class);

        $this->context(['terminal_id' => $foreignTerminal->id]);
    }

    public function test_own_outlet_and_terminal_are_accepted(): void
    {
        $ctx = $this->context([
            'outlet_id'   => $this->outletB->id,
            'terminal_id' => $this->terminalB->id,
        ]);

        $this->assertSame($this->outletB->id, $ctx->outletId);
        $this->assertSame($this->terminalB->id, $ctx->terminalId);
    }

    // ─────────────────────────────────────────────────────────

    public function test_meta_contains_wib_timezone_and_range(): void
    {
        $meta = $this->context(['from' => '2026-11-01', 'to' => '2026-11-17'])->meta();

        $this->assertSame('2026-11-01', $meta['from']);
        $this->assertSame('2026-11-17', $meta['to']);
        $this->assertSame('Asia/Jakarta', $meta['timezone']);
        $this->assertSame(1, $meta['page']);
        $this->assertSame(25, $meta['per_page']);
    }

    public function test_range_bounds_are_bound_as_absolute_instants(): void
    {
        $ctx = $this->context(['from' => '2026-11-17', 'to' => '2026-11-17']);

        // Batas bawah = 2026-11-17 00:00 WIB = 2026-11-16 17:00 UTC.
        $this->assertSame('2026-11-16T17:00:00+00:00', $ctx->fromBound());
        // Batas atas eksklusif = 2026-11-18 00:00 WIB = 2026-11-17 17:00 UTC.
        $this->assertSame('2026-11-17T17:00:00+00:00', $ctx->toBound());
    }

    private function operatorUser(): User
    {
        $role = Role::where('code', 'Operator')->firstOrFail();
        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'Operator'])->save();

        return $user->fresh();
    }
}
