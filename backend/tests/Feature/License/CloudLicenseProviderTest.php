<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Services\License\CloudLicenseProvider;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Http;
use Tests\TestCase;

/**
 * ⭐ F5.9 — `CloudLicenseProvider` (polling cloud, STUB AMAN).
 *
 * Yang dijaga:
 *  1. URL kosong -> status `offline`, TIDAK fatal (halaman tetap hidup).
 *  2. URL diisi + respons JSON valid -> lisensi ter-update.
 *  3. Error apa pun (timeout, 500, JSON rusak) -> swallow, status `offline`,
 *     TIDAK ada exception yang lolos ke pemanggil.
 */
class CloudLicenseProviderTest extends TestCase
{
    use RefreshDatabase;
    use LicenseFixtures;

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

    public function test_tanpa_url_cloud_status_offline_dan_tidak_fatal(): void
    {
        config(['license.cloud_api_url' => null, 'license.cloud_api_key' => null]);

        $provider = app(CloudLicenseProvider::class);

        $result = $provider->fetch();

        $this->assertSame('offline', $result['status']);
        $this->assertFalse($result['updated'] ?? false);

        // ☐ Tidak boleh ada request HTTP yang mencoba memanggil apa pun.
        Http::assertNothingSent();
    }

    public function test_url_kosong_tetap_mengembalikan_status_offline(): void
    {
        config(['license.cloud_api_url' => '']);

        $result = app(CloudLicenseProvider::class)->fetch();

        $this->assertSame('offline', $result['status']);
    }

    public function test_respons_json_valid_memperbarui_lisensi(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        $license = $this->seededLicense();

        Http::fake([
            'license.example.test/*' => Http::response([
                'status'    => 'active',
                'period'    => '2026-12',
                'starts_at' => '2026-12-01T00:00:00+07:00',
                'not_after' => '2026-12-31T23:59:59+07:00',
            ]),
        ]);

        $result = app(CloudLicenseProvider::class)->fetch($license->merchant_id);

        $this->assertSame('ok', $result['status']);
        $this->assertTrue($result['updated']);

        // ☐ Lisensi ter-update dari data cloud.
        $license->refresh();

        $this->assertSame('2026-12', $license->period);
        $this->assertSame('2026-12-01T00:00:00+07:00', $license->starts_at->toIso8601String());
        $this->assertSame('2026-12-31T23:59:59+07:00', $license->not_after->toIso8601String());
    }

    public function test_error_http_diserap_tanpa_melempar_exception(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        Http::fake([
            'license.example.test/*' => Http::response('boom', 500),
        ]);

        $result = app(CloudLicenseProvider::class)->fetch();

        $this->assertSame('offline', $result['status']);
        $this->assertArrayHasKey('message', $result);
    }

    public function test_json_rusak_diserap_tanpa_melempar_exception(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        Http::fake([
            'license.example.test/*' => Http::response('<html>bukan json</html>', 200),
        ]);

        $result = app(CloudLicenseProvider::class)->fetch();

        $this->assertSame('offline', $result['status']);
    }

    public function test_koneksi_gagal_diserap_tanpa_melempar_exception(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        Http::fake(function () {
            throw new \Illuminate\Http\Client\ConnectionException('Koneksi ditolak.');
        });

        $result = app(CloudLicenseProvider::class)->fetch();

        $this->assertSame('offline', $result['status']);
    }

    public function test_timeout_cloud_konfigurasi_dipakai(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
            'license.cloud_timeout' => 3,
        ]);

        // ☐ Opsi Guzzle diambil dari closure fake — `Request` tidak
        //   mengekspos opsi request.
        $captured = null;

        Http::fake(function ($request, $options) use (&$captured) {
            $captured = $options;

            return Http::response(['status' => 'active']);
        });

        app(CloudLicenseProvider::class)->fetch();

        $this->assertIsArray($captured, 'Opsi request harus tertangkap.');
        // ☐ Timeout yang dikonfigurasi benar-benar dipakai (bukan default Laravel 30s).
        $this->assertSame(3, $captured['timeout'] ?? null);
        $this->assertSame(3, $captured['connect_timeout'] ?? null);
    }

    public function test_api_key_dikirim_sebagai_header(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'rahasia-cloud',
        ]);

        Http::fake([
            'license.example.test/*' => Http::response(['status' => 'active']),
        ]);

        app(CloudLicenseProvider::class)->fetch();

        Http::assertSent(function ($request) {
            return $request->hasHeader('X-License-Key', 'rahasia-cloud');
        });
    }

    public function test_tidak_perlu_login_untuk_mengecek_koneksi_cloud(): void
    {
        config(['license.cloud_api_url' => null]);

        // ☐ Provider murni service layer — tidak butuh konteks user.
        $result = app(CloudLicenseProvider::class)->fetch();

        $this->assertSame('offline', $result['status']);
    }

    public function test_status_cloud_tidak_menimpa_lisensi_dengan_data_kosong(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        $license = $this->seededLicense();
        $before = $license->period;

        Http::fake([
            'license.example.test/*' => Http::response(['status' => 'active']),
        ]);

        $result = app(CloudLicenseProvider::class)->fetch($license->merchant_id);

        $this->assertSame('ok', $result['status']);
        // ☐ Tanpa period/not_after -> lisensi tidak diubah.
        $this->assertSame($before, $license->fresh()->period);
    }

    // ── Integrasi endpoint "Test Koneksi Cloud" ──────────────────

    public function test_endpoint_cloud_status_tidak_mematahkan_halaman(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        Http::fake([
            'license.example.test/*' => Http::response('boom', 500),
        ]);

        $response = $this->actingAs($this->superAdmin())->getJson('/api/license/cloud-status');

        // ☐ Cloud gagal -> endpoint tetap 200 (TIDAK fatal).
        $response->assertStatus(200);
        $response->assertJsonPath('response.code', 200);
        $this->assertSame('offline', $response->json('data.status'));
    }

    public function test_endpoint_cloud_status_mengembalikan_offline_saat_cloud_tidak_dikonfigurasi(): void
    {
        config(['license.cloud_api_url' => null]);

        $response = $this->actingAs($this->superAdmin())->getJson('/api/license/cloud-status');

        $response->assertStatus(200);
        $this->assertSame('offline', $response->json('data.status'));
    }

    public function test_endpoint_cloud_status_menuntut_permission_license_view(): void
    {
        $user = $this->userWithoutLicensePermission();

        $this->actingAs($user)->getJson('/api/license/cloud-status')->assertStatus(403);
    }

    public function test_endpoint_cloud_status_menuntut_login(): void
    {
        // ☐ Terpisah dari test sebelumnya — `actingAs` bertahan antar request
        //   dalam satu method, jadi harus method sendiri.
        $this->getJson('/api/license/cloud-status')->assertStatus(401);
    }

    public function test_panel_memiliki_tombol_test_koneksi_cloud(): void
    {
        $html = $this->actingAs($this->superAdmin())->get('/admin/license')->getContent();

        $this->assertStringContainsString('cloudEndpoint', $html);
        $this->assertStringContainsString('/api/license/cloud-status', $html);
        $this->assertStringContainsString('Test koneksi cloud', $html);
    }

    public function test_halaman_panel_tetap_200_walau_cloud_gagal(): void
    {
        config([
            'license.cloud_api_url' => 'https://license.example.test/api/v1/license',
            'license.cloud_api_key' => 'test-key',
        ]);

        Http::fake([
            'license.example.test/*' => Http::response('boom', 500),
        ]);

        // ☐ Halaman panel harus tetap hidup walau cloud tidak terjangkau.
        $this->actingAs($this->superAdmin())->get('/admin/license')->assertOk();
    }
}
