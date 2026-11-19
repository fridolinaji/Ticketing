<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\LicenseActivation;
use App\Services\License\LicenseEventWriter;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.5 — Endpoint status / perangkat / event / permintaan perpanjangan.
 *
 * Yang dijaga:
 *  1. `GET /api/license/status`  -> { status, period, starts_at, not_after,
 *     remaining_days, activations_count } (`remaining_days` dari LicenseGuard)
 *  2. `GET /api/license/activations` -> daftar perangkat
 *  3. `GET /api/license/events?limit=` -> riwayat event (terbatas)
 *  4. `POST /api/license/renew-request` -> event `renewal_requested`
 *  5. RBAC: `license.view` untuk GET, `license.manage` untuk POST.
 */
class LicensePanelApiTest extends TestCase
{
    use RefreshDatabase;
    use LicenseFixtures;

    private const STATUS = '/api/license/status';
    private const ACTIVATIONS = '/api/license/activations';
    private const EVENTS = '/api/license/events';
    private const RENEW = '/api/license/renew-request';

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

    // ── 1. status ──────────────────────────────────────────

    public function test_status_mengembalikan_kolom_lisensi_lengkap(): void
    {
        $license = $this->seededLicense();

        $response = $this->actingAs($this->superAdmin())->getJson(self::STATUS);

        $response->assertStatus(200);
        $response->assertJsonPath('response.code', 200);

        $data = $response->json('data');

        foreach (['status', 'period', 'starts_at', 'not_after', 'remaining_days', 'activations_count'] as $key) {
            $this->assertArrayHasKey($key, $data, "Kolom `{$key}` wajib ada di status lisensi.");
        }

        $this->assertSame($license->period, $data['period']);
        $this->assertSame($license->starts_at->toIso8601String(), $data['starts_at']);
        $this->assertSame($license->not_after->toIso8601String(), $data['not_after']);
        $this->assertIsInt($data['remaining_days']);
        $this->assertIsInt($data['activations_count']);
    }

    public function test_status_menggunakan_license_guard_untuk_status_dan_sisa_hari(): void
    {
        $guard = app(\App\Services\License\LicenseGuard::class);
        $license = $this->seededLicense();

        $data = $this->actingAs($this->superAdmin())->getJson(self::STATUS)->json('data');

        $this->assertSame($guard->status($license)->value, $data['status']);
        $this->assertSame($guard->remainingDays($license), $data['remaining_days']);
    }

    public function test_status_menampilkan_jumlah_perangkat_aktif(): void
    {
        $license = $this->seededLicense();

        LicenseActivation::create([
            'license_id'   => $license->id,
            'device_id'    => 'gate-01',
            'device_secret' => 's1',
            'activated_at' => now(),
        ]);
        LicenseActivation::create([
            'license_id'   => $license->id,
            'device_id'    => 'gate-02',
            'device_secret' => 's2',
            'activated_at' => now(),
        ]);

        $data = $this->actingAs($this->superAdmin())->getJson(self::STATUS)->json('data');

        $this->assertSame(2, $data['activations_count']);
    }

    // ── 2. activations ─────────────────────────────────────

    public function test_activations_mengembalikan_daftar_perangkat(): void
    {
        $license = $this->seededLicense();

        LicenseActivation::create([
            'license_id'    => $license->id,
            'device_id'     => 'gate-01',
            'imei'          => '352099001234567',
            'hw_fingerprint' => 'a1b2c3d4',
            'device_secret' => 's1',
            'activated_at'  => now(),
            'last_seen_at'  => now(),
        ]);

        $response = $this->actingAs($this->superAdmin())->getJson(self::ACTIVATIONS);

        $response->assertStatus(200);

        $data = $response->json('data');

        $this->assertIsArray($data);
        $this->assertCount(1, $data);
        $this->assertSame('gate-01', $data[0]['device_id']);
        $this->assertSame('352099001234567', $data[0]['imei']);
        $this->assertSame('a1b2c3d4', $data[0]['hw_fingerprint']);
        $this->assertNull($data[0]['revoked_at']);
    }

    // ── 3. events ──────────────────────────────────────────

    public function test_events_mengembalikan_riwayat_dengan_limit(): void
    {
        $license = $this->seededLicense();
        $writer = app(LicenseEventWriter::class);

        for ($i = 1; $i <= 5; $i++) {
            $writer->record($license->id, $license->merchant_id, 'heartbeat', 'device', ['n' => $i]);
        }

        $response = $this->actingAs($this->superAdmin())->getJson(self::EVENTS.'?limit=2');

        $response->assertStatus(200);

        $data = $response->json('data');

        $this->assertCount(2, $data);
        $this->assertSame('heartbeat', $data[0]['event_type']);
        $this->assertSame('device', $data[0]['source']);
        // ⭐ Riwayat ditampilkan TERAKHIR lebih dulu (n=5 paling baru).
        $this->assertSame(5, $data[0]['detail']['n'] ?? null);
        $this->assertSame(4, $data[1]['detail']['n'] ?? null);
    }

    public function test_events_membatasi_limit_maksimal(): void
    {
        $license = $this->seededLicense();
        $writer = app(LicenseEventWriter::class);

        for ($i = 1; $i <= 5; $i++) {
            $writer->record($license->id, $license->merchant_id, 'heartbeat', 'device', ['n' => $i]);
        }

        $data = $this->actingAs($this->superAdmin())->getJson(self::EVENTS.'?limit=9999')->json('data');

        $this->assertCount(5, $data);
    }

    // ── 4. renew-request ───────────────────────────────────

    public function test_renew_request_mencatat_event_renewal_requested(): void
    {
        $license = $this->seededLicense();

        $response = $this->actingAs($this->superAdmin())->postJson(self::RENEW);

        $response->assertStatus(200);
        $response->assertJsonPath('response.code', 200);

        $event = DB::table('license_events')
            ->where('event_type', 'renewal_requested')
            ->first();

        $this->assertNotNull($event, 'Event renewal_requested harus tercatat.');
        $this->assertSame($license->merchant_id, (int) $event->merchant_id);
    }

    // ── 5. RBAC ────────────────────────────────────────────

    public function test_endpoint_get_menuntut_login(): void
    {
        foreach ([self::STATUS, self::ACTIVATIONS, self::EVENTS] as $url) {
            $this->getJson($url)->assertStatus(401);
        }
    }

    public function test_endpoint_get_menuntut_permission_license_view(): void
    {
        $user = $this->userWithoutLicensePermission();

        foreach ([self::STATUS, self::ACTIVATIONS, self::EVENTS] as $url) {
            $this->actingAs($user)->getJson($url)->assertStatus(403);
        }
    }

    public function test_endpoint_post_menuntut_permission_license_manage(): void
    {
        $user = $this->userWithoutLicensePermission();

        $this->actingAs($user)->postJson(self::RENEW)->assertStatus(403);
    }

    public function test_renew_request_menuntut_login(): void
    {
        $this->postJson(self::RENEW)->assertStatus(401);
    }

    public function test_role_lain_tidak_bisa_akses_endpoint_lisensi(): void
    {
        $operator = $this->userWithRole('Operator');

        $this->assertFalse($operator->hasPermission('license.view'));

        $this->actingAs($operator)->getJson(self::STATUS)->assertStatus(403);
        $this->actingAs($operator)->postJson(self::RENEW)->assertStatus(403);
    }
}
