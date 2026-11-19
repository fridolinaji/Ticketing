<?php

namespace Tests\Feature\License;

use App\Models\LicenseActivation;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.6 — Heartbeat perangkat (`POST /api/license/heartbeat`).
 *
 * Yang dijaga:
 *  1. device_id + device_secret benar -> `last_seen_at` ter-update + event `heartbeat`
 *  2. device_secret salah -> 403
 *  3. perangkat belum ada -> 404
 *
 * ⭐ Endpoint ini dipakai BRIDGE NATIVE (bukan user login) → tidak lewat
 *   middleware `auth`/session, tapi memakai `device_secret` sebagai bearer token.
 */
class LicenseHeartbeatTest extends TestCase
{
    use RefreshDatabase;
    use LicenseFixtures;

    private const HEARTBEAT = '/api/license/heartbeat';

    protected function setUp(): void
    {
        parent::setUp();
        $this->setUpLicenseFixtures();
    }

    protected function tearDown(): void
    {
        $this->tearDownLicenseFixtures();
        parent::tearDown();
    }

    /** Buat satu aktivasi perangkat + kembalikan device_secret-nya. */
    private function activateDevice(string $deviceId = 'gate-01', string $secret = 'secret-abc-123'): LicenseActivation
    {
        $license = $this->seededLicense();

        return LicenseActivation::create([
            'license_id'    => $license->id,
            'device_id'     => $deviceId,
            'device_secret' => $secret,
            'activated_at'  => now()->subHour(),
            'last_seen_at'  => now()->subHour(),
        ]);
    }

    public function test_heartbeat_memperbarui_last_seen_dan_mencatat_event(): void
    {
        $activation = $this->activateDevice();
        $before = $activation->last_seen_at;

        $response = $this->postJson(self::HEARTBEAT, [
            'device_id'     => 'gate-01',
            'device_secret' => 'secret-abc-123',
        ]);

        $response->assertStatus(200);
        $response->assertJsonPath('response.code', 200);

        $activation->refresh();

        $this->assertNotNull($activation->last_seen_at);
        $this->assertTrue(
            $activation->last_seen_at->greaterThan($before),
            'last_seen_at harus diperbarui oleh heartbeat.',
        );

        $event = DB::table('license_events')->where('event_type', 'heartbeat')->first();

        $this->assertNotNull($event, 'Event heartbeat harus tercatat.');
        $this->assertSame('device', $event->source);
        $this->assertSame('gate-01', json_decode($event->detail, true)['device_id'] ?? null);
    }

    public function test_device_secret_salah_ditolak_403(): void
    {
        $this->activateDevice();

        $response = $this->postJson(self::HEARTBEAT, [
            'device_id'     => 'gate-01',
            'device_secret' => 'secret-salah',
        ]);

        $response->assertStatus(403);
        $response->assertJsonPath('response.code', 403);

        $this->assertSame(0, DB::table('license_events')->where('event_type', 'heartbeat')->count());
    }

    public function test_perangkat_tidak_ada_ditolak_404(): void
    {
        $response = $this->postJson(self::HEARTBEAT, [
            'device_id'     => 'gate-tidak-ada',
            'device_secret' => 'secret-abc-123',
        ]);

        $response->assertStatus(404);
        $response->assertJsonPath('response.code', 404);
    }

    public function test_heartbeat_tidak_membutuhkan_login_user(): void
    {
        // ⭐ Tidak ada actingAs() — endpoint ini untuk bridge native.
        $this->activateDevice();

        $this->postJson(self::HEARTBEAT, [
            'device_id'     => 'gate-01',
            'device_secret' => 'secret-abc-123',
        ])->assertStatus(200);
    }

    public function test_body_tanpa_device_id_ditolak_422(): void
    {
        $this->activateDevice();

        $this->postJson(self::HEARTBEAT, [
            'device_secret' => 'secret-abc-123',
        ])->assertStatus(422);
    }
}
