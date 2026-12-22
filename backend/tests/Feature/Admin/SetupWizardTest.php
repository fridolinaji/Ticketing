<?php

namespace Tests\Feature\Admin;

use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Wizard setup gerbang & wahana (design doc 22 Des 2026, D2).
 *
 * 1 wizard, 4 langkah — menggantikan form terpisah yang bikin bingung.
 * ⭐ `kode_gate` & `terminal_code` DIBUAT OTOMATIS.
 *
 * Kontrak yang dijaga test ini:
 *  1. Wahana dibuat ⇒ `kode_gate` otomatis & tidak bentrok.
 *  2. Terminal dibuat ⇒ `terminal_code` otomatis (format `GTE-01`).
 *  3. Mapping terminal↔wahana dibuat ⇒ device bisa claim (fail-closed mapping).
 *  4. Halaman wizard bisa diakses admin & butuh login.
 */
class SetupWizardTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;
    private Merchant $merchant;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
        $this->merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    }

    public function test_halaman_wizard_bisa_diakses_admin(): void
    {
        $this->actingAs($this->admin)
            ->get(route('admin.setup'))
            ->assertOk()
            // ⭐ Blade wajib benar-benar merender 4 langkah (bukan 200 kosong).
            ->assertSee('Langkah 1')
            ->assertSee('Langkah 2')
            ->assertSee('Langkah 3')
            ->assertSee('Langkah 4')
            ->assertSee('Tambah Wahana')
            ->assertSee('Tambah Terminal')
            ->assertSee('Hubungkan Gerbang')
            ->assertSee('Terbitkan Kode Pairing Device');
    }

    public function test_halaman_terminal_dan_wahana_memiliki_link_ke_wizard(): void
    {
        // ⭐ Admin harus bisa menemukan wizard dari halaman lama.
        $this->actingAs($this->admin)
            ->get(route('admin.terminal.index'))
            ->assertOk()
            ->assertSee(route('admin.setup'));

        $this->actingAs($this->admin)
            ->get(route('admin.wahana.index'))
            ->assertOk()
            ->assertSee(route('admin.setup'));
    }

    public function test_halaman_wizard_menolak_tanpa_login(): void
    {
        $this->get(route('admin.setup'))->assertRedirect();
    }

    public function test_wizard_tambah_wahana_membuat_kode_gate_otomatis(): void
    {
        $this->actingAs($this->admin);

        $res = $this->post(route('admin.setup.wahana.store'), [
            'product_name' => 'Wahana Uji Wizard',
            'product_type' => 'wahana',
            'price' => 25000,
            'duration_minutes' => 10,
            'quota_number' => 100,
        ]);

        $res->assertRedirect();
        $product = Product::query()->where('name', 'Wahana Uji Wizard')->firstOrFail();
        $sector = ProductSector::query()
            ->where('product_id', $product->id)
            ->firstOrFail();
        $this->assertGreaterThan(0, $sector->kode_gate);
    }

    public function test_kode_gate_otomatis_tidak_bentrok_dengan_yang_lama(): void
    {
        $this->actingAs($this->admin);

        $existing = ProductSector::query()
            ->where('merchant_id', $this->merchant->id)
            ->max('kode_gate');

        $this->post(route('admin.setup.wahana.store'), [
            'product_name' => 'Wahana Anti Bentrok',
            'product_type' => 'wahana',
            'price' => 10000,
        ])->assertRedirect();

        $product = Product::query()->where('name', 'Wahana Anti Bentrok')->firstOrFail();
        $sector = ProductSector::query()->where('product_id', $product->id)->firstOrFail();

        $this->assertGreaterThan((int) $existing, $sector->kode_gate);
    }

    public function test_wizard_tambah_terminal_membuat_kode_terminal_otomatis(): void
    {
        $this->actingAs($this->admin);
        $gateType = TerminalType::query()->where('code', '2')->firstOrFail();

        $res = $this->post(route('admin.setup.terminal.store'), [
            'name' => 'Gerbang Wizard',
            'terminal_type_id' => $gateType->id,
        ]);

        $res->assertRedirect();
        $terminal = Terminal::query()->where('name', 'Gerbang Wizard')->firstOrFail();
        $this->assertMatchesRegularExpression('/^[A-Z]{2,4}-\d{2,}$/', $terminal->terminal_code);
    }

    public function test_wizard_tambah_terminal_menolak_nama_kosong(): void
    {
        $this->actingAs($this->admin);
        $gateType = TerminalType::query()->where('code', '2')->firstOrFail();

        $this->post(route('admin.setup.terminal.store'), [
            'name' => '',
            'terminal_type_id' => $gateType->id,
        ])->assertSessionHasErrors('name');
    }

    public function test_wizard_mapping_menghubungkan_terminal_ke_wahana(): void
    {
        $this->actingAs($this->admin);

        // ⭐ Pakai terminal & sector BARU — fixture sudah punya 1 mapping,
        //   dan `gate_sectors` punya unique (terminal_id, product_sector_id).
        $terminal = Terminal::query()->create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => TerminalType::query()->where('code', '2')->firstOrFail()->id,
            'terminal_code' => 'GTE-MAP-01',
            'name' => 'Gerbang Mapping Uji',
            'online' => true,
            'active' => true,
        ]);

        $product = Product::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $sector = ProductSector::query()->create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $product->id,
            'kode_gate' => 991,
            'quota_number' => 50,
            'sector_name' => 'Sektor Mapping Uji',
            'active' => true,
        ]);

        $res = $this->post(route('admin.setup.mapping.store'), [
            'terminal_id' => $terminal->id,
            'product_sector_id' => $sector->id,
            'quota_number' => 100,
        ]);

        $res->assertRedirect();
        $this->assertDatabaseHas('gate_sectors', [
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $terminal->id,
            'product_sector_id' => $sector->id,
        ]);
    }

    public function test_wizard_mapping_duplikat_tidak_beri_error_500(): void
    {
        $this->actingAs($this->admin);

        $terminal = Terminal::query()->create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => TerminalType::query()->where('code', '2')->firstOrFail()->id,
            'terminal_code' => 'GTE-DUP-01',
            'name' => 'Gerbang Duplikat Uji',
            'online' => true,
            'active' => true,
        ]);

        $product = Product::query()->where('merchant_id', $this->merchant->id)->firstOrFail();
        $sector = ProductSector::query()->create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $product->id,
            'kode_gate' => 992,
            'quota_number' => 50,
            'sector_name' => 'Sektor Duplikat Uji',
            'active' => true,
        ]);

        $payload = [
            'terminal_id' => $terminal->id,
            'product_sector_id' => $sector->id,
            'quota_number' => 100,
        ];

        // Submit 2× ⇒ harus tetap 302, bukan 500 (unique constraint).
        $this->post(route('admin.setup.mapping.store'), $payload)->assertRedirect();
        $this->post(route('admin.setup.mapping.store'), $payload)->assertRedirect();

        $this->assertSame(1, GateSector::query()
            ->where('terminal_id', $terminal->id)
            ->where('product_sector_id', $sector->id)
            ->count());
    }

    public function test_wizard_mapping_menolak_terminal_tenant_lain(): void
    {
        $this->actingAs($this->admin);

        $otherMerchant = Merchant::query()->where('id', '!=', $this->merchant->id)->first();

        if ($otherMerchant === null) {
            $this->markTestSkipped('hanya ada satu merchant di fixture.');
        }

        $otherTerminal = Terminal::query()
            ->where('merchant_id', $otherMerchant->id)
            ->first();

        if ($otherTerminal === null) {
            $this->markTestSkipped('tenant lain belum punya terminal.');
        }

        $sector = ProductSector::query()->where('merchant_id', $this->merchant->id)->firstOrFail();

        $this->post(route('admin.setup.mapping.store'), [
            'terminal_id' => $otherTerminal->id,
            'product_sector_id' => $sector->id,
        ])->assertNotFound();
    }
}
