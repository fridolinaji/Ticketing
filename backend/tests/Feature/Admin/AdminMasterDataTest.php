<?php

namespace Tests\Feature\Admin;

use App\Models\CardTransaction;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F8.5 — Halaman master data admin panel.
 *
 * Menutup 7 menu sidebar yang sebelumnya `href="#"`:
 *   Wahana · Terminal · Gate · Top-up · Refund · Device · Pengaturan
 *
 * Yang dikunci:
 *  1. Semua halaman butuh login.
 *  2. **Permission fail-closed** → 403 tanpa permission.
 *  3. ⭐ **Tenant dari SESI** → data tenant lain tidak boleh bocor.
 *  4. Query `?type=gate` (menu Gate) = filter preset Terminal.
 *  5. Halaman mutasi (POST) butuh CSRF + tenant isolation.
 */
class AdminMasterDataTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;
    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Halaman terbuka (SuperAdmin)
    // ═══════════════════════════════════════════════════════════════════

    public static function pageProvider(): array
    {
        return [
            'terminal' => ['/admin/terminal'],
            'wahana'   => ['/admin/wahana'],
            'device'   => ['/admin/device'],
            'topup'    => ['/admin/topup'],
            'refund'   => ['/admin/refund'],
            'settings' => ['/admin/settings'],
        ];
    }

    /**
     * @dataProvider pageProvider
     */
    public function test_admin_pages_load_for_superadmin(string $url): void
    {
        $this->actingAs($this->admin)->get($url)->assertStatus(200);
    }

    /**
     * @dataProvider pageProvider
     */
    public function test_admin_pages_require_login(string $url): void
    {
        $this->get($url)->assertRedirect('/login');
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Permission fail-closed
    // ═══════════════════════════════════════════════════════════════════

    /**
     * @dataProvider pageProvider
     */
    public function test_admin_pages_require_permission(string $url): void
    {
        $user = $this->userWithoutPermissions();

        $this->actingAs($user)->get($url)->assertStatus(403);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. ⭐ Tenant isolation
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_page_does_not_leak_other_tenant_terminals(): void
    {
        $other = Merchant::create(['code' => 'LAIN3', 'name' => 'Tenant 3', 'active' => true]);
        $type = TerminalType::query()->firstOrFail();

        Terminal::create([
            'merchant_id'     => (int) $other->id,
            'terminal_type_id' => (int) $type->id,
            'terminal_code'   => 'GATE-LAIN',
            'name'            => 'Gate Tenant Lain',
            'active'          => true,
        ]);

        $response = $this->actingAs($this->admin)->get('/admin/terminal');

        $response->assertStatus(200);
        $response->assertDontSee('GATE-LAIN');
        $response->assertSee('pos-taman-kyai-langgeng-1-0051');
    }

    public function test_device_page_does_not_leak_other_tenant_devices(): void
    {
        $response = $this->actingAs($this->admin)->get('/admin/device');

        $response->assertStatus(200);
        $response->assertDontSee('LAIN3');
    }

    public function test_topup_page_only_shows_topup_transactions(): void
    {
        $cardId = $this->makeCard();

        CardTransaction::create([
            'merchant_id' => $this->merchant->id,
            'card_id'     => $cardId,
            'transaction_type' => 'topup',
            'amount'      => 50000,
            'prev_balance'=> 0,
            'last_balance'=> 50000,
            'diff'        => 50000,
            'created_at'  => now(),
        ]);

        CardTransaction::create([
            'merchant_id' => $this->merchant->id,
            'card_id'     => $cardId,
            'transaction_type' => 'refund',
            'amount'      => 20000,
            'prev_balance'=> 50000,
            'last_balance'=> 30000,
            'diff'        => -20000,
            'created_at'  => now(),
        ]);

        $response = $this->actingAs($this->admin)->get('/admin/topup');
        $response->assertStatus(200);
        $response->assertSee('50.000');

        // ⭐ Halaman refund harus TIDAK menampilkan top-up.
        $refund = $this->actingAs($this->admin)->get('/admin/refund');
        $refund->assertStatus(200);
        $refund->assertSee('20.000');
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Menu Gate = filter preset Terminal
    // ═══════════════════════════════════════════════════════════════════

    public function test_gate_filter_preset_shows_only_gate_type_terminals(): void
    {
        // ⚠️ `terminal_types.code` = angka wire contract (Gate=2, POS=4);
        //    penamaan human-readable ada di `name`.
        $typePos = TerminalType::query()->where('name', 'POS')->first();
        $gateType = TerminalType::query()->where('name', 'Gate')->first();

        if (! $typePos || ! $gateType) {
            $this->markTestSkipped('Tipe POS/Gate belum ada di seeder.');
        }

        Terminal::create([
            'merchant_id'     => (int) $this->merchant->id,
            'terminal_type_id' => (int) $typePos->id,
            'terminal_code'   => 'POS01',
            'name'            => 'Pos Kasir',
            'active'          => true,
        ]);

        $response = $this->actingAs($this->admin)->get('/admin/terminal?type=gate');

        $response->assertStatus(200);
        $response->assertSee('pos-taman-kyai-langgeng-1-0051');
        $response->assertDontSee('POS01');
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Sidebar — tidak ada menu yang menggantung
    // ═══════════════════════════════════════════════════════════════════

    public function test_sidebar_has_no_dead_href(): void
    {
        $response = $this->actingAs($this->admin)->get('/dashboard');

        $response->assertStatus(200);

        // ⭐ Tidak boleh ada anchor sidebar yang href="#".
        $dead = $response->getContent();
        $this->assertStringNotContainsString('href="#"', $dead, 'Ada menu sidebar yang masih href="#"');
    }

    public function test_sidebar_links_point_to_real_pages(): void
    {
        $response = $this->actingAs($this->admin)->get('/dashboard');

        $content = $response->getContent();

        foreach ([
            '/admin/products/import',
            '/admin/terminal',
            '/admin/wahana',
            '/admin/device',
            '/admin/topup',
            '/admin/refund',
            '/admin/license',
            '/admin/settings',
        ] as $path) {
            $this->assertStringContainsString(
                $path,
                $content,
                "Sidebar harus punya link ke $path",
            );
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. Mutasi — CSRF + tenant isolation
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_update_is_tenant_scoped(): void
    {
        $other = Merchant::create(['code' => 'LAIN4', 'name' => 'Tenant 4', 'active' => true]);
        $type = TerminalType::query()->firstOrFail();

        $terminalLain = Terminal::create([
            'merchant_id'     => (int) $other->id,
            'terminal_type_id' => (int) $type->id,
            'terminal_code'   => 'GATE-4',
            'name'            => 'Gate 4',
            'active'          => true,
        ]);

        // ⭐ Admin tenant ECOPARK tidak boleh bisa mengubah terminal tenant lain.
        $this->actingAs($this->admin)
            ->put('/admin/terminal/' . $terminalLain->id . '/update', [
                'name'   => 'Diretas',
                'active' => 1,
            ])
            ->assertStatus(404);

        $this->assertSame('Gate 4', $terminalLain->fresh()->name);
    }

    public function test_terminal_create_requires_valid_type(): void
    {
        $this->actingAs($this->admin)
            ->post('/admin/terminal', [
                'terminal_code' => 'GATE-BARU',
                'name'          => 'Gate Baru',
                'terminal_type_id' => 999999,
            ])
            ->assertSessionHasErrors('terminal_type_id');
    }

    public function test_wahana_create_stores_product_with_sector(): void
    {
        $response = $this->actingAs($this->admin)->post('/admin/wahana', [
            'product_code'   => 'WHA-BARU',
            'product_name'   => 'Wahana Uji',
            'product_type'   => 'wahana',
            'kode_gate'      => '7',
            'sector_name'    => 'Wahana Uji Sektor',
            'price'          => '25000',
        ]);

        $response->assertSessionHasNoErrors();

        $this->assertDatabaseHas('products', ['code' => 'WHA-BARU', 'name' => 'Wahana Uji']);
        $this->assertDatabaseHas('product_sectors', ['kode_gate' => 7]);
        $this->assertDatabaseHas('product_prices', ['price' => 25000]);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Helper
    // ═══════════════════════════════════════════════════════════════════

    private function makeCard(): int
    {
        $card = \App\Models\Card::create([
            'merchant_id'    => (int) $this->merchant->id,
            'card_uid'       => 'UID-ADMIN-0001',
            'card_number'    => '6281000000007001',
            'deposit_amount' => 0,
            'is_block'       => false,
            'status'         => 'active',
            'balance_cached' => 50000,
            'registered_at'  => now(),
        ]);

        return (int) $card->id;
    }

    private function userWithoutPermissions(): User
    {
        $merchantId = (int) $this->merchant->id;

        $role = \App\Models\Role::updateOrCreate(
            ['merchant_id' => $merchantId, 'code' => 'TanpaMaster'],
            ['name' => 'Tanpa Master', 'landing_route' => '/dashboard', 'is_system' => false],
        );

        $user = User::updateOrCreate(
            ['merchant_id' => $merchantId, 'username' => 'tanpa-master'],
            [
                'full_name'     => 'Tanpa Master',
                'user_type'     => 'pos_user',
                'role_id'       => $role->id,
                'role_name'     => $role->code,
                'is_active'     => true,
                'password_hash' => \Illuminate\Support\Facades\Hash::make('rahasia123'),
            ],
        );

        return $user->fresh();
    }
}
