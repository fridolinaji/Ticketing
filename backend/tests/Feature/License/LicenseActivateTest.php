<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\LicenseActivation;
use App\Models\Role;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.4 — Redeem kode aktivasi manual (`POST /api/license/activate`).
 *
 * Yang dijaga:
 *  1. Kode valid -> 200, `licenses` ter-upsert dari payload, `license_activations`
 *     dibuat (device_id + device_secret acak), event `activated` tercatat.
 *  2. Kode tampered -> 422 + event `activation_rejected`.
 *  3. Kode untuk merchant lain -> 403.
 *  4. Tanpa login -> 401; tanpa `license.manage` -> 403.
 *  5. Redeem 2x kode yang sama -> idempoten (baris tidak pengganda).
 */
class LicenseActivateTest extends TestCase
{
    use RefreshDatabase;
    use LicenseFixtures;

    private const ACTIVATE = '/api/license/activate';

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

    // ── 1. kode valid ──────────────────────────────────────

    public function test_redeem_kode_valid_membuat_licensi_aktivasi_dan_event(): void
    {
        $code = $this->issueCode();

        $response = $this->actingAs($this->superAdmin())->postJson(self::ACTIVATE, [
            'code'      => $code,
            'device_id' => 'gate-01',
        ]);

        $response->assertStatus(200);
        $response->assertJsonPath('response.code', 200);
        $response->assertJsonStructure(['response' => ['code', 'message'], 'data']);

        // ⭐ Lisensi ter-upsert dari payload kode.
        $license = License::where('merchant_id', $this->merchant->id)->where('period', '2026-11')->first();
        $this->assertNotNull($license, 'Lisensi periode 2026-11 harus dibuat dari payload kode.');
        $this->assertSame('active', $license->status->value);
        $this->assertSame('2026-11-01 00:00:00', $license->starts_at->format('Y-m-d H:i:s'));
        $this->assertSame('2026-11-30 23:59:59', $license->not_after->format('Y-m-d H:i:s'));
        $this->assertNotNull($license->token, 'Kolom token NOT NULL harus terisi.');

        // ☐ Aktivasi perangkat dibuat dengan device_secret acak.
        $activation = LicenseActivation::where('license_id', $license->id)->first();
        $this->assertNotNull($activation, 'license_activations harus dibuat.');
        $this->assertSame('gate-01', $activation->device_id);
        $this->assertNotNull($activation->device_secret);
        $this->assertSame(64, strlen((string) $activation->device_secret));
        $this->assertNotNull($activation->activated_at);

        // ☐ Event `activated` tercatat.
        $event = DB::table('license_events')
            ->where('license_id', $license->id)
            ->where('event_type', 'activated')
            ->first();
        $this->assertNotNull($event, 'Event activated harus tercatat.');
        $this->assertSame($this->merchant->id, (int) $event->merchant_id);
    }

    public function test_device_secret_berbeda_untuk_device_berbeda(): void
    {
        $admin = $this->superAdmin();

        $this->actingAs($admin)->postJson(self::ACTIVATE, [
            'code' => $this->issueCode(), 'device_id' => 'gate-01',
        ])->assertStatus(200);

        $this->actingAs($admin)->postJson(self::ACTIVATE, [
            'code' => $this->issueCode(['period' => '2026-12']), 'device_id' => 'gate-02',
        ])->assertStatus(200);

        $secrets = DB::table('license_activations')->pluck('device_secret')->all();

        $this->assertCount(2, $secrets);
        $this->assertNotSame($secrets[0], $secrets[1]);
    }

    public function test_device_id_kosong_tetap_membuat_aktivasi(): void
    {
        $this->actingAs($this->superAdmin())->postJson(self::ACTIVATE, [
            'code' => $this->issueCode(),
        ])->assertStatus(200);

        $this->assertSame(1, LicenseActivation::count());
    }

    // ── 2. kode tampered ───────────────────────────────────

    public function test_kode_tampered_ditolak_422_dan_event_activation_rejected(): void
    {
        $response = $this->actingAs($this->superAdmin())->postJson(self::ACTIVATE, [
            'code'      => $this->tamperedCode(),
            'device_id' => 'gate-01',
        ]);

        $response->assertStatus(422);
        $response->assertJsonPath('response.code', 422);

        $this->assertSame(0, LicenseActivation::count(), 'Kode tampered tidak boleh mengaktifkan perangkat.');

        $event = DB::table('license_events')->where('event_type', 'activation_rejected')->first();
        $this->assertNotNull($event, 'Event activation_rejected harus tercatat.');
        $this->assertSame($this->merchant->id, (int) $event->merchant_id);

        $detail = is_string($event->detail) ? json_decode($event->detail, true) : $event->detail;
        $this->assertSame('bad_signature', $detail['reason'] ?? null);
    }

    public function test_kode_malformed_ditolak_422(): void
    {
        $this->actingAs($this->superAdmin())->postJson(self::ACTIVATE, [
            'code' => 'bukan-kode-aktifasi',
        ])->assertStatus(422);

        $this->assertSame(0, LicenseActivation::count());
    }

    // ── 3. merchant lain ───────────────────────────────────

    public function test_kode_untuk_merchant_lain_ditolak_403(): void
    {
        // Merchant kedua — kode ditandatangani untuk tenant tersebut.
        $lain = \App\Models\Merchant::create([
            'code'  => 'MERCHANT-LAIN',
            'name'  => 'Merchant Lain',
            'active' => true,
        ]);

        $code = $this->issueCode(['merchant_id' => $lain->id]);

        $response = $this->actingAs($this->superAdmin())->postJson(self::ACTIVATE, [
            'code' => $code,
        ]);

        $response->assertStatus(403);
        $response->assertJsonPath('response.code', 403);

        $this->assertSame(0, LicenseActivation::count());
        $this->assertSame(0, License::where('merchant_id', $lain->id)->count());
    }

    // ── 4. auth & permission ───────────────────────────────

    public function test_tanpa_login_ditolak_401(): void
    {
        $this->postJson(self::ACTIVATE, ['code' => $this->issueCode()])->assertStatus(401);
    }

    public function test_tanpa_permission_license_manage_ditolak_403(): void
    {
        $user = $this->userWithoutLicensePermission();

        $this->actingAs($user)->postJson(self::ACTIVATE, [
            'code' => $this->issueCode(),
        ])->assertStatus(403);
    }

    public function test_role_lain_dengan_permission_lisensi_tidak_boleh(): void
    {
        // Operator/Finance/Outlet TIDAK punya license.manage (lihat ReferenceDataSeeder).
        $operator = $this->userWithRole('Operator');

        $this->assertFalse($operator->hasPermission('license.manage'));

        $this->actingAs($operator)->postJson(self::ACTIVATE, [
            'code' => $this->issueCode(),
        ])->assertStatus(403);
    }

    // ── 5. idempoten ───────────────────────────────────────

    public function test_redeem_kode_sama_dua_kali_tidak_menggandakan_baris(): void
    {
        $admin = $this->superAdmin();
        $code = $this->issueCode();

        $this->actingAs($admin)->postJson(self::ACTIVATE, [
            'code' => $code, 'device_id' => 'gate-01',
        ])->assertStatus(200);

        $this->actingAs($admin)->postJson(self::ACTIVATE, [
            'code' => $code, 'device_id' => 'gate-01',
        ])->assertStatus(200);

        $this->assertSame(1, License::where('merchant_id', $this->merchant->id)->where('period', '2026-11')->count());
        $this->assertSame(1, LicenseActivation::count());
    }

    public function test_redeem_kode_sama_dengan_device_berbeda_membuat_aktivasi_baru(): void
    {
        $admin = $this->superAdmin();
        $code = $this->issueCode();

        $this->actingAs($admin)->postJson(self::ACTIVATE, ['code' => $code, 'device_id' => 'gate-01'])->assertStatus(200);
        $this->actingAs($admin)->postJson(self::ACTIVATE, ['code' => $code, 'device_id' => 'gate-02'])->assertStatus(200);

        $this->assertSame(1, License::where('period', '2026-11')->count());
        $this->assertSame(2, LicenseActivation::count());
    }
}
