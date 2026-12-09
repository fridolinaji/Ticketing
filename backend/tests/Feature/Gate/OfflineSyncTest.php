<?php

namespace Tests\Feature\Gate;

use App\Models\Product;
use App\Models\Terminal;
use App\Models\Ticket;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F6.13 — Antrean offline (gate) disinkronkan lewat kontrak F3.
 *
 * Antrean offline **tidak membuat kontrak baru**: memakai `device_sync_batches`
 * + `SyncBatchService` yang sudah ada (F3), dengan **tipe item baru**
 * `ticket_redeem`.
 *
 * Yang dikunci:
 *  1. Batch `ticket_redeem` → tiket jadi terpakai (sama seperti redeem online).
 *  2. `batch_ref` sama → **tidak diproses dua kali** (idempotensi level batch).
 *  3. Tiket tenant lain → item **ditolak** (bukan Fatal error).
 *  4. Tiket yang sudah terpakai → item ditolak, kode 602.
 *  5. Batch tercatat di `device_sync_batches`.
 *  6. Endpoint web butuh **sesi staf** (401 tanpa login).
 *  7. Terminal tenant lain → 400 (isolasi tenant).
 *  8. Tipe item kartu (F3) **tidak rusak** (tanpa regresi).
 */
class OfflineSyncTest extends TestCase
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
            'ticket_no'    => 'TKL-OFF-'.str_pad((string) random_int(1, 999999), 6, '0', STR_PAD_LEFT),
            'qr_payload'   => 'TKL-OFF-000123',
            'amount'       => 40000,
            'purchased_at' => now()->subMinutes(5),
            'expired_at'   => now()->addHours(2),
            'status'       => 'active',
        ], $overrides));
    }

    /** @return array<string,mixed> */
    private function batchPayload(Ticket $ticket, string $batchRef = 'batch-off-001', array $extra = []): array
    {
        return array_merge([
            'batch_ref' => $batchRef,
            'terminal'  => 'pos-taman-kyai-langgeng-1-0051',
            'items'     => [
                [
                    'type'       => 'ticket_redeem',
                    'reff_no'    => $ticket->ticket_no,
                    'ticket_no'  => $ticket->ticket_no,
                    'scanned_at' => now()->toIso8601String(),
                ],
            ],
        ], $extra);
    }

    private function postBatch(array $payload, ?User $as = null)
    {
        $user = $as ?? $this->admin;

        return $this->actingAs($user)->postJson('/api/web/gate/sync/batch', $payload);
    }

    public function test_batch_ticket_redeem_menandai_tiket_terpakai(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->postBatch($this->batchPayload($ticket));

        $response->assertOk();

        $this->assertSame('applied', $response->json('data.status'));
        $this->assertSame(1, $response->json('data.accepted'));
        $this->assertSame(0, $response->json('data.rejected'));

        $this->assertNotNull($ticket->fresh()->redeemed_at);
        $this->assertSame('redeemed', $ticket->fresh()->status);
    }

    public function test_batch_ref_sama_tidak_menandai_tiket_dua_kali(): void
    {
        $ticket = $this->makeTicket();
        $payload = $this->batchPayload($ticket, 'batch-idempotent');

        $first = $this->postBatch($payload);
        $first->assertOk();

        // Tiket sengaja dikembalikan ke status aktif supaya efeknya terlihat:
        // kalau batch diproses dua kali, tiket akan terpakai ulang.
        $ticket->forceFill(['redeemed_at' => null, 'status' => 'active'])->save();

        $second = $this->postBatch($payload);
        $second->assertOk();

        $this->assertSame('applied', $second->json('data.status'));

        // ⭐ Batch kedua harus mengembalikan hasil lama, bukan memproses ulang.
        $this->assertSame(
            $first->json('data.received_at'),
            $second->json('data.received_at'),
            'Batch dengan batch_ref sama harus mengembalikan hasil lama.',
        );

        $this->assertNull($ticket->fresh()->redeemed_at);
    }

    public function test_tiket_tenant_lain_ditolak(): void
    {
        $ticket = $this->makeTicket();

        // ⭐ Buat merchant kedua supaya isolasi tenant benar-benar diuji.
        $otherMerchant = \App\Models\Merchant::create([
            'code'   => 'MERCHANT-LAIN',
            'name'   => 'Merchant Lain',
            'active' => true,
        ]);

        $ticket->forceFill(['merchant_id' => $otherMerchant->id])->save();

        $response = $this->postBatch($this->batchPayload($ticket));

        $response->assertOk();

        $this->assertSame('rejected', $response->json('data.status'));
        $this->assertSame(0, $response->json('data.accepted'));
        $this->assertSame(1, $response->json('data.rejected'));
        $this->assertNull($ticket->fresh()->redeemed_at);
    }

    public function test_tiket_sudah_terpakai_ditolak_per_item(): void
    {
        $ticket = $this->makeTicket(['redeemed_at' => now()->subMinute(), 'status' => 'redeemed']);

        $response = $this->postBatch($this->batchPayload($ticket));

        $response->assertOk();

        $this->assertSame('rejected', $response->json('data.status'));
        $this->assertSame(1, $response->json('data.rejected'));
        // ⭐ Kosakata kode item tetap F3 (Prepaid); kode aturan tiket
        //   (601/602) dibawa di `gate_code`.
        $this->assertSame(65535, (int) $response->json('data.results.0.code'));
        $this->assertSame(602, (int) $response->json('data.results.0.gate_code'));
    }

    public function test_batch_tersimpan_di_device_sync_batches(): void
    {
        $ticket = $this->makeTicket();

        $this->postBatch($this->batchPayload($ticket, 'batch-tersimpan'))->assertOk();

        $batch = \App\Models\DeviceSyncBatch::where('batch_ref', 'batch-tersimpan')->first();

        $this->assertNotNull($batch);
        $this->assertSame('applied', $batch->status);
        $this->assertSame(1, $batch->item_count);
        $this->assertSame((int) $this->admin->merchant_id, (int) $batch->merchant_id);
    }

    public function test_web_sync_menolak_tanpa_login(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->postJson('/api/web/gate/sync/batch', $this->batchPayload($ticket));

        $response->assertStatus(401);
    }

    public function test_web_sync_menolak_terminal_tenant_lain(): void
    {
        $ticket = $this->makeTicket();

        $response = $this->actingAs($this->admin)->postJson('/api/web/gate/sync/batch', array_merge(
            $this->batchPayload($ticket),
            ['terminal' => 'TERMINAL-LAIN'],
        ));

        $response->assertStatus(400);
    }

    public function test_tipe_item_kartu_f3_tidak_rusak(): void
    {
        // ⭐ Regresi: kontrak F3 untuk kartu harus tetap jalan.
        $response = $this->postBatch([
            'batch_ref' => 'batch-kartu-f3',
            'terminal'  => 'pos-taman-kyai-langgeng-1-0051',
            'items'     => [
                [
                    'type'         => 'close_cashier',
                    'reff_no'      => 'CASHIER-001',
                    'amount'       => 0,
                    'card_number'  => '',
                ],
            ],
        ]);

        $response->assertOk();
        $this->assertSame('applied', $response->json('data.status'));
        $this->assertSame(1, $response->json('data.accepted'));
    }
}
