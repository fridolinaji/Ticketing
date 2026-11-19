<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F5.1 — `device_secret` pada `license_activations`.
 *
 * Token acak per perangkat (32 byte hex). Dipakai perangkat untuk membuktikan diri
 * saat heartbeat, tanpa perlu revealing kode aktivasi (kode = grant lisensi, nilainya
 * tidak boleh bocor ke pihak ketiga).
 *
 * ⭐ Nullable → baris lama (tanpa device_secret) tetap utuh, tidak ada data yang hilang.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::statement('ALTER TABLE license_activations ADD COLUMN device_secret VARCHAR(64)');
    }

    public function down(): void
    {
        DB::statement('ALTER TABLE license_activations DROP COLUMN IF EXISTS device_secret');
    }
};
