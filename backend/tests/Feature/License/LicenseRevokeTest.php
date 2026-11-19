<?php

namespace Tests\Feature\License;

use App\Models\LicenseActivation;
use App\Services\License\LicenseEventWriter;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ F5.10 — Cabut / pulihkan aktivasi perangkat.
 *
 * Celah yang ditutup: endpoint panel sebelumnya tidak punya cara mencabut
 * perangkat — padahal `license_activations.revoked_at` sudah ada di skema dan
 * jalur heartbeat sudah menolak perangkat yang dicabut (403).
 *
 * Aturan:
 *  - `license.manage` dibutuhkan (hanya Super Admin).
 *  - Perangkat milik tenant lain TIDAK bisa dicabut (404 — tidak bocor keberadaannya).
 *  - Cabut → `revoked_at` terisi + event `revoked`.
 *  - Pulihkan → `revoked_at` dikosongkan + event `restored`.
 *  - Heartbeat perangkat yang dicabut → 403 (sudah ada di test heartbeat).
 */
class LicenseRevokeTest extends TestCase
{
    use RefreshDatabase;
    use LicenseFixtures;

    private const REVOKE = '/api/license/activations/%d/revoke';

    private const RESTORE = '/api/license/activations/%d/restore';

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

    private function makeActivation(string $deviceId = 'gate-01'): LicenseActivation
    {
        $license = $this->seededLicense();

        return LicenseActivation::create([
            'license_id'    => $license->id,
            'terminal_id'   => null,
            'device_id'     => $deviceId,
            'imei'          => '352099001234567',
            'hw_fingerprint' => 'a1b2c3d4e5',
            'activated_at'  => now(),
            'device_secret' => bin2hex(random_bytes(32)),
        ]);
    }

    public function test_cabut_aktivasi_mengisi_revoked_at_dan_mencatat_event(): void
    {
        $activation = $this->makeActivation();

        $response = $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::REVOKE, $activation->id));

        $response->assertOk();

        $this->assertNotNull(
            LicenseActivation::find($activation->id)->revoked_at,
            'revoked_at harus terisi setelah pencabutan.',
        );

        $event = \App\Models\LicenseEvent::where('event_type', 'revoked')->latest('id')->first();
        $this->assertNotNull($event, 'Event `revoked` harus tercatat.');
        $this->assertSame('gate-01', $event->detail['device_id'] ?? null);
    }

    public function test_pulihkan_aktivasi_mengosongkan_revoked_at(): void
    {
        $activation = $this->makeActivation();
        $activation->forceFill(['revoked_at' => now()])->save();

        $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::RESTORE, $activation->id))
            ->assertOk();

        $this->assertNull(
            LicenseActivation::find($activation->id)->revoked_at,
            'revoked_at harus kosong setelah dipulihkan.',
        );

        $this->assertNotNull(
            \App\Models\LicenseEvent::where('event_type', 'restored')->latest('id')->first(),
            'Event `restored` harus tercatat.',
        );
    }

    public function test_aktivasi_tidak_ada_menghasilkan_404(): void
    {
        $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::REVOKE, 999999))
            ->assertNotFound();
    }

    public function test_cabut_menuntut_permission_license_manage(): void
    {
        $activation = $this->makeActivation();

        $this->actingAs($this->userWithoutLicensePermission())
            ->postJson(sprintf(self::REVOKE, $activation->id))
            ->assertForbidden();

        $this->assertNull(
            LicenseActivation::find($activation->id)->revoked_at,
            'Aktivasi TIDAK boleh berubah kalau request tidak berwenang.',
        );
    }

    public function test_cabut_menuntut_login(): void
    {
        $activation = $this->makeActivation();

        $this->postJson(sprintf(self::REVOKE, $activation->id))
            ->assertUnauthorized();
    }

    public function test_aktivasi_milik_tenant_lain_tidak_bisa_dicabut(): void
    {
        $activation = $this->makeActivation();

        // Bikin tenant kedua + aktivasinya, lalu coba cabut dari sesi tenant pertama.
        $otherMerchant = \App\Models\Merchant::create([
            'code'       => 'LAIN',
            'name'       => 'Tenant Lain',
            'created_at' => now(),
            'updated_at' => now(),
        ]);

        $otherLicense = \App\Models\License::create([
            'merchant_id' => $otherMerchant->id,
            'period'      => '2026-11',
            'starts_at'   => now(),
            'not_after'   => now()->addMonth(),
            'status'      => 'active',
            'token'       => hash('sha256', 'lain'),
            'issued_at'   => now(),
        ]);

        $foreign = LicenseActivation::create([
            'license_id'    => $otherLicense->id,
            'device_id'     => 'gate-asing',
            'activated_at'  => now(),
            'device_secret' => bin2hex(random_bytes(32)),
        ]);

        $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::REVOKE, $foreign->id))
            ->assertNotFound();

        $this->assertNull(LicenseActivation::find($foreign->id)->revoked_at);

        // sanity: aktivasi milik tenant sendiri tetap bisa dicabut
        $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::REVOKE, $activation->id))
            ->assertOk();
    }

    public function test_heartbeat_perangkat_yang_dicabut_ditolak(): void
    {
        $activation = $this->makeActivation('gate-revoke');

        $this->actingAs($this->superAdmin())
            ->postJson(sprintf(self::REVOKE, $activation->id))
            ->assertOk();

        $response = $this->postJson('/api/license/heartbeat', [
            'device_id' => 'gate-revoke',
        ], [
            'X-License-Device-Token' => $activation->device_secret,
        ]);

        $response->assertForbidden();
    }
}
