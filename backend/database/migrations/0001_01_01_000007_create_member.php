<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M7 — Member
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
CREATE TABLE members (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  member_code VARCHAR(50) NOT NULL,
  name        VARCHAR(150) NOT NULL,
  phone       VARCHAR(30), email VARCHAR(150),
  address     TEXT,
  balance     BIGINT NOT NULL DEFAULT 0,
  active      BOOLEAN NOT NULL DEFAULT TRUE,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, member_code)
);

CREATE TABLE memberships (
  id          BIGSERIAL PRIMARY KEY,
  member_id   BIGINT NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  product_id  BIGINT REFERENCES products(id) ON DELETE SET NULL,
  tier        VARCHAR(50),
  valid_from  DATE, valid_to DATE,
  active      BOOLEAN NOT NULL DEFAULT TRUE,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE member_benefits (
  id          BIGSERIAL PRIMARY KEY,
  membership_id BIGINT NOT NULL REFERENCES memberships(id) ON DELETE CASCADE,
  benefit_code VARCHAR(50) NOT NULL,
  benefit_name VARCHAR(150) NOT NULL,
  value       BIGINT,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "member_benefits",
                "memberships",
                "members" CASCADE');
    }
};
