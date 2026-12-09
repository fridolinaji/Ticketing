<?php

namespace Tests\Feature;

use App\Models\License;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\Permission;
use App\Models\Role;
use App\Models\TerminalType;
use App\Models\User;
use App\Services\License\LicenseStatus;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * Verifikasi data referensi hasil seeder: tenant, outlet, tipe terminal (kode existing),
 * role (wire contract), lisensi durasi bulanan, dan user admin (password ter-hash).
 */
class ReferenceDataSeederTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    public function test_merchant_and_outlet_created(): void
    {
        $m = Merchant::first();
        $this->assertNotNull($m);
        $this->assertSame('taman-kyai-langgeng', $m->code);
        $this->assertSame(1, Outlet::count());
        $this->assertSame('POS Taman Kyai Langgeng 1-0051', Outlet::first()->name);
    }

    public function test_terminal_types_keep_existing_wire_codes(): void
    {
        $map = TerminalType::pluck('name', 'code')->all();
        $this->assertSame('EDC',       $map['1'] ?? null);
        $this->assertSame('Gate',      $map['2'] ?? null);
        $this->assertSame('POS',       $map['4'] ?? null);
        $this->assertSame('Kiosk',     $map['5'] ?? null);
        $this->assertSame('Locker',    $map['6'] ?? null);
        $this->assertSame('Dashboard', $map['7'] ?? null);
    }

    public function test_roles_use_existing_role_name_wire_contract(): void
    {
        $codes = Role::pluck('code')->sort()->values()->all();
        $this->assertSame(['Finance', 'Operator', 'Outlet', 'SuperAdmin'], $codes);
    }

    public function test_permissions_seeded(): void
    {
        $this->assertGreaterThan(0, Permission::count());
        $this->assertTrue(Permission::where('code', 'report.revenue')->exists());
    }

    public function test_license_is_duration_based_monthly_without_quota(): void
    {
        $license = License::first();
        $this->assertNotNull($license);
        $this->assertSame('monthly', $license->period);
        $this->assertSame(LicenseStatus::Active, $license->status);
        $this->assertNotNull($license->not_after);
        $this->assertEqualsWithDelta(30.0, (float) $license->starts_at->diffInDays($license->not_after, true), 0.01);
    }

    public function test_admin_user_password_is_hashed_not_plaintext(): void
    {
        $admin = User::where('username', 'admin')->first();
        $this->assertNotNull($admin);
        $this->assertNotSame('', $admin->password_hash);
        $algo = password_get_info($admin->password_hash)['algo'] ?? null;
        $this->assertNotNull($algo, 'password harus punya algo hash');
        $this->assertNotSame('unknown', $algo, 'password harus ter-hash bcrypt/argon, bukan plaintext');
        $this->assertStringStartsWith('$', $admin->password_hash);
        $this->assertGreaterThan(40, strlen($admin->password_hash), 'hash bcrypt/argon >= 60 karakter');
        $this->assertSame('SuperAdmin', $admin->role_name);
    }
}
