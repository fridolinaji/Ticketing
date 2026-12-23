<?php

namespace Tests\Feature\Admin;

use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ FASE 4 — Panel admin: terbitkan kode pairing device (Opsi A).
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 4.
 *
 * Yang dikunci di fase ini:
 *  1. ⭐ Admin bisa meminta kode pairing untuk 1 terminal Gate.
 *  2. ⭐ **Kode pairing TIDAK pernah ditampilkan lagi** — hanya SEKALI saat
 *     diterbitkan (admin harus langsung membacanya & meneruskannya ke operator).
 *  3. ⭐ **Device token / shared key TIDAK pernah tampil di panel admin** —
 *     itu hanya dikirim ke device lewat endpoint pairing.
 *  4. ⭐ Tenant isolation — terminal tenant lain ⇒ 404.
 *  5. ⭐ Terminal tanpa mapping gate ⇒ pairing DITOLAK dengan pesan jelas.
 *  6. ⭐ Permission fail-closed.
 */
class AdminDevicePairingTest extends TestCase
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

    // ═══════════════════════════════════════════════════════════════════
    // 1. Terbitkan kode
    // ═══════════════════════════════════════════════════════════════════

    public function test_admin_bisa_minta_kode_pairing(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-1');
        $this->mapToGate($terminal, 301);

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $response->assertRedirect();

        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();

        $this->assertSame((int) $this->merchant->id, (int) $row->merchant_id);
        $this->assertSame(301, (int) $row->kode_gate);
        $this->assertNull($row->consumed_at);
        $this->assertTrue($row->expires_at->isFuture());
    }

    public function test_kode_pairing_ditampilkan_hanya_sekali_di_flash(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-2');
        $this->mapToGate($terminal, 302);

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $response->assertRedirect();

        // ⭐ Kode hanya ada di session flash (satu kali).
        $session = $response->getSession();

        $this->assertNotNull($session->get('pairing_code'));
        // ⭐ 22 Des 2026: pairing code 8 karakter alfanumerik (bukan 6 digit).
        $this->assertMatchesRegularExpression(
            '/^[A-Za-z0-9]{8}$/',
            (string) $session->get('pairing_code')
        );
    }

    public function test_kode_pairing_tidak_muncul_setelah_refresh_halaman(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-refresh');
        $this->mapToGate($terminal, 310);

        $issued = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $issued->assertRedirect();
        $code = (string) $issued->getSession()->get('pairing_code');
        // ⭐ 22 Des 2026: pairing code 8 karakter alfanumerik (bukan 6 digit).
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', $code);

        $firstView = $this->actingAs($this->admin)->get('/admin/terminal');
        $firstView->assertOk()->assertSee($code);

        // Refresh berikutnya tidak boleh mengungkap ulang kode yang sama.
        $secondView = $this->actingAs($this->admin)->get('/admin/terminal');
        $secondView->assertOk()->assertDontSee($code);
    }

    public function test_admin_tidak_pernah_lihat_device_token_atau_shared_key(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-3');
        $this->mapToGate($terminal, 303);

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $session = $response->getSession();

        // ⭐ Panel admin hanya menampilkan KODE pairing, bukan kredensial device.
        $this->assertNull($session->get('device_token'));
        $this->assertNull($session->get('shared_key_hex'));
    }

    /**
     * ⭐ 23 Des 2026 (Opsi B) — panel admin boleh terbitkan kode pairing
     * untuk terminal bertipe LOKET, bukan cuma Gate.
     */
    public function test_admin_bisa_minta_kode_pairing_untuk_terminal_loket(): void
    {
        $type = TerminalType::where('code', '3')->firstOrFail();
        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => 'lok-pair-admin-1'],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Loket Admin Pairing',
                'online' => false,
                'active' => true,
            ]
        );
        $this->mapToGate($terminal, 321);

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $response->assertRedirect();
        $response->assertSessionHasNoErrors();

        $row = DevicePairingCode::where('terminal_id', $terminal->id)->firstOrFail();
        $this->assertSame(321, (int) $row->kode_gate);
        $this->assertNull($row->consumed_at);
    }

    public function test_terminal_tanpa_mapping_gate_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-unmapped');

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $response->assertRedirect();
        $response->assertSessionHasErrors();

        $this->assertSame(0, DevicePairingCode::where('terminal_id', $terminal->id)->count());
    }

    public function test_terminal_bertipe_pos_ditolak(): void
    {
        $type = TerminalType::where('code', '4')->firstOrFail();
        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => 'pos-pair-admin-4'],
            [
                'terminal_type_id' => $type->id,
                'name' => 'POS Pairing',
                'online' => false,
                'active' => true,
            ]
        );

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminal->id.'/pairing-code');

        $response->assertRedirect();
        $response->assertSessionHasErrors();

        $this->assertSame(0, DevicePairingCode::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Tenant isolation + permission
    // ═══════════════════════════════════════════════════════════════════

    public function test_terminal_tenant_lain_tidak_bisa_dipairing(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-tenant');

        // Terminal milik tenant lain.
        $tenantLain = Merchant::updateOrCreate(
            ['code' => 'tenant-lain-pairing'],
            ['name' => 'Tenant Lain', 'active' => true]
        );

        $type = TerminalType::where('code', '2')->firstOrFail();

        $terminalLain = Terminal::updateOrCreate(
            ['merchant_id' => $tenantLain->id, 'terminal_code' => 'gate-pair-tenant-lain'],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Gerbang Tenant Lain',
                'online' => false,
                'active' => true,
            ]
        );

        $response = $this->actingAs($this->admin)
            ->post('/admin/terminal/'.$terminalLain->id.'/pairing-code');

        // ⭐ 404 (bukan 403) ⇒ keberadaan objek tidak bocor.
        $response->assertNotFound();

        $this->assertSame(0, DevicePairingCode::where('terminal_id', $terminalLain->id)->count());
    }

    public function test_tanpa_login_ditolak(): void
    {
        $terminal = $this->gateTerminal('gate-pair-admin-guest');

        $this->post('/admin/terminal/'.$terminal->id.'/pairing-code')
            ->assertRedirect('/login');

        $this->assertSame(0, DevicePairingCode::where('terminal_id', $terminal->id)->count());
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. Halaman terminal menampilkan tombol pairing
    // ═══════════════════════════════════════════════════════════════════

    public function test_halaman_terminal_berisi_tombol_pairing(): void
    {
        $response = $this->actingAs($this->admin)->get('/admin/terminal');

        $response->assertOk();
        $response->assertSee('pairing-code', false);
    }

    // ── helper ──────────────────────────────────────────────────────────

    private function gateTerminal(string $code): Terminal
    {
        $type = TerminalType::where('code', '2')->firstOrFail();

        return Terminal::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_code' => $code],
            [
                'terminal_type_id' => $type->id,
                'name' => 'Gerbang Pairing Admin',
                'bank_code' => 'BCA',
                'bank_mid' => 'taman-kyai-langgeng',
                'bank_tid' => $code,
                'online' => false,
                'active' => true,
            ]
        );
    }

    private function mapToGate(Terminal $terminal, int $kodeGate): void
    {
        $product = Product::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'code' => 'WHA-PAIRADM-'.$kodeGate],
            [
                'name' => 'Wahana Pairing Admin '.$kodeGate,
                'product_type' => 'wahana',
                'price' => 50000,
                'active' => true,
            ]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => 50000, 'effective_from' => now()->subDay(), 'effective_to' => null]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'product_id' => $product->id, 'kode_gate' => $kodeGate],
            ['quota_number' => 100, 'sector_name' => 'Sektor '.$kodeGate, 'active' => true]
        );

        GateSector::updateOrCreate(
            ['merchant_id' => $this->merchant->id, 'terminal_id' => $terminal->id, 'product_sector_id' => $sector->id],
            ['quota_number' => 100]
        );
    }
}
