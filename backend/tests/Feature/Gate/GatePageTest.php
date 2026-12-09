<?php

namespace Tests\Feature\Gate;

use App\Models\Merchant;
use App\Models\Role;
use App\Models\Terminal;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ F6.12 — Halaman web app (gate/loket) + PWA shell.
 *
 * Aturan:
 *  1. `/gate` butuh login + permission `transaction.redeem`.
 *  2. `/loket` butuh login + permission `transaction.topup`.
 *  3. Halaman memuat manifest PWA + service worker (bisa di-install & offline).
 *  4. Halaman hanya menampilkan terminal **milik tenant pemanggil**.
 */
class GatePageTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
    }

    /**
     * Buat user dengan role tertentu (untuk uji RBAC).
     */
    private function userWithRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();

        $user = User::where('username', 'user-'.$roleCode)->first();
        if ($user) {
            return $user;
        }

        $admin = $this->admin;

        $created = new User();
        $created->merchant_id = $admin->merchant_id;
        $created->outlet_id = $admin->outlet_id;
        $created->username = 'user-'.$roleCode;
        $created->full_name = 'User '.$roleCode;
        $created->email = strtolower($roleCode).'@ecopark.local';
        $created->password_hash = Hash::make('rahasia-uji');
        $created->user_type = 'admin';
        $created->role_id = $role->id;
        $created->role_name = $roleCode;
        $created->save();

        return $created;
    }

    public function test_halaman_gate_bisa_diakses_admin(): void
    {
        $response = $this->actingAs($this->admin)->get('/gate');

        $response->assertOk();
        $response->assertSee('manifest.webmanifest', false);
        $response->assertSee('/sw.js', false);
        $response->assertSee('bridge-url', false);
        $response->assertSee('GATE', false);
    }

    public function test_halaman_gate_menolak_user_tanpa_permission_redeem(): void
    {
        // Finance: tidak punya `transaction.redeem`.
        $finance = $this->userWithRole('Finance');

        $this->actingAs($finance)->get('/gate')->assertForbidden();
    }

    public function test_halaman_gate_menolak_tanpa_login(): void
    {
        $this->get('/gate')->assertRedirect('/login');
    }

    public function test_halaman_loket_bisa_diakses_outlet(): void
    {
        // Outlet punya `transaction.topup`.
        $outlet = $this->userWithRole('Outlet');

        $this->actingAs($outlet)->get('/loket')->assertOk();
    }

    public function test_halaman_loket_menolak_finance(): void
    {
        $finance = $this->userWithRole('Finance');

        $this->actingAs($finance)->get('/loket')->assertForbidden();
    }

    public function test_daftar_terminal_hanya_milik_tenant(): void
    {
        $tenantLain = Merchant::create([
            'code' => 'TENANTLAIN',
            'name' => 'Tenant Lain',
        ]);

        $terminalTypeId = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->value('terminal_type_id');

        Terminal::create([
            'merchant_id'     => $tenantLain->id,
            'terminal_type_id' => $terminalTypeId,
            'terminal_code'   => 'GATE-X',
            'name'            => 'Terminal Tenant Lain',
            'active'          => true,
        ]);

        $response = $this->actingAs($this->admin)->get('/gate');

        $response->assertOk();
        $response->assertDontSee('GATE-X', false);
        $response->assertSee('pos-taman-kyai-langgeng-1-0051', false);
    }

    public function test_manifest_pwa_valid(): void
    {
        $path = public_path('manifest.webmanifest');

        $this->assertFileExists($path);

        $manifest = json_decode((string) file_get_contents($path), true);

        $this->assertIsArray($manifest);
        $this->assertNotEmpty($manifest['name']);
        $this->assertSame('/gate', $manifest['start_url']);
        $this->assertSame('standalone', $manifest['display']);
        $this->assertNotEmpty($manifest['icons']);

        foreach ($manifest['icons'] as $icon) {
            $this->assertFileExists(public_path(ltrim($icon['src'], '/')));
        }
    }

    public function test_service_worker_tidak_mencache_api(): void
    {
        $source = (string) file_get_contents(public_path('sw.js'));

        $this->assertStringContainsString("startsWith('/api/')", $source);
        $this->assertStringContainsString('self.location.origin', $source);
    }
}
