<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M9 — Pengaturan, Audit & Sync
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
CREATE TABLE settings (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id   BIGINT REFERENCES outlets(id) ON DELETE CASCADE,  -- NULL = global merchant
  scope       VARCHAR(20) NOT NULL DEFAULT 'merchant' CHECK (scope IN ('merchant','outlet')),
  key         VARCHAR(100) NOT NULL,
  value       JSONB NOT NULL,
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, outlet_id, key)
);

CREATE TABLE audit_logs (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  actor_id    BIGINT REFERENCES users(id) ON DELETE SET NULL,
  actor_type  VARCHAR(20),
  action      VARCHAR(80) NOT NULL,
  entity_type VARCHAR(60) NOT NULL,
  entity_id   BIGINT,
  before_data JSONB,
  after_data  JSONB,
  ip_address  INET,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE device_sync_batches (
  id           BIGSERIAL PRIMARY KEY,
  merchant_id  BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  device_id    VARCHAR(128) NOT NULL,
  terminal_id  BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  batch_ref    VARCHAR(128) NOT NULL,
  item_count   INTEGER NOT NULL DEFAULT 0,
  status       VARCHAR(20) NOT NULL DEFAULT 'received'
               CHECK (status IN ('received','applied','partial','rejected')),
  detail       JSONB,
  received_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  applied_at   TIMESTAMPTZ,
  UNIQUE (merchant_id, batch_ref)
);

CREATE INDEX ix_audit_entity ON audit_logs (merchant_id, entity_type, entity_id, created_at DESC);

CREATE INDEX ix_audit_actor  ON audit_logs (merchant_id, actor_id, created_at DESC);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "device_sync_batches",
                "audit_logs",
                "settings" CASCADE');
    }
};
