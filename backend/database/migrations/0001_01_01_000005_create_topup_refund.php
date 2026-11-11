<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M5 — Top-up 2 Fase & Refund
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
CREATE TABLE topup_intents (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id        BIGINT REFERENCES cards(id) ON DELETE SET NULL,
  card_number    VARCHAR(64),
  approval_code  VARCHAR(64) NOT NULL UNIQUE,     -- ⭐ otorisasi server (fase 2 WAJIB punya ini)
  amount         BIGINT NOT NULL,
  prev_balance   BIGINT NOT NULL DEFAULT 0,
  terminal_id    BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  status         VARCHAR(20) NOT NULL DEFAULT 'pending'
                 CHECK (status IN ('pending','approved','confirmed','expired','cancelled')),
  expires_at     TIMESTAMPTZ NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE topup_transactions (
  id              BIGSERIAL PRIMARY KEY,
  merchant_id     BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  topup_intent_id BIGINT REFERENCES topup_intents(id) ON DELETE SET NULL,
  card_id         BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  approval_code   VARCHAR(64) NOT NULL,
  amount          BIGINT NOT NULL,
  deduct_amount   BIGINT NOT NULL,                -- ⭐ deductAmount (String di wire)
  prev_balance    BIGINT NOT NULL DEFAULT 0,
  last_balance    BIGINT NOT NULL DEFAULT 0,
  reff_no         VARCHAR(64),
  terminal_id     BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  outlet_id       BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  payment_method  VARCHAR(30),                   -- cash | qris | transfer | edc
  payment_ref     VARCHAR(128),
  idempotency_key VARCHAR(128),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, idempotency_key)
);

CREATE TABLE topup_amount_items (
  id                   BIGSERIAL PRIMARY KEY,
  topup_transaction_id BIGINT NOT NULL REFERENCES topup_transactions(id) ON DELETE CASCADE,
  product_sector_id    BIGINT REFERENCES product_sectors(id) ON DELETE SET NULL,
  kode_gate            INTEGER NOT NULL,          -- ⭐ int
  amount               BIGINT NOT NULL,
  quota_after          INTEGER                    -- snapshot kuota master saat top-up
);

CREATE TABLE refund_transactions (
  id              BIGSERIAL PRIMARY KEY,
  merchant_id     BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id         BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  reff_no         VARCHAR(64) NOT NULL,          -- ⭐ reffNo
  refund_type     VARCHAR(20) NOT NULL
                  CHECK (refund_type IN ('topup','rental_deposit','ride_balance')),
  amount          BIGINT NOT NULL,
  prev_balance    BIGINT NOT NULL DEFAULT 0,
  last_balance    BIGINT NOT NULL DEFAULT 0,
  reason          VARCHAR(255),
  terminal_id     BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  idempotency_key VARCHAR(128),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, idempotency_key)
);

CREATE TABLE void_transactions (
  id              BIGSERIAL PRIMARY KEY,
  merchant_id     BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id         BIGINT REFERENCES cards(id) ON DELETE SET NULL,
  ref_type        VARCHAR(20) NOT NULL,           -- transaction | topup | refund | sale
  ref_id          BIGINT NOT NULL,
  amount          BIGINT NOT NULL DEFAULT 0,
  reason          VARCHAR(255),
  created_by      BIGINT REFERENCES users(id) ON DELETE SET NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_topup_intent_card ON topup_intents (card_id, created_at DESC);

CREATE INDEX ix_topup_items_tx ON topup_amount_items (topup_transaction_id);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "void_transactions",
                "refund_transactions",
                "topup_amount_items",
                "topup_transactions",
                "topup_intents" CASCADE');
    }
};
