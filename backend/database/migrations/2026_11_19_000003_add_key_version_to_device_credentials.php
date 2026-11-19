<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F6.7 — Versi master key per device.
 *
 * ⭐ Dipakai saat rotasi master key (keyring multi-versi): kolom ini mencatat
 * versi keyring yang MENGENKripsi `device_key_ciphertext` milik device tsb.
 * Tanpa kolom ini, device yang belum dirotasi tidak bisa didekripsi saat
 * master key aktif berubah.
 *
 * Default 1 = device lama (dienkripsi dengan versi 1).
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::statement('ALTER TABLE device_credentials ADD COLUMN device_key_version INTEGER NOT NULL DEFAULT 1');
    }

    public function down(): void
    {
        DB::statement('ALTER TABLE device_credentials DROP COLUMN IF EXISTS device_key_version');
    }
};
