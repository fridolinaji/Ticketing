<?php

namespace Database\Seeders;

use App\Models\License;
use App\Models\Merchant;
use App\Models\Outlet;
use App\Models\OutletType;
use App\Models\Permission;
use App\Models\Role;
use App\Models\TerminalType;
use App\Models\User;
use App\Services\License\LicenseStatus;
use Carbon\CarbonImmutable;
use Illuminate\Database\Seeder;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Str;

/**
 * Data referensi awal.
 *
 * ⭐ANGKA `terminal_types.code` memakai ANGKA DARI SISTEM EXISTING (wire contract):
 *    EDC=1, Gate=2, POS=4, Kiosk=5, Locker=6, Dashboard=7
 * ⭐ANGKA `roles.code` memakai role_name dari wire contract existing:
 *    Operator | Finance | Outlet | SuperAdmin
 */
class ReferenceDataSeeder extends Seeder
{
    public function run(): void
    {
        $merchant = Merchant::updateOrCreate(
            ['code' => 'ECOPARK'],
            ['name' => 'Taman Wahana Ecopark', 'legal_name' => 'Ec opark', 'active' => true]
        );

        $outletType = OutletType::updateOrCreate(
            ['merchant_id' => $merchant->id, 'code' => 'MAIN'],
            ['name' => 'Outlet Utama']
        );

        $outlet = Outlet::updateOrCreate(
            ['merchant_id' => $merchant->id, 'code' => 'TKL-ECOPARK'],
            ['outlet_type_id' => $outletType->id, 'name' => 'TKL Ecopark',
             'address' => 'Ecopark, Magelang, Jawa Tengah', 'active' => true]
        );

        // Tipe terminal — kode angka kompatibel dengan sistem existing.
        foreach ([
            '1' => 'EDC', '2' => 'Gate', '4' => 'POS',
            '5' => 'Kiosk', '6' => 'Locker', '7' => 'Dashboard',
        ] as $code => $name) {
            TerminalType::updateOrCreate(['code' => $code], ['name' => $name]);
        }

        // Role — landing_route = tujuan setelah login (perilaku terverifikasi di admin existing).
        $roles = [
            ['code' => 'SuperAdmin', 'name' => 'Super Admin', 'landing_route' => '/dashboard'],
            ['code' => 'Operator',    'name' => 'Operator',    'landing_route' => '/dashboard'],
            ['code' => 'Finance',     'name' => 'Finance',     'landing_route' => '/dashboard'],
            ['code' => 'Outlet',      'name' => 'Outlet',      'landing_route' => '/dashboard'],
        ];
        foreach ($roles as $r) {
            Role::updateOrCreate(
                ['merchant_id' => $merchant->id, 'code' => $r['code']],
                ['name' => $r['name'], 'landing_route' => $r['landing_route'], 'is_system' => true]
            );
        }

        // Permission — set minimal yang dipakai modul yang sedang dibangun.
        // ⭐ Daftar lengkap 58 slug dari admin existing belum tersimpan (panel existing mati);
        //   dilengkapi di Fase F4 saat bisa diekstraksi ulang.
        $permissions = [
            ['report.revenue',    'Laporan Pendapatan',  'report'],
            ['report.transaction','Laporan Transaksi',   'report'],
            ['report.floating',   'Laporan Floating',    'report'],
            ['report.card',       'Laporan Kartu',       'report'],
            ['master.product',    'Master Produk',       'master'],
            ['master.sector',     'Master Wahana',       'master'],
            ['master.terminal',   'Master Terminal',     'master'],
            ['master.gate',       'Master Gate',         'master'],
            ['master.outlet',     'Master Outlet',       'master'],
            ['user.view',         'Lihat Pengguna',      'user'],
            ['user.manage',       'Kelola Pengguna',     'user'],
            ['role.manage',       'Kelola Role',         'user'],
            ['license.view',      'Lihat Lisensi',       'license'],
            ['license.manage',    'Kelola Lisensi',      'license'],
            ['device.view',       'Lihat Device',        'device'],
            ['device.manage',     'Kelola Device',       'device'],
            ['transaction.topup', 'Top-up Kartu',        'transaction'],
            ['transaction.refund','Refund',              'transaction'],
            ['transaction.redeem','Redeem Tiket',        'transaction'],
            ['transaction.exit',  'Exit Tiket',          'transaction'],
            ['settings.view',     'Lihat Pengaturan',    'settings'],
            ['settings.manage',   'Kelola Pengaturan',   'settings'],
        ];
        foreach ($permissions as [$code, $name, $module]) {
            Permission::updateOrCreate(
                ['merchant_id' => $merchant->id, 'code' => $code],
                ['name' => $name, 'module' => $module]
            );
        }

        // ⭐ Pemetaan role -> permission.
        // Baseline v1 = 22 slug untuk modul yang sedang dibangun.
        // Daftar lengkap 58 slug dari admin existing belum tersimpan (panel existing mati)
        // -> dilengkapi bertahap per modul, TIDAK dikarang.
        $rolePermissions = [
            'SuperAdmin' => ['*'],
            'Operator'   => ['report.revenue','report.transaction','report.floating','report.card',
                             'master.product','master.sector','master.terminal','master.gate',
                             'transaction.topup','transaction.redeem','transaction.exit','device.view'],
            'Finance'    => ['report.revenue','report.transaction','report.floating','report.card',
                             'transaction.refund','settings.view'],
            'Outlet'     => ['report.transaction','report.card','transaction.topup','transaction.refund'],
        ];
        $allPermissions = Permission::where('merchant_id', $merchant->id)->get();
        foreach ($rolePermissions as $roleCode => $codes) {
            $role = Role::where('merchant_id', $merchant->id)->where('code', $roleCode)->first();
            if (! $role) { continue; }
            $ids = [];
            foreach ($allPermissions as $perm) {
                if (in_array('*', $codes, true) || in_array($perm->code, $codes, true)) {
                    $ids[] = $perm->id;
                }
            }
            $role->permissions()->sync($ids);
        }

        // Lisensi — durasi bulanan, TANPA kuota. not_after = +30 hari.
        $starts = CarbonImmutable::now();
        License::updateOrCreate(
            ['merchant_id' => $merchant->id, 'period' => 'monthly'],
            [
                'starts_at'   => $starts,
                'not_after'   => $starts->addDays(30),
                'status'      => LicenseStatus::Active,
                'token'       => hash('sha256', Str::random(64)),
                'issued_at'   => $starts,
            ]
        );

        // Admin awal — password dari env, JANGAN hardcode di repo.
        $adminPassword = env('SEED_ADMIN_PASSWORD');
        if ($adminPassword === null || $adminPassword === '') {
            $adminPassword = Str::password(24);
            // ⭐ Secret TIDAK boleh dicetak ke stdout/log.
            //   Disimpan ke file privat mode 600; path-nya saja yang ditampilkan.
            $secretPath = storage_path('app/private/seed-admin-password.txt');
            @mkdir(dirname($secretPath), 0700, true);
            file_put_contents($secretPath, $adminPassword.PHP_EOL);
            @chmod($secretPath, 0600);
            $this->command?->warn("SEED_ADMIN_PASSWORD tidak diset -> dibuat acak, disimpan di: {$secretPath}");
        }
        $adminRole = Role::where('merchant_id', $merchant->id)->where('code', 'SuperAdmin')->first();
        User::updateOrCreate(
            ['merchant_id' => $merchant->id, 'username' => 'admin'],
            [
                'outlet_id'    => $outlet->id,
                'user_type'    => 'admin',
                'email'        => 'admin@ecopark.local',
                'password_hash'=> Hash::make($adminPassword),
                'full_name'    => 'Administrator',
                'role_id'      => $adminRole?->id,
                'role_name'    => 'SuperAdmin',
                'is_active'    => true,
            ]
        );
        $admin = User::where('merchant_id', $merchant->id)->where('username', 'admin')->first();
        if ($admin) {
            DB::table('user_outlets')->updateOrInsert(
                ['user_id' => $admin->id, 'outlet_id' => $outlet->id],
                []
            );
        }
    }
}
