<?php

namespace Tests\Feature\Admin;

use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ FASE 5 — Writer mapping admin `gate_sectors`.
 *
 * `gate_sectors` = tabel pemetaan **terminal → product_sector** (sektor gate).
 * Selama ini tabel ini **hanya dibaca** (`AdminTerminalController::index` +
 * `GateScopeResolver`) — tidak ada writer. Tanpa writer, tidak ada cara admin
 * memetakan gerbang ke wahana ⇒ `GateScopeResolver` selalu fail-closed dan
 * gate tidak pernah bisa dipakai.
 *
 * Yang dikunci di fase ini:
 *  1. ⭐ **STOP condition** — Terminal Loket Wahana N & Gate N resolve ke
 *     `kode_gate` **SAMA** (satu wahana = satu bucket).
 *  2. ⭐ **R2** — terminal bertipe `Gate` → **maks 1 wahana**. Mapping kedua
 *     ke terminal Gate yang sama harus **ditolak** (bukan diam-diam menimpa).
 *  3. ⭐ **R1** — 1 wahana → **maks 1 `kode_gate`**. Wahana baru dengan
 *     `kode_gate` yang sudah dipakai harus **ditolak** dengan pesan jelas.
 *  4. Tenant isolation — mapping terminal tenant lain tidak boleh bocor.
 *  5. Permission fail-closed + CSRF.
 */
class AdminGateSectorMappingTest extends TestCase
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

    /** Terminal bertipe `Gate` (code '2' = Gate di wire contract existing). */
    private function gateTerminal(string $code = 'gate-tkl-test-1'): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name'             => 'Gerbang Uji',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => $code,
                'online'           => false,
                'active'           => true,
            ]
        );
    }

    /** Wahana + sektor (1 `kode_gate`). */
    private function wahana(string $code, int $kodeGate): array
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => $code],
            [
                'name'         => 'Wahana '.$code,
                'product_type' => 'wahana',
                'price'        => 50000,
                'active'       => true,
            ]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'kode_gate' => $kodeGate],
            ['quota_number' => 100, 'sector_name' => 'Sektor '.$kodeGate, 'active' => true]
        );

        // ⭐ Harga default WAJIB ada — `GateScopeResolver` fail-closed kalau
        //   produk gate belum punya harga (O2: tanpa harga = tak ada gate).
        ProductPrice::updateOrCreate(
            [
                'merchant_id' => $this->merchant->id,
                'product_id'  => $product->id,
                'price_type'  => 'default',
            ],
            ['price' => 50000, 'effective_from' => now()->subDay(), 'effective_to' => null]
        );

        return [$product, $sector];
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. ⭐ STOP condition — Loket Wahana N & Gate N → kode_gate SAMA
    // ═══════════════════════════════════════════════════════════════════

    public function test_loket_dan_gate_wahana_yang_sama_resolve_ke_kode_gate_sama(): void
    {
        $terminalLoket = $this->gateTerminal('pos-tkl-test-1');
        $terminalGate = $this->gateTerminal('gate-tkl-test-1');

        // ⭐ kode_gate 11 — seed reference memakai 1 & 2, dan
        //   `product_sectors` punya UNIQUE `(merchant_id, kode_gate)`.
        [, $sector] = $this->wahana('WHA-TEST-A', 11);

        // Wahana N punya 2 terminal fisik: 1 di loket, 1 di gerbang.
        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminalLoket->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminalGate->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        // ⭐ Hanya 2 mapping milik 2 terminal uji ini (seed punya 1 mapping lain).
        $this->assertSame(2, GateSector::whereIn('terminal_id', [$terminalLoket->id, $terminalGate->id])->count());

        // ⭐ Keduanya resolve ke `kode_gate` yang sama ⇒ 1 bucket (D1).
        $resolver = app(\App\Services\Card\GateScopeResolver::class);

        $scopeLoket = $resolver->forTerminal((int) $terminalLoket->id, (int) $this->merchant->id);
        $scopeGate = $resolver->forTerminal((int) $terminalGate->id, (int) $this->merchant->id);

        $this->assertSame(11, $scopeLoket->kodeGate);
        $this->assertSame($scopeLoket->kodeGate, $scopeGate->kodeGate);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. ⭐ R2 — terminal GATE → maks 1 wahana
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_gate_ditolak_mapping_wahana_kedua(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-r2');

        [, $sectorA] = $this->wahana('WHA-R2-A', 11);
        [, $sectorB] = $this->wahana('WHA-R2-B', 12);

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sectorA->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        // ⭐ Mapping kedua ke terminal Gate yang sama ⇒ DITOLAK.
        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sectorB->id,
                'quota_number'      => 100,
            ]);

        $response->assertSessionHasErrors('product_sector_id');

        $this->assertSame(1, GateSector::where('terminal_id', $terminal->id)->count());
    }

    public function test_terminal_non_gate_boleh_lebih_dari_satu_wahana(): void
    {
        // Terminal tipe POS (code '4') boleh punya beberapa wahana.
        $posType = TerminalType::where('code', '4')->firstOrFail();

        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => 'pos-tkl-multi'],
            [
                'terminal_type_id' => $posType->id,
                'name'             => 'Loket Multi',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => 'pos-tkl-multi',
                'online'           => false,
                'active'           => true,
            ]
        );

        [, $sectorA] = $this->wahana('WHA-POS-A', 21);
        [, $sectorB] = $this->wahana('WHA-POS-B', 22);

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sectorA->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sectorB->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $this->assertSame(2, GateSector::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Mapping boleh dihapus (perbaiki salah map)
    // ═══════════════════════════════════════════════════════════════════

    public function test_mapping_dapat_dihapus(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-del');
        [, $sector] = $this->wahana('WHA-DEL', 31);

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $mapping = GateSector::where('terminal_id', $terminal->id)->firstOrFail();

        $this->actingAs($this->admin)
            ->delete('/admin/terminal/'.$terminal->id.'/gate-sectors/'.$mapping->id)
            ->assertRedirect();

        $this->assertSame(0, GateSector::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Tenant isolation + validasi
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_tenant_lain_tidak_bisa_dimapping(): void
    {
        $other = Merchant::updateOrCreate(
            ['code' => 'tenant-lain'],
            ['name' => 'Tenant Lain']
        );

        $type = TerminalType::where('code', '2')->firstOrFail();

        $foreignTerminal = Terminal::updateOrCreate(
            ['merchant_id' => $other->id, 'terminal_code' => 'gate-tenant-lain'],
            [
                'terminal_type_id' => $type->id,
                'name'             => 'Gate Asing',
                'active'           => true,
            ]
        );

        [, $sector] = $this->wahana('WHA-ISO', 41);

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$foreignTerminal->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertStatus(404);

        $this->assertSame(0, GateSector::where('terminal_id', $foreignTerminal->id)->count());
    }

    public function test_mapping_menolak_sektor_dan_kuota_ngawur(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-val');

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => 999999,
                'quota_number'      => 100,
            ])
            ->assertSessionHasErrors('product_sector_id');

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => 1,
                'quota_number'      => -5,
            ])
            ->assertSessionHasErrors('quota_number');
    }

    public function test_mapping_butuh_login_dan_permission(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-auth');
        [, $sector] = $this->wahana('WHA-AUTH', 51);

        // Tanpa login ⇒ redirect.
        $this->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
            'product_sector_id' => $sector->id,
            'quota_number'      => 100,
        ])->assertRedirect('/login');

        $this->assertSame(0, GateSector::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Halaman admin menampilkan form mapping
    // ═══════════════════════════════════════════════════════════════════

    public function test_halaman_terminal_menampilkan_form_mapping(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-view');
        [, $sector] = $this->wahana('WHA-VIEW', 71);

        $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $response = $this->actingAs($this->admin)->get('/admin/terminal');

        $response->assertStatus(200);
        // ⭐ Form mapping ada (writer bisa dipakai dari UI).
        $response->assertSee('admin/terminal/'.$terminal->id.'/gate-sectors', false);
        // ⭐ Wahana terpetakan tampil sebagai badge "gate 71".
        $response->assertSee('gate 71', false);
    }

    // ═══════════════════════════════════════════════════════════════════
    // 6. ⭐ Permission mapping — `master.gate` saja HARUS cukup
    // ═══════════════════════════════════════════════════════════════════

    public function test_user_dengan_permission_master_gate_saja_bisa_memetakan(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-perm');
        [, $sector] = $this->wahana('WHA-PERM', 81);

        $user = $this->userWithPermissions(['master.gate']);

        // ⭐ Form mapping tampil di halaman Gate → user gate-only tak boleh
        //   terkunci 403 saat menyimpan.
        $this->actingAs($user)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertRedirect();

        $this->assertSame(1, GateSector::where('terminal_id', $terminal->id)->count());
    }

    public function test_user_tanpa_permission_ditolak_403(): void
    {
        $terminal = $this->gateTerminal('gate-tkl-noperm');
        [, $sector] = $this->wahana('WHA-NOPERM', 82);

        $user = $this->userWithPermissions([]);

        $this->actingAs($user)
            ->post('/admin/terminal/'.$terminal->id.'/gate-sectors', [
                'product_sector_id' => $sector->id,
                'quota_number'      => 100,
            ])
            ->assertStatus(403);

        $this->assertSame(0, GateSector::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 7. ⭐ R1 — 1 wahana → maks 1 `kode_gate`
    // ═══════════════════════════════════════════════════════════════════

    /**
     * User dengan daftar permission spesifik (role + permission rows).
     *
     * @param  array<int, string>  $codes
     */
    private function userWithPermissions(array $codes): User
    {
        $merchantId = (int) $this->merchant->id;

        $role = \App\Models\Role::updateOrCreate(
            ['merchant_id' => $merchantId, 'code' => 'MappedUser'],
            ['name' => 'Mapped User', 'landing_route' => '/dashboard', 'is_system' => false],
        );

        // Bersihkan permission lama role ini supaya deterministik.
        \DB::table('role_permissions')->where('role_id', $role->id)->delete();

        foreach ($codes as $code) {
            $permission = \App\Models\Permission::updateOrCreate(
                ['code' => $code],
                ['name' => $code, 'group' => 'master'],
            );

            \DB::table('role_permissions')->insert([
                'role_id'       => $role->id,
                'permission_id' => $permission->id,
            ]);
        }

        $user = User::updateOrCreate(
            ['merchant_id' => $merchantId, 'username' => 'mapped-user-'.implode('-', $codes ?: ['none'])],
            [
                'full_name'     => 'Mapped User',
                'user_type'     => 'pos_user',
                'role_id'       => $role->id,
                'role_name'     => $role->code,
                'is_active'     => true,
                'password_hash' => \Illuminate\Support\Facades\Hash::make('rahasia123'),
            ],
        );

        return $user->fresh();
    }

    public function test_wahana_baru_dengan_kode_gate_yang_sudah_dipakai_ditolak(): void
    {
        $this->wahana('WHA-R1', 61);

        // ⭐ Wahana kedua dengan `kode_gate` sama ⇒ DITOLAK dengan pesan jelas.
        $response = $this->actingAs($this->admin)->post('/admin/wahana', [
            'product_code'    => 'WHA-R1-DUP',
            'product_name'    => 'Wahana Duplikat',
            'product_type'    => 'wahana',
            'duration_minutes'=> 10,
            'kode_gate'       => 61,
            'sector_name'     => 'Sektor Duplikat',
            'quota_number'    => 50,
            'price'           => 25000,
        ]);

        $response->assertSessionHasErrors('kode_gate');

        $this->assertSame(
            1,
            ProductSector::where('merchant_id', $this->merchant->id)->where('kode_gate', 61)->count()
        );
    }
}
