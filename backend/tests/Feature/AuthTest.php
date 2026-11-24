<?php

namespace Tests\Feature;

use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Role;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * Login admin memakai `username` (wire contract existing), password ter-hash,
 * dan proteksi brute-force. Pesan error TIDAK boleh membocorkan apakah user ada.
 */
class AuthTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        $this->admin = User::where('username', 'admin')->first();
    }

    public function test_login_page_is_reachable(): void
    {
        $this->get('/login')->assertOk()->assertSee('Ticketing Wahana');
    }

    public function test_dashboard_requires_login(): void
    {
        $this->get('/dashboard')->assertRedirect('/login');
    }

    public function test_admin_can_login_with_username_and_password(): void
    {
        $response = $this->post('/login', [
            'username' => 'admin',
            'password' => env('SEED_ADMIN_PASSWORD'),
        ]);
        $response->assertRedirect('/dashboard');
        $this->assertAuthenticatedAs($this->admin);
    }

    public function test_last_login_at_is_recorded(): void
    {
        $this->post('/login', ['username' => 'admin', 'password' => env('SEED_ADMIN_PASSWORD')]);
        $this->assertNotNull($this->admin->fresh()->last_login_at);
    }

    public function test_wrong_password_is_rejected(): void
    {
        $this->post('/login', ['username' => 'admin', 'password' => 'salah-sekali']);
        $this->assertGuest();
    }

    public function test_error_message_does_not_leak_user_existence(): void
    {
        $a = $this->post('/login', ['username' => 'admin', 'password' => 'salah']);
        $b = $this->post('/login', ['username' => 'tidak-ada', 'password' => 'salah']);
        $this->assertSame(
            $a->getSession()->get('errors')->first(),
            $b->getSession()->get('errors')->first(),
            'pesan error harus identik untuk user ada maupun tidak'
        );
    }

    public function test_inactive_user_cannot_login(): void
    {
        $this->admin->forceFill(['is_active' => false])->save();
        $this->post('/login', ['username' => 'admin', 'password' => env('SEED_ADMIN_PASSWORD')]);
        $this->assertGuest();
    }

    public function test_brute_force_is_throttled(): void
    {
        for ($i = 0; $i < 5; $i++) {
            $this->post('/login', ['username' => 'admin', 'password' => 'salah']);
        }

        // ⭐ P0-6 — `throttle:login` kini memblokir percobaan ke-6 **sebelum**
        //   password dicek ⇒ responsnya 429, bukan error validasi.
        //   Inilah perilaku yang diinginkan: brute force terputus, dan admin
        //   yang lockout 1 menit lalu bisa login lagi.
        $r = $this->post('/login', ['username' => 'admin', 'password' => env('SEED_ADMIN_PASSWORD')]);
        $r->assertStatus(429);

        // Percobaan ke-6 diblokir walau password benar.
        $this->assertGuest();
    }

    public function test_logout_ends_session(): void
    {
        $this->post('/login', ['username' => 'admin', 'password' => env('SEED_ADMIN_PASSWORD')]);
        $this->post('/logout')->assertRedirect('/login');
        $this->assertGuest();
    }
}
