<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * Fase 2 — Ledger saldo **per-gate** (`card_gate_balances`).
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 2.
 * Keputusan: D1 (rupiah) · D2 (tabel baru) · D3 (agregat display) · D4 (kode_gate kosong → tolak).
 *
 * ⭐ Kenapa tabel BARU, bukan diubah `card_balances`:
 *   `card_balances` ber-PK `(card_id)` = **1 baris per kartu** = saldo GLOBAL.
 *   Model per-gate butuh **1 baris per (kartu, gate)** ⇒ PK harus berubah ⇒
 *   risiko pada tabel live. Tabel baru = **additive**, rollback cukup
 *   `DROP TABLE` dan app lama tetap jalan.
 *
 * ⭐ Bucket key = `kode_gate` (bukan `terminal_id`):
 *   1 wahana boleh punya BANYAK terminal (lihat `gate_sectors`, tidak ada unique
 *   di `product_sector_id`) ⇒ semua terminalnya harus fallback ke **satu bucket**.
 *   Dengan key `kode_gate`, top-up di Loket Wahana X bisa dipakai di gate mana pun
 *   milik Wahana X — persis invarian bisnis.
 *
 * ⭐ `kode_gate = 0` = bucket "belum dialokasikan" — dipakai backfill Fase 6 untuk
 *   transaksi lama yang tidak bisa diatribusi. **Tidak boleh** dipakai deduct.
 *
 * ⭐ Uang = **integer rupiah** (BIGINT). Tidak ada float / numeric (Hard Rule 15).
 *
 * TIDAK mengubah: `cards` · `card_balances` · `card_transactions` · `product_sectors` ·
 * `gate_sectors` · `topup_amount_items`.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE card_gate_balances (
    id            BIGSERIAL PRIMARY KEY,
    merchant_id   BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
    card_id       BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
    kode_gate     INTEGER NOT NULL,             -- scope bucket; 0 = belum dialokasikan
    prev_balance  BIGINT NOT NULL DEFAULT 0,     -- rupiah, integer exact
    last_balance  BIGINT NOT NULL DEFAULT 0,     -- rupiah, integer exact
    diff          BIGINT NOT NULL DEFAULT 0,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (card_id, kode_gate)
);
SQL);

        DB::statement(
            'CREATE INDEX ix_card_gate_bal_card ON card_gate_balances (card_id, kode_gate)'
        );
    }

    public function down(): void
    {
        // ⭐ Additif & reversible: hapus hanya objek baru.
        // Data lama (`cards`, `card_balances`, `card_transactions`) tidak tersentuh
        // ⇒ app versi lama tetap bisa jalan setelah rollback.
        DB::unprepared('DROP TABLE IF EXISTS "card_gate_balances"');
    }
};
