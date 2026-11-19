<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\LicenseActivation;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5 — E2E alur lisensi bulanan (penerbit → klien → perangkat).
 *
 * Menguji rantai LENGKAP, bukan tiap bagian terpisah:
 *   1. PENERBIT: `license:issue` mencetak kode bertanda tangan.
 *   2. KLIEN   : `POST /api/license/activate` menukar kode -> lisensi +
 *                 aktivasi perangkat (device_secret dikembalikan).
 *   3. PERANGKAT: `POST /api/license/heartbeat` memakai device_secret ->
 *                 `last_seen_at` ter-update + event `heartbeat`.
 *   4. PANEL  : `GET /api/license/status` melaporkan angka yang benar.
 *   5. Jejak audit: event `issued` -> `activated` -> `heartbeat` semuanya ada.
 *
 * ⭐ Semua dijalankan di DB test (`RefreshDatabase`) — tidak menyentuh data
 *   produksi nyata.
 */
class LicenseEndToEndTest extends TestCase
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

    public function test_rantai_lengkap_penerbit_kode_ke_heartbeat_perangkat(): void
    {
        $merchantId = $this->merchant->id;

        // ── 1. PENERBIT ─────────────────────────────────────
        $exitCode = Artisan::call('license:issue', [
            '--merchant' => $merchantId,
            '--months'   => 1,
        ]);

        $this->assertSame(0, $exitCode);

        $output = Artisan::output();
        $this->assertSame(1, preg_match('/LIC1\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/', $output, $m));
        $code = $m[0];

        // ── 2. KLIEN: redeem kode ───────────────────────────
        $activate = $this->actingAs($this->superAdmin())->postJson('/api/license/activate', [
            'code'      => $code,
            'device_id' => 'gate-01',
            'imei'      => '352099001234567',
        ]);

        $activate->assertStatus(200);

        $license = License::where('merchant_id', $merchantId)->latest('id')->first();
        $this->assertNotNull($license);
        $this->assertSame('active', $license->status->value);

        $activation = LicenseActivation::where('license_id', $license->id)->first();
        $this->assertNotNull($activation, 'Aktivasi perangkat harus dibuat.');
        $this->assertSame('gate-01', $activation->device_id);
        $this->assertSame('352099001234567', $activation->imei);

        // ⭐ Secret dikembalikan saat aktivasi — TANPA ini perangkat tidak
        //   bisa heartbeat (secret = bearer token heartbeat).
        $secret = $activate->json('data.activation.device_secret');
        $this->assertNotNull($secret, 'device_secret harus dikembalikan saat aktivasi.');
        $this->assertSame($activation->device_secret, $secret);

        // ── 3. PERANGKAT: heartbeat ──────────────────────────
        // ☐ Set `last_seen_at` ke masa lalu dulu — supaya assertion
        //   membuktikan heartbeat MEMPERBARUI nilai, bukan sekadar mengisinya.
        LicenseActivation::where('id', $activation->id)
            ->update(['last_seen_at' => now()->subDay()]);

        $before = $activation->fresh()->last_seen_at;

        $heartbeat = $this->postJson('/api/license/heartbeat', [
            'device_id' => 'gate-01',
        ], ['X-License-Device-Token' => $secret]);

        $heartbeat->assertStatus(200);

        $activation->refresh();
        $this->assertNotNull($activation->last_seen_at);
        $this->assertTrue(
            $activation->last_seen_at->greaterThan($before),
            'Heartbeat harus memperbarui last_seen_at.',
        );

        // ── 4. PANEL: angka status benar ─────────────────────
        $status = $this->actingAs($this->superAdmin())->getJson('/api/license/status');

        $status->assertStatus(200);
        $this->assertSame('active', $status->json('data.status'));
        $this->assertSame(1, $status->json('data.activations_count'));
        $this->assertIsInt($status->json('data.remaining_days'));

        // ── 5. Jejak audit lengkap ───────────────────────────
        $types = DB::table('license_events')
            ->where('merchant_id', $merchantId)
            ->orderBy('id')
            ->pluck('event_type')
            ->all();

        $this->assertContains('issued', $types);
        $this->assertContains('activated', $types);
        $this->assertContains('heartbeat', $types);
    }

    public function test_heartbeat_dengan_secret_salah_tidak_bisa_mengubah_last_seen(): void
    {
        $merchantId = $this->merchant->id;

        Artisan::call('license:issue', ['--merchant' => $merchantId, '--months' => 1]);

        $this->actingAs($this->superAdmin())->postJson('/api/license/activate', [
            'code'      => $this->printedCode(Artisan::output()),
            'device_id' => 'gate-01',
        ])->assertStatus(200);

        $activation = LicenseActivation::latest('id')->first();
        $before = $activation->last_seen_at;

        $this->postJson('/api/license/heartbeat', [
            'device_id' => 'gate-01',
        ], ['X-License-Device-Token' => 'secret-palsu'])->assertStatus(403);

        $this->assertEquals($before, $activation->fresh()->last_seen_at);
    }

    public function test_device_id_kosong_membuat_aktivasi_tanpa_device_id(): void
    {
        $merchantId = $this->merchant->id;

        Artisan::call('license:issue', ['--merchant' => $merchantId, '--months' => 1]);

        $this->actingAs($this->superAdmin())->postJson('/api/license/activate', [
            'code' => $this->printedCode(Artisan::output()),
        ])->assertStatus(200);

        $activation = LicenseActivation::latest('id')->first();

        $this->assertNotNull($activation);
        $this->assertNull($activation->device_id);
        $this->assertNotNull($activation->device_secret);
    }

    /**
     * ⭐ Guardrail kebocoran secret: `device_secret` (bearer token heartbeat)
     * hanya boleh keluar di respons AKTIVASI. Endpoint daftar (activations /
     * status / events) tidak boleh memaparkannya — kalau bocor, siapa pun
     * yang bisa baca endpoint itu bisa menyamar sebagai perangkat.
     */
    public function test_device_secret_tidak_bocor_di_endpoint_daftar(): void
    {
        $merchantId = $this->merchant->id;

        Artisan::call('license:issue', ['--merchant' => $merchantId, '--months' => 1]);

        $activate = $this->actingAs($this->superAdmin())->postJson('/api/license/activate', [
            'code'      => $this->printedCode(Artisan::output()),
            'device_id' => 'gate-01',
        ])->assertStatus(200);

        $secret = $activate->json('data.activation.device_secret');
        $this->assertNotNull($secret);

        $admin = $this->superAdmin();

        foreach (['/api/license/status', '/api/license/activations', '/api/license/events'] as $url) {
            $body = $this->actingAs($admin)->getJson($url)->getContent();

            $this->assertStringNotContainsString(
                (string) $secret,
                $body,
                "Endpoint {$url} tidak boleh mengembalikan device_secret.",
            );
        }
    }

    /** Ambil kode aktivasi dari output perintah (LIC1....). */
    private function printedCode(string $output): string
    {
        $this->assertSame(1, preg_match('/LIC1\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/', $output, $m));

        return $m[0];
    }
}
