<?php

namespace Database\Seeders;

use App\Models\License;
use App\Models\Product;
use App\Models\ProductCategory;
use App\Models\ProductPrice;
use App\Models\ProductSector;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Terminal;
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
            ['code' => 'taman-kyai-langgeng'],
            ['name' => 'Taman Wahana Ecopark', 'legal_name' => 'Taman Kyai Langgeng', 'active' => true]
        );

        $outletType = OutletType::updateOrCreate(
            ['merchant_id' => $merchant->id, 'code' => 'MAIN'],
            ['name' => 'Outlet Utama']
        );

        $outlet = Outlet::updateOrCreate(
            ['merchant_id' => $merchant->id, 'code' => 'taman-kyai-langgeng-1-0051'],
            ['outlet_type_id' => $outletType->id, 'name' => 'POS Taman Kyai Langgeng 1-0051',
             'address' => 'Taman Kyai Langgeng, Magelang, Jawa Tengah', 'active' => true]
        );

        // Tipe terminal — kode angka kompatibel dengan sistem existing.
        // ⭐ code '3' (Loket) — slot yang dari awal dilompati, kini dipakai
        //   untuk alat kasir (Opsi B, 23 Des 2026).
        foreach ([
            '1' => 'EDC', '2' => 'Gate', '3' => 'Loket', '4' => 'POS',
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

        // ⭐⭐⭐ F8.3 — Lisensi TIDAK lagi dibuat otomatis di production.
        //
        //   Sebelumnya seeder ini membuat lisensi 30 hari GRATIS. Di server
        //   lokal klien, itu berarti klien mendapat lisensi tanpa pernah
        //   membayar — dan karena `not_after` ada di DB, bisa diperpanjang
        //   sendiri.
        //
        //   ⇒ Di production, lisensi HANYA bisa masuk lewat kode aktivasi
        //     yang DITERBITKAN VENDOR (tools/license-vendor/issue-license.sh).
        //   ⇒ Di dev/pilot, seeder tetap membuat lisensi demo supaya flow
        //     bisa diuji tanpa Issuance manual.
        if (! app()->environment('production')) {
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
        } else {
            // ⭐ Production: tanpa lisensi ⇒ server WAJIB dikonfigurasi
            //   (panel admin → /admin/license → Redeem kode dari vendor).
            $this->command?->warn('Production: lisensi TIDAK di-seed. Redeem kode aktivasi dari vendor di /admin/license.');
        }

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

        // ═══════════════════════════════════════════════════════════
        // ⭐ F1 — Terminal gate, kredensial device, produk, sektor & tiket sampel
        // ═══════════════════════════════════════════════════════════
        // ⭐ Kode terminal type di sistem existing = ANGKA ('2' = Gate), bukan teks.
        $gateType = TerminalType::where('code', '2')->first();
        if (! $gateType) {
            throw new \RuntimeException('Terminal type Gate (code 2) belum ada di seed referensi.');
        }
        $terminal = Terminal::updateOrCreate(
            ['merchant_id' => $merchant->id, 'terminal_code' => 'pos-taman-kyai-langgeng-1-0051'],
            [
                'outlet_id'        => $outlet->id,
                'terminal_type_id' => $gateType->id,
                'name'             => 'Gerbang Utama',
                'bank_code'        => 'BCA',
                'bank_mid'         => 'taman-kyai-langgeng',
                'bank_tid'         => 'pos-taman-kyai-langgeng-1-0051',
                'online'           => false,
                'active'           => true,
            ]
        );

        // Kredensial device — token disimpan HASH. `debug_token` juga HASH
        // (F6.7): device yang mengetahuinya tetap punya token yang sama,
        // server tidak perlu menyimpan plaintext-nya.
        $deviceToken = env('SEED_DEVICE_TOKEN');
        if ($deviceToken === null || $deviceToken === '') {
            $deviceToken = Str::password(32);
            $secretPath = storage_path('app/private/seed-device-token.txt');
            @mkdir(dirname($secretPath), 0700, true);
            file_put_contents($secretPath, $deviceToken.PHP_EOL);
            @chmod($secretPath, 0600);
            $this->command?->warn("SEED_DEVICE_TOKEN tidak diset -> dibuat acak, disimpan di: {$secretPath}");
        }

        DB::table('device_credentials')->updateOrInsert(
            ['merchant_id' => $merchant->id, 'terminal_code' => 'pos-taman-kyai-langgeng-1-0051'],
            [
                'terminal_id'      => $terminal->id,
                'token_hash'       => Hash::make($deviceToken),
                'debug_token_hash' => Hash::make($deviceToken),
                'debug_token'      => null,
                'sn'               => 'TN03201E40006',
                'imei'             => '000000000000000',
                'enable_mdd_card'  => true,
                'created_at'       => now(),
                'updated_at'       => now(),
            ]
        );

        // Produk + sektor (sesi/kapasitas) + mapping ke terminal.
        $category = ProductCategory::where('merchant_id', $merchant->id)->first();
        if (! $category) {
            $category = ProductCategory::updateOrCreate(
                ['merchant_id' => $merchant->id, 'code' => 'wahana'],
                ['name' => 'Wahana']
            );
        }

        $product = Product::updateOrCreate(
            ['merchant_id' => $merchant->id, 'code' => 'WHA-001'],
            [
                'category_id'      => $category->id,
                'name'             => 'Wahana Utama',
                'product_type'     => 'ticket',
                'price'            => 50000,
                'rental_deposit'   => 0,
                'duration_minutes' => 10,
                'active'           => true,
            ]
        );

        ProductPrice::updateOrCreate(
            ['merchant_id' => $merchant->id, 'product_id' => $product->id, 'price_type' => 'default'],
            ['price' => 50000, 'effective_from' => now()->subDay(), 'effective_to' => null]
        );

        $sector = ProductSector::updateOrCreate(
            ['merchant_id' => $merchant->id, 'product_id' => $product->id, 'kode_gate' => 1],
            ['quota_number' => 100, 'sector_name' => 'Sektor 1', 'active' => true]
        );

        GateSector::updateOrCreate(
            ['merchant_id' => $merchant->id, 'terminal_id' => $terminal->id, 'product_sector_id' => $sector->id],
            ['quota_number' => 100]
        );

        // Tiket sampel untuk uji alur gate (dev/seed saja).
        foreach ([
            ['TKT-ACTIVE-001', 'active',   now()->addHours(6)],
            ['TKT-EXPIRED-001','expired', now()->subHour()],
        ] as [$no, $status, $expiredAt]) {
            $exists = DB::table('tickets')->where('merchant_id', $merchant->id)->where('ticket_no', $no)->exists();
            if ($exists) {
                continue;
            }
            DB::table('tickets')->insert([
                'merchant_id'       => $merchant->id,
                'product_id'        => $product->id,
                'product_sector_id' => $sector->id,
                'outlet_id'         => $outlet->id,
                'terminal_id'       => $terminal->id,
                'ticket_no'         => $no,
                'amount'            => 50000,
                'purchased_at'      => now(),
                'expired_at'        => $expiredAt,
                'status'            => $status,
                'created_at'        => now(),
                'updated_at'        => now(),
            ]);
        }
    }
}
