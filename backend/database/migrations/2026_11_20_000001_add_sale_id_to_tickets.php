<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * F6.14 — `tickets.sale_id` (nullable).
 *
 * ⭐ Kenapa: tiket harus bisa **dihubungkan ke penjualan** (invoice)nya.
 *   Tanpa ini:
 *   - saat penjualan di-retry (idempotency key sama), nomor tiket yang
 *     sudah terbit tidak bisa dikembalikan ke kasir → QR tidak bisa dicetak ulang;
 *   - laporan tidak bisa menelusuri tiket ↔ invoice.
 *
 * ⭐ Nullable & tanpa data loss: tiket lama (yang terbit sebelum migrasi ini)
 *   tetap punya `sale_id` NULL.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::statement('ALTER TABLE tickets ADD COLUMN IF NOT EXISTS sale_id BIGINT');

        DB::statement('CREATE INDEX IF NOT EXISTS ix_tickets_sale_id ON tickets (sale_id)');
    }

    public function down(): void
    {
        DB::statement('DROP INDEX IF EXISTS ix_tickets_sale_id');

        DB::statement('ALTER TABLE tickets DROP COLUMN IF EXISTS sale_id');
    }
};
