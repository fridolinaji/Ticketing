<?php

namespace App\Services\Gate;

use App\Models\DeviceCredential;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;

/**
 * ⭐ F6.7 (item 5 `Key-Ceremony-Native.md` §7) — hash kredensial `debug_token`.
 *
 * Kenapa: `debug_token` adalah kredensial device. Kalau plaintext, bocornya isi
 * DB = seluruh device bisa diautentikasi sebagai device. Token device lain
 * (`token_hash`) sudah bcrypt — ini menyamakan.
 *
 * Alur tanpa downtime:
 *  1. `backfill()` → semua plaintext yang tersisa di-hash lalu dibersihkan.
 *  2. `migrate()` → device legacy yang plaintext-nya masih ada (mis. baru
 *     di-seed setelah migrasi) di-upgrade **saat pertama kali dipakai** —
 *     plaintext langsung hilang setelah request pertama.
 *
 * ⭐ Token yang sudah di-hash **tidak pernah** diubah — perangkat yang sudah
 *     heartbeat tetap punya token yang sama.
 */
class DebugTokenHasher
{
    /**
     * Hash + bersihkan plaintext `debug_token` yang tersisa.
     *
     * @return int jumlah baris yang di-backfill
     */
    public function backfill(): int
    {
        $count = 0;

        DB::table('device_credentials')
            ->whereNotNull('debug_token')
            ->where('debug_token', '!=', '')
            ->orderBy('id')
            ->each(function ($row) use (&$count) {
                DB::table('device_credentials')
                    ->where('id', $row->id)
                    ->update([
                        'debug_token_hash' => Hash::make((string) $row->debug_token),
                        'debug_token'      => null,
                        'updated_at'       => now(),
                    ]);

                $count++;
            });

        return $count;
    }

    /**
     * Lazy re-hash untuk satu device (saat pertama kali dipakai).
     *
     * Idempoten: device yang sudah punya hash tidak diubah.
     */
    public function migrate(DeviceCredential $credential): bool
    {
        $plain = $credential->debug_token;

        if ($plain === null || $plain === '') {
            return false;
        }

        if ($credential->debug_token_hash !== null && $credential->debug_token_hash !== '') {
            // Sudah punya hash → cukup bersihkan plaintextnya.
            $credential->forceFill(['debug_token' => null])->save();

            return true;
        }

        $credential->forceFill([
            'debug_token_hash' => Hash::make((string) $plain),
            'debug_token'      => null,
        ])->save();

        return true;
    }
}
