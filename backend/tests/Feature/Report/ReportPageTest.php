<?php

namespace Tests\Feature\Report;

use App\Support\Report\DashboardRegistry;
use App\Support\Report\ReportRegistry;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Route;
use Tests\TestCase;

/**
 * ⭐ F4.7 — UI admin: shell + sidebar per permission, 22 halaman laporan,
 * 9 widget dashboard.
 *
 * ⭐ Guardrail paling penting: setiap endpoint di registry WAJIB benar-benar ada
 * sebagai route, dan permission di registry WAJIB sama dengan permission
 * route API-nya. Kalau tidak, halaman terbuka tapi fetch-nya 403 — bug
 * yang tidak terlihat sampai user membuka halaman itu.
 */
class ReportPageTest extends TestCase
{
    use RefreshDatabase;
    use ReportFixtures;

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
            'code'          => 'TanpaIzinUI',
            'name'          => 'Tanpa Izin UI',
            'landing_route' => '/dashboard',
            'is_system'     => false,
        ]);

        $user = $this->superAdmin();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'TanpaIzinUI'])->save();

        return $user->fresh();
    }

    // ── Registry guardrail ──────────────────────────────────

    public function test_every_registered_report_endpoint_exists_as_a_route(): void
    {
        foreach (ReportRegistry::all() as $slug => $report) {
            $route = Route::getRoutes()->match(Request::create($report['endpoint'], 'GET'));

            $this->assertNotNull($route, "Endpoint laporan [{$slug}] tidak ada: {$report['endpoint']}");
        }
    }

    public function test_every_registered_widget_endpoint_exists_as_a_route(): void
    {
        foreach (DashboardRegistry::all() as $widget) {
            $route = Route::getRoutes()->match(Request::create($widget['endpoint'], 'GET'));

            $this->assertNotNull($route, "Endpoint widget [{$widget['slug']}] tidak ada: {$widget['endpoint']}");
        }
    }

    public function test_registry_permission_matches_the_api_route_permission(): void
    {
        foreach (ReportRegistry::all() as $slug => $report) {
            $route = Route::getRoutes()->match(Request::create($report['endpoint'], 'GET'));

            $middleware = $route->gatherMiddleware();

            $permission = null;
            foreach ($middleware as $m) {
                if (is_string($m) && str_starts_with($m, 'permission:')) {
                    $permission = substr($m, strlen('permission:'));
                }
            }

            $this->assertSame(
                $report['permission'],
                $permission,
                "Permission registry [{$slug}] tidak sama dengan permission route API-nya.",
            );
        }
    }

    public function test_widget_registry_permission_matches_the_api_route_permission(): void
    {
        foreach (DashboardRegistry::all() as $widget) {
            $route = Route::getRoutes()->match(Request::create($widget['endpoint'], 'GET'));

            $permission = null;
            foreach ($route->gatherMiddleware() as $m) {
                if (is_string($m) && str_starts_with($m, 'permission:')) {
                    $permission = substr($m, strlen('permission:'));
                }
            }

            $this->assertSame(
                $widget['permission'],
                $permission,
                "Permission widget [{$widget['slug']}] tidak sama dengan permission route API-nya.",
            );
        }
    }

    public function test_registry_covers_all_report_routes(): void
    {
        $registered = collect(ReportRegistry::all())->pluck('endpoint')->all();

        $apiReports = collect(Route::getRoutes()->getRoutes())
            ->filter(fn ($r) => str_starts_with($r->uri(), 'api/reports/')
                && ! str_starts_with($r->uri(), 'api/reports/dashboard/')
                && ! str_starts_with($r->uri(), 'api/reports/export/'))
            ->map(fn ($r) => '/'.$r->uri())
            ->values()
            ->all();

        foreach ($apiReports as $uri) {
            $this->assertContains($uri, $registered, "Route API [{$uri}] belum punya halaman UI.");
        }
    }

    // ── Halaman laporan ─────────────────────────────────────

    public function test_all_report_pages_render_for_superadmin(): void
    {
        foreach (ReportRegistry::all() as $slug => $report) {
            $response = $this->actingAs($this->superAdmin())
                ->get("/admin/reports/{$slug}");

            $response->assertStatus(200);
            $response->assertSee($report['title']);
            $response->assertSee($report['endpoint'], escape: false);
        }
    }

    public function test_unknown_report_slug_returns_404(): void
    {
        $this->actingAs($this->superAdmin())
            ->get('/admin/reports/tidak-ada')
            ->assertStatus(404);
    }

    public function test_report_page_requires_authentication(): void
    {
        $this->get('/admin/reports/revenue-report')->assertStatus(302);
    }

    public function test_report_page_deny_user_without_permission(): void
    {
        $user = $this->userWithoutAnyPermission();

        $this->actingAs($user)->get('/admin/reports/revenue-report')->assertStatus(403);
        $this->actingAs($user)->get('/admin/reports/card-balance-report')->assertStatus(403);
    }

    public function test_report_page_denied_for_role_without_report_permission(): void
    {
        // Role Outlet TIDAK punya report.revenue → harus 403 (fail-closed di server).
        $this->actingAs($this->userWithRole('Outlet'))
            ->get('/admin/reports/revenue-report')
            ->assertStatus(403);
    }

    public function test_report_page_allowed_for_role_with_permission(): void
    {
        // Outlet punya report.card & report.transaction.
        $this->actingAs($this->userWithRole('Outlet'))
            ->get('/admin/reports/card-balance-report')
            ->assertStatus(200);

        $this->actingAs($this->userWithRole('Outlet'))
            ->get('/admin/reports/ticket-report')
            ->assertStatus(200);
    }

    // ── Sidebar per permission ───────────────────────────────

    public function test_sidebar_only_lists_reports_the_user_may_access(): void
    {
        $response = $this->actingAs($this->userWithRole('Outlet'))
            ->get('/dashboard');

        $response->assertStatus(200);
        $response->assertSee('Saldo Kartu');        // report.card ✓
        $response->assertDontSee('Laporan Pendapatan'); // report.revenue ✗
    }

    public function test_sidebar_lists_all_reports_for_superadmin(): void
    {
        $response = $this->actingAs($this->superAdmin())->get('/dashboard');

        $response->assertStatus(200);

        foreach (ReportRegistry::all() as $report) {
            $response->assertSee($report['title']);
        }
    }

    // ── Guardrail: config JSON harus valid & tidak merusak atribut HTML ──

    /**
     * ⭐ REGRESSION GUARD — JSON config harus berada di blok
     * `<script type="application/json">`, BUKAN di dalam atribut `x-data`.
     *
     * `json_encode()` tidak meng-escape kutip struktural JSON, jadi JSON di
     * atribut HTML membuat atribut terpotong → Alpine gagal inisialisasi →
     * halaman tampil KOSONG tanpa error yang terlihat. Bug ini hanya
     * ketahuan lewat browser, jadi harus dikunci di test.
     */
    public function test_report_page_json_config_is_valid_and_attribute_is_not_broken(): void
    {
        $html = $this->actingAs($this->superAdmin())
            ->get('/admin/reports/revenue-report')
            ->getContent();

        $this->assertMatchesRegularExpression(
            '#<script type="application/json" id="report-config">(.*?)</script>#s',
            $html,
            'blok JSON config laporan tidak ada.',
        );

        preg_match('#<script type="application/json" id="report-config">(.*?)</script>#s', $html, $m);
        $config = json_decode($m[1], true);

        $this->assertIsArray($config, 'JSON config laporan tidak valid.');
        $this->assertSame('/api/reports/revenue/revenue-report', $config['endpoint']);
        $this->assertNotEmpty($config['columns']);

        // ⭐ Atribut x-data TIDAK boleh memuat kutip mentah (menandakan JSON mentah di atribut).
        preg_match('/x-data="([^"]*)"/', $html, $attr);
        $this->assertNotEmpty($attr, 'atribut x-data tidak ditemukan.');
        $this->assertStringNotContainsString('"', $attr[1], 'atribut x-data memuat kutip mentah.');
        $this->assertStringContainsString('report-config', $attr[1]);
        // ⭐ WAJIB `.textContent` — `JSON.parse(element)` gagal: "[object HTMLElement] is not valid JSON".
        $this->assertStringContainsString('.textContent', $attr[1]);
    }

    public function test_dashboard_json_config_is_valid_and_attribute_is_not_broken(): void
    {
        $html = $this->actingAs($this->superAdmin())
            ->get('/dashboard')
            ->getContent();

        $this->assertMatchesRegularExpression(
            '#<script type="application/json" id="dashboard-widgets">(.*?)</script>#s',
            $html,
            'blok JSON config dashboard tidak ada.',
        );

        preg_match('#<script type="application/json" id="dashboard-widgets">(.*?)</script>#s', $html, $m);
        $widgets = json_decode($m[1], true);

        $this->assertIsArray($widgets, 'JSON config dashboard tidak valid.');
        $this->assertNotEmpty($widgets);

        preg_match('/x-data="([^"]*)"/', $html, $attr);
        $this->assertNotEmpty($attr);
        $this->assertStringNotContainsString('"', $attr[1], 'atribut x-data memuat kutip mentah.');
        $this->assertStringContainsString('dashboard-widgets', $attr[1]);
        // ⭐ WAJIB `.textContent` — `JSON.parse(element)` gagal: "[object HTMLElement] is not valid JSON".
        $this->assertStringContainsString('.textContent', $attr[1]);
    }

    // ── Dashboard widget ─────────────────────────────────────

    public function test_dashboard_renders_widgets_allowed_by_permission(): void
    {
        $response = $this->actingAs($this->userWithRole('Outlet'))->get('/dashboard');

        $response->assertStatus(200);
        $response->assertSee('/api/reports/dashboard/visitor-graph', escape: false);
        $response->assertDontSee('/api/reports/dashboard/summary', escape: false);
    }

    public function test_dashboard_renders_all_widgets_for_superadmin(): void
    {
        $response = $this->actingAs($this->superAdmin())->get('/dashboard');

        $response->assertStatus(200);

        foreach (DashboardRegistry::all() as $widget) {
            $response->assertSee($widget['endpoint'], escape: false);
        }
    }
}
