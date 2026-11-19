<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\LicenseEvent;
use App\Models\LicenseEvent as EventModel;
use App\Services\License\LicenseSigner;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ F5.7 — CLI penerbit lisensi (`license:issue`).
 *
 * Yang dijaga:
 *  1. `license:issue --merchant=1 --months=1` -> exit 0, kode tercetak,
 *     baris `licenses` dibuat dengan status `active`, event `issued` tercatat.
 *  2. ⭐ Kode yang DICETAK bisa diverifikasi ulang oleh `LicenseSigner`
 *     (round-trip: sign -> verify).
 *  3. Tanpa private key (config kosong / file tidak ada) -> exit NON-ZERO
 *     dengan pesan jelas (BUKAN trace/exception mentah).
 */
class LicenseIssueCommandTest extends TestCase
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

    public function test_perintah_berhasil_mencetak_kode_dan_membuat_lisensi(): void
    {
        $merchantId = $this->merchant->id;

        $this->artisan('license:issue', [
            '--merchant' => $merchantId,
            '--months'   => 1,
        ])->assertExitCode(0);

        // ☐ Baris lisensi dibuat dengan status active.
        $license = License::where('merchant_id', $merchantId)->latest('id')->first();

        $this->assertNotNull($license, 'Perintah harus membuat baris licenses.');
        $this->assertSame('active', $license->status->value);
        $this->assertNotNull($license->starts_at);
        $this->assertNotNull($license->not_after);
        $this->assertNotNull($license->token, 'Kolom token NOT NULL harus terisi.');
        $this->assertNotNull($license->issued_at);

        // ☐ Event `issued` tercatat.
        $event = DB::table('license_events')->where('event_type', 'issued')->first();

        $this->assertNotNull($event, 'Event issued harus tercatat.');
        $this->assertSame($merchantId, (int) $event->merchant_id);
        $this->assertSame('vendor', $event->source);
    }

    public function test_kode_yang_dicetak_bisa_diverifikasi_ulang_round_trip(): void
    {
        $merchantId = $this->merchant->id;

        // ⭐ Pakai `Artisan::call()` (bukan PendingCommand) supaya output
        //   perintah bisa diambil lewat `Artisan::output()`.
        $exitCode = \Illuminate\Support\Facades\Artisan::call('license:issue', [
            '--merchant' => $merchantId,
            '--months'   => 1,
        ]);

        $this->assertSame(0, $exitCode);

        $output = \Illuminate\Support\Facades\Artisan::output();
        $code = $this->printedCode($output);

        $this->assertNotNull($code, 'Kode aktivasi harus tercetak di output.');
        $this->assertStringStartsWith('LIC1.', $code);

        // ⭐ Round-trip: kode yang dicetak diverifikasi LicenseSigner.
        $payload = app(LicenseSigner::class)->verify($code);

        $this->assertSame($merchantId, (int) $payload['merchant_id']);
        $this->assertArrayHasKey('period', $payload);
        $this->assertArrayHasKey('starts_at', $payload);
        $this->assertArrayHasKey('not_after', $payload);
    }

    public function test_periode_dan_masa_berlaku_sesuai_jumlah_bulan(): void
    {
        $merchantId = $this->merchant->id;

        $this->artisan('license:issue', [
            '--merchant' => $merchantId,
            '--months'   => 3,
        ])->assertExitCode(0);

        $license = License::where('merchant_id', $merchantId)->latest('id')->first();

        $this->assertNotNull($license);

        // ⭐ 3 bulan ≈ 90 hari (toleransi 1 hari untuk pergantian bulan).
        $days = (int) $license->starts_at->diffInDays($license->not_after, false);

        $this->assertGreaterThanOrEqual(89, $days);
        $this->assertLessThanOrEqual(92, $days);
    }

    public function test_tanpa_private_key_keluar_dengan_pesan_jelas_bukan_trace(): void
    {
        config(['license.issuer_private_key_path' => '/tmp/tidak-ada-f5-private-key.pem']);

        $exitCode = \Illuminate\Support\Facades\Artisan::call('license:issue', [
            '--merchant' => $this->merchant->id,
            '--months'   => 1,
        ]);

        $this->assertSame(1, $exitCode, 'Tanpa private key harus exit non-zero.');

        $output = \Illuminate\Support\Facades\Artisan::output();

        $this->assertStringContainsStringIgnoringCase('private key', $output);
        // ☐ Pesan jelas, BUKAN trace exception mentah.
        $this->assertStringNotContainsString('Stack trace', $output);
        $this->assertStringNotContainsString('OpenSSLAsymmetricKey', $output);

        // ☐ Tidak boleh ada lisensi yang dibuat kalau penerbitan gagal.
        $this->assertSame(0, DB::table('licenses')->where('period', '2026-11')->count());
    }

    public function test_merchant_tidak_ada_ditolak_dengan_pesan_jelas(): void
    {
        $exitCode = \Illuminate\Support\Facades\Artisan::call('license:issue', [
            '--merchant' => 999999,
            '--months'   => 1,
        ]);

        $this->assertSame(1, $exitCode);

        $output = \Illuminate\Support\Facades\Artisan::output();

        $this->assertStringContainsStringIgnoringCase('merchant', $output);
        $this->assertStringContainsStringIgnoringCase('tidak ditemukan', $output);
    }

    /** Ambil kode aktivasi dari output perintah (LIC1....). */
    private function printedCode(string $output): ?string
    {
        if (preg_match('/LIC1\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/', $output, $m) === 1) {
            return $m[0];
        }

        return null;
    }
}
