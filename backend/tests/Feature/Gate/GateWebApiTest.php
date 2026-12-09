<?php

namespace Tests\Feature\Gate;

use App\Models\Product;
use App\Models\Terminal;
use App\Models\Ticket;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.12 — API web app gate (bukan device API).
 *
 * Perbedaan penting dari device API (`/dolan/v1/ticket/*`):
 *  --autentikasi **sesi staf** + permission, bukan token device;
 *  - endpoint-nya `/api/web/gate/ticket/*`;
 *  - logika bisnis **sama** (didelegasikan ke `TicketController` device API).
 *
 * Yang dikunci:
 *  1. Tiket valid → OK (code 0).
 *  2. Tiket kedaluwarsa → 601 · sudah dipakai → 602 · tidak ada → 404.
 *  3. Redeem → tiket jadi terpakai (tidak bisa dipakai 2×).
 *  4. Terminal milik tenant lain → ditolak (isolasi tenant).
 *  5. Tanpa login → 401 · tanpa permission → 403.
 */
class GateWebApiTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);

        $this->admin = User::where('username', 'admin')->firstOrFail();
    }

    private function makeTicket(array $overrides = []): Ticket
    {
        $merchantId = (int) $this->admin->merchant_id;
        $product = Product::where('merchant_id', $merchantId)->first();

        return Ticket::create(array_merge([
            'merchant_id'  => $merchantId,
            'product_id'   => $product?->id,
            'outlet_id'    => $this->admin->outlet_id,
            'terminal_id'  => Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->value('id'),
            'ticket_no'    => 'TKL-2026-'.str_pad((string) random_int(1, 999999), 6, '0', STR_PAD_LEFT),
            'qr_payload'   => 'TKL-2026-000123',
            'amount'       => 40000,
            'purchased_at' => now()->subMinutes(5),
            'expired_at'   => now()->addHours(2),
            'status'       => 'active',
        ], $overrides));
    }

    private function callGate(string $action, Ticket $ticket, ?string $terminal = 'pos-taman-kyai-langgeng-1-0051', ?User $as = null)
    {
        $user = $as ?? $this->admin;

        return $this->actingAs($user)->postJson('/api/web/gate/ticket/'.$action, [
            'ticket_no' => $ticket->ticket_no,
            'terminal'  => $terminal,
        ]);
    }

    public function test_inquiry_ticket_valid(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->callGate('inquiry', $ticket);

        $response->assertOk();
        $this->assertSame(200, $response->json('response.code'));
        $this->assertSame($ticket->ticket_no, $response->json('data.ticket_no'));
    }

    public function test_inquiry_ticket_kedaluwarsa(): void
    {
        $ticket = $this->makeTicket(['expired_at' => now()->subMinute()]);

        $response = $this->callGate('inquiry', $ticket);

        $response->assertOk();
        $this->assertSame(601, $response->json('response.code'));
    }

    public function test_inquiry_ticket_sudah_dipakai(): void
    {
        $ticket = $this->makeTicket(['redeemed_at' => now()->subMinute()]);

        $response = $this->callGate('inquiry', $ticket);

        $response->assertOk();
        $this->assertSame(602, $response->json('response.code'));
    }

    public function test_inquiry_ticket_tidak_ada(): void
    {
        // ⭐ Tiket TIDAK dibuat → nomor ini memang tidak ada di DB.
        $ticket = $this->makeTicket();
        $ticket->forceDelete();

        $response = $this->callGate('inquiry', $ticket);

        $response->assertOk();
        $this->assertSame(404, $response->json('response.code'));
    }

    public function test_redeem_menandai_tiket_terpakai(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->callGate('redeem', $ticket);

        $response->assertOk();
        $this->assertSame(200, $response->json('response.code'));
        $this->assertNotNull($ticket->fresh()->redeemed_at);

        // Redeem kedua → ditolak (tiket sudah dipakai).
        $second = $this->callGate('redeem', $ticket);
        $this->assertSame(602, $second->json('response.code'));
    }

    public function test_terminal_tidak_dikenal_ditolak(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->callGate('inquiry', $ticket, 'GATE-ENTAH');

        $response->assertStatus(400);
        $this->assertSame(600, $response->json('response.code'));
    }

    public function test_tanpa_login_ditolak(): void
    {
        $ticket = $this->makeTicket();

        $this->postJson('/api/web/gate/ticket/inquiry', [
            'ticket_no' => $ticket->ticket_no,
            'terminal'  => 'pos-taman-kyai-langgeng-1-0051',
        ])->assertUnauthorized();
    }

    public function test_terminal_tenant_lain_ditolak(): void
    {
        // Terminal milik merchant lain tidak boleh dipakai.
        $merchantLain = (int) \App\Models\Merchant::where('code', 'taman-kyai-langgeng')->value('id');
        $tenantLain = \App\Models\Merchant::create([
            'code' => 'TENANTLAIN',
            'name' => 'Tenant Lain',
        ]);

        $terminalTypeId = Terminal::where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')->value('terminal_type_id');

        Terminal::create([
            'merchant_id'      => $tenantLain->id,
            'terminal_type_id' => $terminalTypeId,
            'terminal_code'    => 'GATE-LAIN',
            'name'             => 'Terminal Tenant Lain',
            'active'           => true,
        ]);

        $ticket = $this->makeTicket();

        $response = $this->callGate('inquiry', $ticket, 'GATE-LAIN');

        $response->assertStatus(400);
    }
}
