<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F5.1 — Tabel public key tepercaya.
 *
 * ⭐ Kenapa tabel BARU (bukan `settings`):
 * `settings` punya CHECK `scope IN ('merchant','outlet')` dan `merchant_id` NOT NULL —
 * public key penerbit bersifat GLOBAL (bukan setelan tenant), jadi tidak muat di sana.
 * Tabel dedicated = semantik benar + rotasi kunci (F6.21) tanpa mengubah schema existing.
 *
 * Isi: public key RSA milik penerbit (kita). **Private key TIDAK pernah ada di server klien.**
 * Ini yang membuat lisensi punya nilai komersial: klien hanya bisa MEMVERIFIKASI.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE license_trusted_keys (
  id         BIGSERIAL PRIMARY KEY,
  key_id     VARCHAR(64) NOT NULL UNIQUE,      -- id kunci, mis. 'k2026a'
  pem        TEXT NOT NULL,                    -- public key PEM
  valid_from TIMESTAMPTZ NOT NULL DEFAULT now(),
  valid_to   TIMESTAMPTZ,                      -- NULL = berlaku tanpa batas
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_license_trusted_keys_valid ON license_trusted_keys (valid_from, valid_to);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "license_trusted_keys"');
    }
};
