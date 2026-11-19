<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\LicenseActivation;
use App\Services\License\LicenseEventWriter;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.2 — Model lisensi: relasi `activations()` & `events()` + event writer.
 *
 * Yang dijaga:
 *  1. `License::activations()` -> `license_activations`
 *  2. `License::events()`      -> `license_events`
 *  3. `LicenseActivation` memetakan tabel `license_activations` (timestamps mati)
 *  4. `LicenseEventWriter` menulis 1 baris `license_events` dengan `detail` jsonb
 */
class LicenseModelTest extends TestCase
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

    public function test_relasi_activations_menunjuk_ke_license_activations(): void
    {
        $license = $this->seededLicense();

        $activation = LicenseActivation::create([
            'license_id'   => $license->id,
            'device_id'    => 'gate-01',
            'device_secret' => 'secret-abc',
            'activated_at' => now(),
            'last_seen_at' => now(),
        ]);

        $this->assertTrue($license->activations->contains($activation));
        $this->assertSame(1, $license->activations()->count());
        $this->assertSame($license->id, $activation->license_id);
    }

    public function test_relasi_events_menunjuk_ke_license_events(): void
    {
        $license = $this->seededLicense();

        app(LicenseEventWriter::class)->record(
            licenseId: $license->id,
            merchantId: $license->merchant_id,
            eventType: 'activated',
            source: 'device',
            detail: ['device_id' => 'gate-01'],
        );

        $this->assertSame(1, $license->events()->count());
        $this->assertSame('activated', $license->events()->first()->event_type);
    }

    public function test_event_writer_menulis_satu_baris_dengan_detail_jsonb(): void
    {
        $license = $this->seededLicense();

        $id = app(LicenseEventWriter::class)->record(
            licenseId: $license->id,
            merchantId: $license->merchant_id,
            eventType: 'issued',
            source: 'vendor',
            detail: ['period' => '2026-11', 'device_id' => 'gate-01'],
        );

        $row = DB::table('license_events')->where('id', $id)->first();

        $this->assertNotNull($row);
        $this->assertSame('issued', $row->event_type);
        $this->assertSame('vendor', $row->source);
        $this->assertSame($license->id, (int) $row->license_id);
        $this->assertSame($license->merchant_id, (int) $row->merchant_id);

        // ⭐ `detail` jsonb → array/php, bukan string.
        $detail = is_string($row->detail) ? json_decode($row->detail, true) : $row->detail;
        $this->assertIsArray($detail);
        $this->assertSame('2026-11', $detail['period']);
        $this->assertSame('gate-01', $detail['device_id']);
    }

    public function test_license_activation_menggunakan_tabel_dan_timestamps_mati(): void
    {
        $model = new LicenseActivation();

        $this->assertSame('license_activations', $model->getTable());
        $this->assertFalse($model->usesTimestamps());

        $casts = $model->getCasts();
        $this->assertArrayHasKey('activated_at', $casts);
        $this->assertArrayHasKey('last_seen_at', $casts);
        $this->assertArrayHasKey('revoked_at', $casts);
    }

    public function test_license_tidak_pakai_timestamps(): void
    {
        $this->assertFalse((new License())->usesTimestamps());
    }
}
