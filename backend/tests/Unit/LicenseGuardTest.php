<?php

namespace Tests\Unit;

use App\Services\License\LicenseGuard;
use App\Services\License\LicenseState;
use App\Services\License\LicenseLockedException;
use App\Services\License\LicenseStatus;
use Carbon\CarbonImmutable;
use PHPUnit\Framework\TestCase;

/**
 * Aturan lisensi (keputusan Aji Sesi 9 & 24): durasi bulanan, tanpa kuota.
 * ACTIVE = semua fitur; WARNING (H-3) = fitur tetap jalan; LOCKED/EXPIRED = tulis ditolak,
 * read & export tetap boleh; PERPETUAL = not_after NULL.
 */
class LicenseGuardTest extends TestCase
{
    private LicenseGuard $guard;
    private CarbonImmutable $now;

    protected function setUp(): void
    {
        parent::setUp();
        $this->guard = new LicenseGuard;
        $this->now   = CarbonImmutable::parse('2026-11-11 10:00:00');
    }

    private function license(?CarbonImmutable $notAfter, LicenseStatus $stored = LicenseStatus::Active): LicenseState
    {
        return new LicenseState($notAfter, $stored);
    }

    public function test_active_when_more_than_three_days_remaining(): void
    {
        $license = $this->license($this->now->addDays(30));
        $this->assertSame(LicenseStatus::Active, $this->guard->status($license, $this->now));
        $this->assertTrue($this->guard->allowsWrite($license, $this->now));
    }

    public function test_warning_when_exactly_three_days_remaining(): void
    {
        $license = $this->license($this->now->addDays(3));
        $this->assertSame(LicenseStatus::Warning, $this->guard->status($license, $this->now));
        $this->assertTrue($this->guard->allowsWrite($license, $this->now), 'WARNING tetap boleh menulis');
    }

    public function test_warning_inside_three_day_window(): void
    {
        $license = $this->license($this->now->addDays(1));
        $this->assertSame(LicenseStatus::Warning, $this->guard->status($license, $this->now));
    }

    public function test_expired_after_not_after(): void
    {
        $license = $this->license($this->now->subSecond());
        $this->assertSame(LicenseStatus::Expired, $this->guard->status($license, $this->now));
    }

    public function test_perpetual_when_not_after_is_null(): void
    {
        $license = $this->license(null);
        $this->assertSame(LicenseStatus::Perpetual, $this->guard->status($license, $this->now));
        $this->assertTrue($this->guard->allowsWrite($license, $this->now));
    }

    public function test_explicit_lock_is_not_reopened_by_time(): void
    {
        $license = $this->license($this->now->addDays(30), LicenseStatus::Locked);
        $this->assertSame(LicenseStatus::Locked, $this->guard->status($license, $this->now));
        $this->assertFalse($this->guard->allowsWrite($license, $this->now));
    }

    public function test_read_is_always_allowed_even_when_locked(): void
    {
        $license = $this->license($this->now->subDay(), LicenseStatus::Locked);
        $this->assertTrue($this->guard->allowsRead($license, $this->now));
    }

    public function test_assert_can_write_throws_when_expired(): void
    {
        $license = $this->license($this->now->subDay());
        $this->expectException(LicenseLockedException::class);
        $this->guard->assertCanWrite($license, $this->now);
    }

    public function test_assert_can_write_does_not_throw_when_active(): void
    {
        $license = $this->license($this->now->addDays(30));
        $this->guard->assertCanWrite($license, $this->now);
        $this->assertTrue(true);
    }

    public function test_remaining_days(): void
    {
        $this->assertSame(30, $this->guard->remainingDays($this->license($this->now->addDays(30)), $this->now));
        $this->assertNull($this->guard->remainingDays($this->license(null), $this->now));
        $this->assertSame(-1, $this->guard->remainingDays($this->license($this->now->subDay()), $this->now));
    }

    public function test_no_transaction_quota_field_in_status_logic(): void
    {
        // Lisensi berbasis durasi: tidak ada kuota transaksi sama sekali.
        $license = $this->license($this->now->addDays(30));
        $this->assertTrue($this->guard->allowsWrite($license, $this->now),
            'izin tulis tidak boleh bergantung jumlah transaksi');
    }
}
