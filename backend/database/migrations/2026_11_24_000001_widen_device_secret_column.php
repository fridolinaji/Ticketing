<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * P0-6 — Ubah `license_activations.device_secret` ke TEXT.
 *
 * ⭐ Kenapa: nilai `device_secret` kini disimpan **terenkripsi** (AES-256-GCM
 *   lewat APP_KEY) ⇒ base64 dari payload JSON (iv+value+mac+tag) ≈ 280
 *   karakter + prefix `enc:v1:` ⇒ perlu kolom TEXT.
 *   Kolom lama VARCHAR(64) pas untuk secret plaintext 64 hex char
 *   (bin2hex(random_bytes(32))) ⇒ **nilai terenkripsi tidak muat** ⇒ insert
 *   gagal dengan "value too long for type character varying(64)".
 *
 * ⭐ Tanpa data loss: baris lama yang masih plaintext (64 char) tetap utuh
 *   dan tetap terbaca (model punya fallback baca plaintext).
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::statement('ALTER TABLE license_activations ALTER COLUMN device_secret TYPE TEXT');
    }

    public function down(): void
    {
        // ⭐ Hanya aman kalau semua nilai sudah plaintext 64 char atau kurang.
        DB::statement('ALTER TABLE license_activations ALTER COLUMN device_secret TYPE VARCHAR(64)');
    }
};
