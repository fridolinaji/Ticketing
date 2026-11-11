<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M3 — Terminal & Gate
 *
 * SUMBER: `Skema-Database.md` §2 (DDL yang sudah di-ACC Aji, Sesi 24).
 * Validasi: 69/69 statement valid, 105 FK bersih, 22 index, 28 UNIQUE, 12 CHECK, 10/10 aturan bisnis lolos.
 *
 * SQL dipakai mentah (bukan re-transkripsi) agar tidak ada drift dari skema yang disetujui.
 * CREATE TABLE diurutkan ulang secara topologis berdasarkan dependensi FK
 * (ACCed DDL membuat `users` sebelum `roles` — bug urutan, bukan bug skema).
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE terminal_types (
  id   BIGSERIAL PRIMARY KEY,
  code VARCHAR(30) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL
  -- existing: Gate | EDC | POS | Kiosk | Locker | Dashboard
);

CREATE TABLE terminals (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  terminal_type_id BIGINT NOT NULL REFERENCES terminal_types(id),
  terminal_code  VARCHAR(50) NOT NULL,           -- kode terminal
  name           VARCHAR(150) NOT NULL,
  bank_code      VARCHAR(30),                    -- pemetaan bank code (translateBankCode)
  bank_mid       VARCHAR(30),                    -- merchant id per bank (getBankMid)
  bank_tid       VARCHAR(30),                    -- terminal id per bank (getBankTid)
  online         BOOLEAN NOT NULL DEFAULT TRUE,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, terminal_code)
);

CREATE TABLE terminal_users (
  id          BIGSERIAL PRIMARY KEY,
  terminal_id BIGINT NOT NULL REFERENCES terminals(id) ON DELETE CASCADE,
  user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  outlet_id   BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (terminal_id, user_id)
);

CREATE TABLE gate_sectors (
  id               BIGSERIAL PRIMARY KEY,
  merchant_id      BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  terminal_id      BIGINT NOT NULL REFERENCES terminals(id) ON DELETE CASCADE,
  product_sector_id BIGINT NOT NULL REFERENCES product_sectors(id) ON DELETE CASCADE,
  quota_number     INTEGER NOT NULL,             -- snapshot kuota saat mapping dibuat
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (terminal_id, product_sector_id)
);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "gate_sectors",
                "terminal_users",
                "terminals",
                "terminal_types" CASCADE');
    }
};
