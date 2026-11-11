<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M8 — Lisensi (BARU, ours)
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
CREATE TABLE licenses (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  period         VARCHAR(20) NOT NULL,           -- 'monthly' | 'perpetual'
  starts_at      TIMESTAMPTZ NOT NULL,
  not_after      TIMESTAMPTZ,                    -- NULL = PERPETUAL
  status         VARCHAR(20) NOT NULL DEFAULT 'active'
                 CHECK (status IN ('active','warning','locked','perpetual','expired')),
  token          TEXT NOT NULL,                  -- JWT/Ed25519 signed
  token_expires_at TIMESTAMPTZ,
  issued_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  revoked_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, period)
);

CREATE TABLE license_activations (
  id          BIGSERIAL PRIMARY KEY,
  license_id  BIGINT NOT NULL REFERENCES licenses(id) ON DELETE CASCADE,
  terminal_id BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  device_id   VARCHAR(128),
  imei        VARCHAR(64),
  hw_fingerprint VARCHAR(255),                   -- ringkasan hw (bukan serial mentah)
  activated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_seen_at TIMESTAMPTZ,
  revoked_at  TIMESTAMPTZ,
  UNIQUE (license_id, device_id)
);

CREATE TABLE license_events (
  id          BIGSERIAL PRIMARY KEY,
  license_id  BIGINT REFERENCES licenses(id) ON DELETE CASCADE,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  event_type  VARCHAR(30) NOT NULL,              -- activate | heartbeat | warn | lock | unlock | revoke
  source      VARCHAR(30),                       -- server | device | agent
  detail      JSONB,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_license_not_after ON licenses (not_after);

CREATE INDEX ix_license_events_merchant ON license_events (merchant_id, created_at DESC);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "license_events",
                "license_activations",
                "licenses" CASCADE');
    }
};
