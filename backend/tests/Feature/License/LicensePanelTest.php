<?php

namespace Tests\Feature\License;

use App\Models\Role;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F5.8 — Panel lisensi `/admin/license`.
 *
 * Aturan:
 *  - Halaman **hanya** Super Admin (permission `license.view`); role lain → 403 (bukan sekadar menu hilang).
 *  - Tanpa login → redirect ke login.
 *  - ⭐ **Halaman tidak punya data sendiri**: angka status/device/event diambil dari
 *    endpoint API lisensi (sumber tunggal), bukan dihitung di Blade/JS.
 *  - Menu sidebar "Lisensi" hanya muncul bila punya permission.
 */
class LicensePanelTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        $this->admin = User::where('username', 'admin')->firstOrFail();
    }

    private function asRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();
        $this->admin->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();

        return $this->admin->fresh();
    }

    public function test_halaman_lisensi_200_untuk_super_admin(): void
    {
        $this->actingAs($this->admin)->get('/admin/license')->assertOk();
    }

    public function test_halaman_lisensi_403_untuk_operator(): void
    {
        $this->actingAs($this->asRole('Operator'))->get('/admin/license')->assertForbidden();
    }

    public function test_halaman_lisensi_403_untuk_finance(): void
    {
        $this->actingAs($this->asRole('Finance'))->get('/admin/license')->assertForbidden();
    }

    public function test_halaman_lisensi_403_untuk_outlet(): void
    {
        $this->actingAs($this->asRole('Outlet'))->get('/admin/license')->assertForbidden();
    }

    public function test_tanpa_login_diarahkan_ke_login(): void
    {
        $this->get('/admin/license')->assertRedirect('/login');
    }

    public function test_sidebar_menampilkan_menu_lisensi_hanya_bila_punya_permission(): void
    {
        // Super Admin -> link menu "Lisensi" ada di sidebar.
        $html = $this->actingAs($this->admin)->get('/dashboard')->getContent();
        $this->assertStringContainsString('/admin/license', $html);

        // Outlet -> link menu "Lisensi" TIDAK ada.
        // ⭐ Dicek via href (bukan teks "Lisensi") — dashboard menampilkan banner
        //    lisensi, jadi teksnya selalu ada untuk semua role.
        $html = $this->actingAs($this->asRole('Outlet'))->get('/dashboard')->getContent();
        $this->assertStringNotContainsString('/admin/license', $html);
    }

    public function test_halaman_memuat_form_redeem_kode(): void
    {
        $html = $this->actingAs($this->admin)->get('/admin/license')->getContent();

        $this->assertStringContainsString('Kode aktivasi', $html);
        $this->assertStringContainsString('name="code"', $html);
    }

    /**
     * ⭐ Guardrail "no data of its own": sumber angka panel harus endpoint API,
     * bukan perhitungan di dalam Blade/JS.
     */
    public function test_halaman_mengambil_data_dari_endpoint_api(): void
    {
        $html = $this->actingAs($this->admin)->get('/admin/license')->getContent();

        $this->assertStringContainsString('/api/license/', $html, 'Panel lisensi harus mengambil data dari endpoint API.');
        $this->assertMatchesRegularExpression(
            '#<script type="application/json" id="license-config">(.*?)</script>#s',
            $html,
            'Config harus berada di blok script application/json (bukan atribut x-data).',
        );

        preg_match('#<script type="application/json" id="license-config">(.*?)</script>#s', $html, $m);
        $config = json_decode($m[1], true);
        $this->assertIsArray($config, 'JSON config panel lisensi tidak valid.');
        $this->assertArrayHasKey('statusEndpoint', $config);

        // Atribut x-data tidak boleh memuat kutip mentah (bug F4.7 yang pernah membuat halaman kosong).
        preg_match('/x-data="([^"]*)"/', $html, $attr);
        $this->assertNotEmpty($attr);
        $this->assertStringNotContainsString('"', $attr[1]);
        $this->assertStringContainsString('.textContent', $attr[1]);
    }
}
