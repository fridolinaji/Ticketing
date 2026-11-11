<?php

namespace Tests\Feature;

use App\Models\License;
use App\Models\User;
use App\Services\License\LicenseStatus;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Tests\TestCase;

/**
 * ⭐ Hard rule lisensi:
 *  - LOCKED / EXPIRED -> **tolak write** (POST/PUT/PATCH/DELETE)
 *  - **read tetap boleh** (termasuk export)
 *  - WARNING -> fitur tetap jalan
 *  - PERPETUAL -> tidak ada batas waktu
 *
 * Middleware `license` dipasang pada route admin.
 */
class LicenseMiddlewareTest extends TestCase
{
    use RefreshDatabase;

    private User $admin;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
        $this->admin = User::where('username', 'admin')->first();
    }

    private function setLicense(?string $notAfter, LicenseStatus $status): void
    {
        $license = License::where('merchant_id', $this->admin->merchant_id)->first();
        $license->not_after = $notAfter;
        $license->status    = $status;
        $license->save();
    }

    public function test_read_is_allowed_when_license_is_locked(): void
    {
        $this->setLicense(now()->addDays(30)->toDateTimeString(), LicenseStatus::Locked);
        $this->actingAs($this->admin)->get('/dashboard')->assertOk();
    }

    public function test_write_is_blocked_when_license_is_locked(): void
    {
        $this->setLicense(now()->addDays(30)->toDateTimeString(), LicenseStatus::Locked);
        $response = $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 7]);
        $response->assertStatus(302);
        $this->assertStringContainsString('terkunci', strtolower(session('license_error') ?? ''));
    }

    public function test_write_is_blocked_when_license_is_expired(): void
    {
        $this->setLicense(now()->subDay()->toDateTimeString(), LicenseStatus::Active);
        $response = $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 7]);
        $response->assertStatus(302);
        $this->assertStringContainsString('kedaluwarsa', strtolower(session('license_error') ?? ''));
    }

    public function test_write_is_allowed_when_license_is_active(): void
    {
        $this->setLicense(now()->addDays(30)->toDateTimeString(), LicenseStatus::Active);
        // Lanjut ke routing normal (write diizinkan).
        $response = $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 7]);
        $response->assertRedirect();
        $this->assertNull(session('license_error'));
    }

    public function test_write_is_allowed_when_license_is_warning(): void
    {
        $this->setLicense(now()->addDays(2)->toDateTimeString(), LicenseStatus::Active);
        $response = $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 7]);
        // WARNING tidak boleh memblokir write -> redirect normal (bukan license_error).
        $response->assertRedirect();
        $this->assertNull(session('license_error'));
    }

    public function test_settings_write_is_persisted(): void
    {
        $this->setLicense(now()->addDays(30)->toDateTimeString(), LicenseStatus::Active);
        $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 14])->assertRedirect();
        $row = DB::table('settings')
            ->where('merchant_id', $this->admin->merchant_id)
            ->where('key', 'grace_period_day')->first();
        $this->assertNotNull($row);
        $this->assertSame(14, json_decode($row->value, true)['v']);
    }

    public function test_perpetual_license_never_blocks_write(): void
    {
        $this->setLicense(null, LicenseStatus::Perpetual);
        $response = $this->actingAs($this->admin)->post('/admin/settings', ['grace_period_day' => 7]);
        $response->assertRedirect();
        $this->assertNull(session('license_error'));
    }
}
