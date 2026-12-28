<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ PROFIL I/O PER TERMINAL — konfigurasi reader & palang per perangkat.
 *
 * 28 Des 2026 (Aji): "palang harus sustain di segala kondisi" ⇒ konfigurasi
 * I/O **tidak boleh dipatok di dalam APK**; ia datang dari server per terminal.
 *
 * Contoh isi (`profile`, JSONB):
 * ```json
 * {
 *   "reader":  { "mode": "com", "path": "/dev/dc_spi32765.0", "baud": 115200 },
 *   "barrier": { "media": "serial", "port": "/dev/ttyS2", "baud": 9600,
 *                "channel": 1, "open_hold_ms": 5000 }
 * }
 * ```
 *
 * ⚠️ Profiling **BUKAN** izin membuka palang — palang hanya boleh terbuka bila
 * transaksi server mengizinkan (K-A1, fail-closed total).
 *
 * Tabel terpisah (bukan kolom di `terminals`) ⇒:
 *  · additive & reversibel,
 *  · tidak menggeser kolom yang sudah dipakai device lama,
 *  · satu baris per terminal (unik).
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE terminal_io_profiles (
    id          BIGSERIAL PRIMARY KEY,
    merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
    terminal_id BIGINT NOT NULL REFERENCES terminals(id) ON DELETE CASCADE,
    profile     JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_by  BIGINT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NULL
);
SQL);

        DB::statement('CREATE UNIQUE INDEX ux_terminal_io_profile ON terminal_io_profiles (terminal_id)');
    }

    public function down(): void
    {
        DB::unprepared('DROP TABLE IF EXISTS "terminal_io_profiles"');
    }
};
