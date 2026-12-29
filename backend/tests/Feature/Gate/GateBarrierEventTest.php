<?php

namespace Tests\Feature\Gate;

use App\Http\Controllers\Api\Gate\GateBarrierController;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐⭐⭐ Jejak audit palang gate (P3.4 — 28 Des 2026).
 *
 * Yang dikunci:
 *  1. Tanpa device token ⇒ **401** (auth wajib).
 *  2. `manual_open` & `test` ⇒ baris `audit_logs` tertulis (entity_type
 *     `gate`, actor_type `device`).
 *  3. `event` di luar whitelist ⇒ **ditolak** (kode bisnis 600) & TIDAK
 *     menulis jejak.
 *  4. `ok=false` ⇒ state `FAILED` (tetap tercatat — kegagalan pun perlu
 *     jejak).
 *  5. Tenant terminal device ⇒ merchant_id ikut terminal (anti cross-tenant).
 */
class GateBarrierEventTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function devicePost(string $path, array $payload = [])
    {
        return $this->postJson($path, array_merge([
            'debug_token' => env('SEED_DEVICE_TOKEN'),
        ], $payload));
    }

    public function test_tanpa_token_ditolak(): void
    {
        $this->postJson('/dolan/v1/gate/barrier-event', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'event' => GateBarrierController::ACTION_MANUAL_OPEN,
        ])->assertStatus(401);

        // ⭐ Middleware `device.auth` sendiri menulis jejak penolakan
        //   (`device.pairing.failed`) ⇒ yang kita pastikan: **tidak ada**
        //   jejak peristiwa palang yang bocor tanpa auth.
        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', GateBarrierController::ACTION_MANUAL_OPEN)->count(),
        );
    }

    public function test_manual_open_tertulis_di_audit(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/barrier-event', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'event' => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok' => true,
        ])->assertOk()->json();

        $this->assertSame(200, $body['response']['code']);
        $this->assertTrue($body['data']['recorded']);

        $row = DB::table('audit_logs')
            ->where('action', GateBarrierController::ACTION_MANUAL_OPEN)
            ->first();

        $this->assertNotNull($row);
        $this->assertSame('device', $row->actor_type);
        $this->assertSame('gate', $row->entity_type);

        $meta = json_decode((string) $row->after_data, true);
        $this->assertSame('SUCCESS', $meta['state']);
        $this->assertSame('pos-taman-kyai-langgeng-1-0051', $meta['terminal_code']);
    }

    public function test_tes_palang_tertulis_dan_gagal_tetap_tercatat(): void
    {
        $this->devicePost('/dolan/v1/gate/barrier-event', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'event' => GateBarrierController::ACTION_TEST,
            'ok' => false,
        ])->assertOk();

        $row = DB::table('audit_logs')
            ->where('action', GateBarrierController::ACTION_TEST)
            ->first();

        $this->assertNotNull($row);
        $meta = json_decode((string) $row->after_data, true);
        $this->assertSame('FAILED', $meta['state']);
    }

    public function test_event_tak_dikenal_ditolak_dan_tidak_ada_jejak(): void
    {
        $body = $this->devicePost('/dolan/v1/gate/barrier-event', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'event' => 'hapus_semua',
        ])->assertOk()->json();

        $this->assertSame(600, $body['response']['code']);
        $this->assertSame(
            0,
            DB::table('audit_logs')->where('action', 'hapus_semua')->count(),
        );
    }

    public function test_merchant_ikut_terminal_device(): void
    {
        $terminal = DB::table('terminals')
            ->where('terminal_code', 'pos-taman-kyai-langgeng-1-0051')
            ->first();

        $this->devicePost('/dolan/v1/gate/barrier-event', [
            'terminal' => 'pos-taman-kyai-langgeng-1-0051',
            'event' => GateBarrierController::ACTION_MANUAL_OPEN,
            'ok' => true,
        ])->assertOk();

        $row = DB::table('audit_logs')
            ->where('action', GateBarrierController::ACTION_MANUAL_OPEN)
            ->first();

        $this->assertNotNull($row);
        $this->assertSame((int) $terminal->merchant_id, (int) $row->merchant_id);
    }
}
