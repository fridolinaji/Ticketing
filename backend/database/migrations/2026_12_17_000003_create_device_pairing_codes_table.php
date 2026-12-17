<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Provisioning Gerbang Sederhana (Opsi A) — tabel `device_pairing_codes`.
 *
 * Plan: `Plan-Provisioning-Gerbang-Sederhana-2026-12-17.md` Fase 1.
 *
 * ⚠️ **Kenapa tabel baru, bukan kolom di `device_credentials`:**
 *   `device_credentials` = identitas device YANG TETAP (token, shared key, SN).
 *   Pairing code = **izin sekali pakai &berumur pendek** untuk serialize proses
 *   provisioning. Menumpuk di tabel yang sama ⇒atures jadi membingungkan dan
 *   sulit diaudit (kapan pairing dibuat vs kapan device provisioned).
 *
 * ⭐ `code_hash` = **bcrypt**, bukan plaintext. Kode 6 digit hanya punya
 *   1.000.000 kombinasi ⇒ hash polos (SHA-256) bisa di-brute-force dalam hitungan
 *   menit ⇒ WAJIB bcrypt.
 *
 * ⭐ `consumed_at` = NULL ⇒ belum dipakai. Diisi saat ditukar ⇒ SEKALI PAKAI.
 *
 * ⭐ `expires_at` = now() + 15 menit ⇒ pairing code tidak berlaku selamanya.
 *
 * TIDAK mengubah: `device_credentials` · `terminals` · `gate_sectors` ·
 * `product_sectors`.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE device_pairing_codes (
    id              BIGSERIAL PRIMARY KEY,
    merchant_id     BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
    terminal_id     BIGINT NOT NULL REFERENCES terminals(id) ON DELETE CASCADE,
    kode_gate       INTEGER NOT NULL,
    code_hash       VARCHAR(255) NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    consumed_at     TIMESTAMPTZ NULL,
    consumed_by_sn  VARCHAR(64) NULL,
    created_by      BIGINT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NULL
);
SQL);

        DB::statement('CREATE INDEX ix_device_pairing_code_hash ON device_pairing_codes (code_hash)');
        DB::statement('CREATE INDEX ix_device_pairing_terminal ON device_pairing_codes (terminal_id)');
        DB::statement('CREATE INDEX ix_device_pairing_expires  ON device_pairing_codes (expires_at)');
    }

    public function down(): void
    {
        // Additif & reversible: hapus hanya objek baru.
        DB::unprepared('DROP TABLE IF EXISTS "device_pairing_codes"');
    }
};
