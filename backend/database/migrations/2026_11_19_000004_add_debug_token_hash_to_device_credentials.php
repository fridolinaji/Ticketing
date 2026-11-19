<?php

use App\Services\Gate\DebugTokenHasher;
use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F6.7 (item 5 `Key-Ceremony-Native.md` §7) — `debug_token` di-hash.
 *
 * ⭐ Kenapa: `debug_token` adalah kredensial device. Plaintext di DB = bocor DB
 * = seluruh device bisa diautentikasi. Token device selalu `token_hash` (bcrypt);
 * sekarang `debug_token` ikut pola yang sama.
 *
 * Backfill: baris lama yang masih plaintext → di-hash (bcrypt) lalu plaintext
 * DIBERSIHKAN (di-NULL-kan). Device lama **tetap bisa auth** (token yang sama).
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::statement('ALTER TABLE device_credentials ADD COLUMN IF NOT EXISTS debug_token_hash VARCHAR(255)');

        // ⭐ Backfill lewat service yang sama dengan runtime → 1 implementasi.
        (new DebugTokenHasher())->backfill();
    }

    public function down(): void
    {
        DB::statement('ALTER TABLE device_credentials DROP COLUMN IF EXISTS debug_token_hash');
    }
};
