<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F8.3 — Grant bertanda tangan pada lisensi.
 *
 * ⭐ Kenapa kolom ini perlu (server lokal milik klien):
 *
 *   Sebelum kolom ini, sumber kebenaran status lisensi = kolom `not_after` &
 *   `status` di tabel `licenses`. Karena server-nya milik klien, satu query
 *   SQL sudah cukup untuk meloloskan semua pembayaran:
 *       UPDATE licenses SET not_after = NULL, status = 'perpetual';
 *
 *   Setelah kolom ini, sumber kebenaran = **payload bertanda tangan** yang
 *   disimpan di `grant_code`. Tanda tangannya diverifikasi ulang tiap
 *   request memakai public key penerbit (dari file milik root).
 *   ⇒ Manipulasi kolom `not_after`/`status` tidak lagi berpengaruh.
 *
 * ⭐ `grant_code` = kode aktivasi lengkap (`LIC1.<payload>.<signature>`).
 *   Payload & signature dapat diekstrak dari kode ini, jadi tidak perlu
 *   kolom terpisah — sekaligus guaranteeing kode yang diverifikasi adalah
 *   persis kode yang pernah diredeem.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
ALTER TABLE licenses
  ADD COLUMN IF NOT EXISTS grant_code   TEXT,
  ADD COLUMN IF NOT EXISTS grant_key_id VARCHAR(64);

COMMENT ON COLUMN licenses.grant_code IS
  'Kode aktivasi bertanda tangan (LIC1.<payload>.<signature>) — sumber kebenaran status lisensi.';
COMMENT ON COLUMN licenses.grant_key_id IS
  'key_id penerbit yang menandatangani grant_code.';
SQL);
    }

    public function down(): void
    {
        DB::unprepared(<<<'SQL'
ALTER TABLE licenses
  DROP COLUMN IF EXISTS grant_key_id,
  DROP COLUMN IF EXISTS grant_code;
SQL);
    }
};
