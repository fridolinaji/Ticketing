<?php

namespace Tests\Feature\License;

use App\Models\License;
use App\Models\Role;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;

/**
 * ⭐ F5 — Fixture bersama untuk tes modul lisensi.
 *
 * Isi:
 *  - seeding data referensi (merchant ECOPARK, admin Super Admin, lisensi awal)
 *  - pasangan kunci RSA penerbit (private key di file sementara, public key di
 *    tabel `license_trusted_keys`) → kode aktivasi bisa ditandatangani & diverifikasi
 *  - helper pembuatan kode aktivasi
 *  - helper user dengan role tertentu
 */
trait LicenseFixtures
{
    /** Id kunci penerbit yang dipakai test. */
    protected const ISSUER_KEY_ID = 'k2026a';

    /**
     * ⭐⭐⭐ Momen waktu yang DIBEKUKAN untuk seluruh test lisensi.
     *
     * ⭐ Kenapa (2 Des 2026): fixture lisensi memakai periode **`2026-11`**
     *   dengan `not_after = 2026-11-30 23:59:59`. Status lisensi dihitung
     *   oleh `LicenseGuard` — satu-satunya sumber kebenaran:
     *   `now > not_after` ⇒ EXPIRED.
     *   ⇒ begitu waktu nyata melewati 30 Nov 2026, test ini **menua** dan
     *     gagal (terbukti: `LicenseActivateTest` gagal `'active'` vs
     *     `'expired'` pada 2 Des 2026) — padahal **tidak ada bug produk**.
     *
     * ⭐ Solusi: bekukan waktu ke tengah periode lisensi (15 Nov 2026).
     *   - Jauh dari `not_after` (H-15) ⇒ status `active`, bukan `warning`.
     *   - Semua test lain memakai `now()` **relatif** (`now()->addMonth()`,
     *     `now()->subDay()`) ⇒ tetap benar saat waktu dibekukan.
     *   - Test jadi **deterministik selamanya** — tidak akan menua lagi.
     *
     * ⚠️ Direset di `tearDownLicenseFixtures()` ⇒ tidak bocor ke test lain.
     */
    protected const FROZEN_NOW = '2026-11-15 12:00:00';

    /** PEM private key penerbit (per kelas test). */
    protected static string $issuerPrivatePem = '';

    /** PEM public key penerbit (per kelas test). */
    protected static string $issuerPublicPem = '';

    /** Path file private key sementara. */
    protected string $issuerKeyPath = '';

    /** Merchant seeded (ECOPARK). */
    protected \App\Models\Merchant $merchant;

    protected function setUpLicenseFixtures(): void
    {
        // ⭐ Bekukan waktu dulu — SEBELUM seeding, supaya `now()` di seluruh
        // fixture (trusted key, lisensi awal, kode aktivasi) konsisten.
        $this->travelTo(self::FROZEN_NOW);

        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = \App\Models\Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();

        if (self::$issuerPrivatePem === '') {
            $key = openssl_pkey_new([
                'private_key_bits' => 2048,
                'private_key_type' => OPENSSL_KEYTYPE_RSA,
            ]);

            // ⭐ openssl_pkey_export menulis ke variabel LOKAL, bukan static property.
            $pem = '';
            openssl_pkey_export($key, $pem);
            self::$issuerPrivatePem = $pem;
            self::$issuerPublicPem = openssl_pkey_get_details($key)['key'];
        }

        $this->issuerKeyPath = sys_get_temp_dir().'/f5-issuer-'.getmypid().'.pem';
        file_put_contents($this->issuerKeyPath, self::$issuerPrivatePem);

        config([
            'license.issuer_private_key_path' => $this->issuerKeyPath,
            'license.issuer_key_id'             => self::ISSUER_KEY_ID,
        ]);

        DB::table('license_trusted_keys')->updateOrInsert(
            ['key_id' => self::ISSUER_KEY_ID],
            [
                'pem'        => self::$issuerPublicPem,
                'valid_from' => now()->subDay(),
                'valid_to'   => null,
                'created_at' => now(),
            ],
        );
    }

    protected function tearDownLicenseFixtures(): void
    {
        // ⭐ Kembalikan waktu ke real — supaya tidak bocor ke test lain.
        $this->travelBack();

        if ($this->issuerKeyPath !== '' && is_file($this->issuerKeyPath)) {
            unlink($this->issuerKeyPath);
        }
    }

    /** Admin seeded (Super Admin — punya license.view & license.manage). */
    protected function superAdmin(): User
    {
        return User::where('username', 'admin')->firstOrFail();
    }

    /**
     * User dengan role tertentu.
     *
     * ⭐ `role_id` (FK) DAN `role_name` (wire contract) disetel BERSAMAAN — kalau
     * tidak, resolusi role fail-closed dan akses jadi nol.
     */
    protected function userWithRole(string $roleCode): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();

        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();

        return $user->fresh();
    }

    /** User dengan role tanpa permission lisensi sama sekali (untuk uji 403). */
    protected function userWithoutLicensePermission(): User
    {
        $role = Role::create([
            'merchant_id'   => $this->merchant->id,
            'code'          => 'TanpaIzinLisensi',
            'name'          => 'Tanpa Izin Lisensi',
            'landing_route' => '/dashboard',
            'is_system'     => false,
        ]);

        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_id' => $role->id, 'role_name' => 'TanpaIzinLisensi'])->save();

        return $user->fresh();
    }

    /** Merchant seeded (ECOPARK). */
    protected function merchant()
    {
        return $this->merchant;
    }

    /**
     * Payload kode aktivasi default.
     *
     * @param  array<string,mixed>  $overrides
     * @return array<string,mixed>
     */
    protected function activationPayload(array $overrides = []): array
    {
        return array_merge([
            'v'           => 1,
            'key_id'      => self::ISSUER_KEY_ID,
            'merchant_id' => $this->merchant->id,
            'period'      => '2026-11',
            'starts_at'   => '2026-11-01T00:00:00+07:00',
            'not_after'   => '2026-11-30T23:59:59+07:00',
            'issued_at'   => '2026-11-01T09:00:00+07:00',
            'code_id'     => 'c0de-'.substr(hash('sha256', uniqid('', true)), 0, 8),
        ], $overrides);
    }

    /** Tandatangani payload jadi kode aktivasi (`LIC1....`). */
    protected function issueCode(array $overrides = []): string
    {
        return app(\App\Services\License\LicenseSigner::class)->sign($this->activationPayload($overrides));
    }

    /** Kode aktivasi yang tanda tangannya sudah dirusak (untuk uji penolakan). */
    protected function tamperedCode(array $overrides = []): string
    {
        $code = $this->issueCode($overrides);
        $parts = explode('.', $code);
        $mid = 5;
        $parts[1][$mid] = ($parts[1][$mid] ?? 'A') === 'B' ? 'C' : 'B';

        return implode('.', $parts);
    }

    /** Lisensi milik merchant seeded. */
    protected function seededLicense(): License
    {
        return License::where('merchant_id', $this->merchant->id)->latest('id')->firstOrFail();
    }

    /** User acak (bukan admin) untuk fixture perangkat. */
    protected function makeUser(string $username, string $roleCode = 'Outlet'): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();

        return User::create([
            'merchant_id'   => $this->merchant->id,
            'username'      => $username,
            'email'         => $username.'@ecopark.local',
            'password_hash' => Hash::make('secret-'.$username),
            'full_name'     => ucfirst($username),
            'role_id'       => $role->id,
            'role_name'     => $roleCode,
            'is_active'     => true,
        ]);
    }
}
