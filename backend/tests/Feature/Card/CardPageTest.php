<?php

namespace Tests\Feature\Card;

use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F8.4 — Halaman mode kartu (3 layar).
 *
 * Layar:
 *  1. `/loket/kartu/registrasi` — registrasi kartu
 *  2. `/loket/kartu/topup`      — top-up 2 fase
 *  3. `/gate/kartu`             — gate mode kartu
 *
 * Yang dikunci:
 *  1. Semua halaman butuh login.
 *  2. Permission: loket butuh `transaction.topup`, gate butuh
 *    `transaction.redeem`.
 *  3. Halaman memuat Alpine component yang benar (`cardRegisterApp`,
 *    `cardTopupApp`, `cardGateApp`).
 *  4. Gate mode kartu memuat penanda bahwa palang tidak boleh dibuka saat
 *    saldo kurang.
 */
class CardPageTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
    }

    public function test_registrasi_kartu_page_requires_login(): void
    {
        $this->get('/loket/kartu/registrasi')->assertRedirect('/login');
    }

    public function test_topup_kartu_page_requires_login(): void
    {
        $this->get('/loket/kartu/topup')->assertRedirect('/login');
    }

    public function test_gate_kartu_page_requires_login(): void
    {
        $this->get('/gate/kartu')->assertRedirect('/login');
    }

    public function test_registrasi_kartu_page_loads(): void
    {
        $response = $this->actingAs($this->admin)->get('/loket/kartu/registrasi');

        $response->assertStatus(200);
        $response->assertSee('Registrasi Kartu', false);
        $response->assertSee('cardRegisterApp', false);
    }

    public function test_topup_kartu_page_loads(): void
    {
        $response = $this->actingAs($this->admin)->get('/loket/kartu/topup');

        $response->assertStatus(200);
        $response->assertSee('Top-up Kartu', false);
        $response->assertSee('cardTopupApp', false);
    }

    public function test_gate_kartu_page_loads(): void
    {
        $response = $this->actingAs($this->admin)->get('/gate/kartu');

        $response->assertStatus(200);
        $response->assertSee('cardGateApp', false);
        $response->assertSee('Potong', false);
    }

    public function test_gate_kartu_page_warns_barrier_not_opened_when_balance_insufficient(): void
    {
        $response = $this->actingAs($this->admin)->get('/gate/kartu');

        $response->assertStatus(200);
        // ⭐ Peringatan saldo kurang → gerbang tidak dibuka.
        $response->assertSee('TIDAK', false);
    }

    public function test_loket_kartu_pages_require_topup_permission(): void
    {
        $user = $this->userWithoutPermission('transaction.topup');

        $this->actingAs($user)->get('/loket/kartu/registrasi')->assertStatus(403);
        $this->actingAs($user)->get('/loket/kartu/topup')->assertStatus(403);
    }

    public function test_gate_kartu_page_requires_redeem_permission(): void
    {
        $user = $this->userWithoutPermission('transaction.redeem');

        $this->actingAs($user)->get('/gate/kartu')->assertStatus(403);
    }

    public function test_kartu_pages_are_linked_from_loket_and_gate(): void
    {
        // ⭐ Operator harus bisa menemukan layarnya dari halaman utama.
        $loket = $this->actingAs($this->admin)->get('/loket');
        $loket->assertStatus(200);
        $loket->assertSee('/loket/kartu/registrasi', false);
        $loket->assertSee('/loket/kartu/topup', false);

        $gate = $this->actingAs($this->admin)->get('/gate');
        $gate->assertStatus(200);
        $gate->assertSee('/gate/kartu', false);
    }

    private function userWithoutPermission(string $permission): User
    {
        $merchantId = (int) $this->admin->merchant_id;

        $role = \App\Models\Role::updateOrCreate(
            ['merchant_id' => $merchantId, 'code' => 'TanpaAksesKartu'],
            ['name' => 'Tanpa Akses Kartu', 'landing_route' => '/dashboard', 'is_system' => false],
        );

        $user = User::updateOrCreate(
            ['merchant_id' => $merchantId, 'username' => 'tanpa-akses-kartu'],
            [
                'full_name'     => 'Tanpa Akses Kartu',
                'user_type'     => 'pos_user',
                'role_id'       => $role->id,
                'role_name'     => $role->code,
                'is_active'     => true,
                'password_hash' => \Illuminate\Support\Facades\Hash::make('rahasia123'),
            ],
        );

        $this->assertFalse($user->fresh()->hasPermission($permission));

        return $user->fresh();
    }
}
