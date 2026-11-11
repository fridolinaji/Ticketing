<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M4 — Kartu & Saldo ⭐ (inti)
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
CREATE TABLE cards (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_uid       VARCHAR(64)  NOT NULL,          -- ⭐ kunci join web↔card (card_uid)
  card_number    VARCHAR(64),
  reg_db         VARCHAR(64),                    -- ⭐ reg_db (registrasi di DB)
  bank_type      INTEGER,
  card_type      INTEGER,
  member_id      BIGINT,                         -- FK lazy (M7)
  deposit_amount BIGINT NOT NULL DEFAULT 0,      -- ⭐ deposit sewa (deposit_amount)
  card_expirity  VARCHAR(30),                    -- ⭐ format existing (String, belum 'YYYY-MM-DD')
  ticket_expirity VARCHAR(30),
  is_block       BOOLEAN NOT NULL DEFAULT FALSE, -- ⭐ isBlock
  status         VARCHAR(20) NOT NULL DEFAULT 'active'
                 CHECK (status IN ('active','suspended','expired','lost','void')),
  -- ⭐ KARTU = SUMBER KEBENARAN SALDO. Kolom di bawah hanya CACHE.
  balance_cached BIGINT NOT NULL DEFAULT 0,
  last_sync_at   TIMESTAMPTZ,
  registered_at  TIMESTAMPTZ,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, card_uid),
  UNIQUE (merchant_id, card_number)
);

CREATE TABLE card_balances (
  card_id      BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  prev_balance BIGINT NOT NULL DEFAULT 0,
  last_balance BIGINT NOT NULL DEFAULT 0,
  diff         BIGINT NOT NULL DEFAULT 0,        -- = last - prev (saldo terpakai)
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (card_id)
);

CREATE TABLE card_sessions (
  id               BIGSERIAL PRIMARY KEY,
  merchant_id      BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id          BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  terminal_id      BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  gate_id          BIGINT REFERENCES terminals(id) ON DELETE SET NULL, -- ⭐ gate_id
  session_id       VARCHAR(64) NOT NULL,          -- ⭐ session_id
  reader_date      VARCHAR(30),                   -- ⭐ reader_date (string, format device)
  request_timestamp TIMESTAMPTZ,                  -- ⭐ request_timestamp
  initial_balance  BIGINT NOT NULL DEFAULT 0,     -- ⭐ initial_balance
  last_balance     BIGINT NOT NULL DEFAULT 0,     -- ⭐ last_balance
  diff             BIGINT NOT NULL DEFAULT 0,     -- ⭐ diff = last - initial
  acak             BIGINT,                        -- ⭐ nonce anti-replay (long)
  synced_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, session_id)
);

CREATE TABLE card_transactions (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id        BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  terminal_id    BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  transaction_type VARCHAR(20) NOT NULL
                 CHECK (transaction_type IN ('topup','deduct','redeem','refund','void','exit_reset','adjustment')),
  kode_gate      INTEGER,                         -- ⭐ kode_gate (int)
  amount         BIGINT NOT NULL,                 -- nilai transaksi
  prev_balance   BIGINT NOT NULL,                 -- ⭐ prev_balance
  last_balance   BIGINT NOT NULL,                 -- ⭐ last_balance
  diff           BIGINT NOT NULL,                 -- ⭐ diff
  reff_no        VARCHAR(64),                     -- ⭐ reff_no
  acak           BIGINT,
  idempotency_key VARCHAR(128),                   -- ⭐ K8 (sync offline)
  device_id      VARCHAR(128),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, idempotency_key)
);

CREATE TABLE card_blocks (
  id         BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id    BIGINT REFERENCES cards(id) ON DELETE CASCADE,
  card_uid   VARCHAR(64) NOT NULL,
  reason     VARCHAR(150),
  blocked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  unblocked_at TIMESTAMPTZ
);

CREATE TABLE card_histories (
  id           BIGSERIAL PRIMARY KEY,
  merchant_id  BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id      BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
  trx_desc     VARCHAR(255),                     -- ⭐ trx_desc
  amount       BIGINT NOT NULL DEFAULT 0,
  prev_balance BIGINT NOT NULL DEFAULT 0,
  last_balance BIGINT NOT NULL DEFAULT 0,
  terminal_id  BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_card_tx_card_time  ON card_transactions (card_id, created_at DESC);

CREATE INDEX ix_card_tx_type_time  ON card_transactions (merchant_id, transaction_type, created_at DESC);

CREATE INDEX ix_card_tx_outlet_time ON card_transactions (outlet_id, created_at DESC);

CREATE INDEX ix_card_hist_card ON card_histories (card_id, created_at DESC);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "card_histories",
                "card_blocks",
                "card_transactions",
                "card_sessions",
                "card_balances",
                "cards" CASCADE');
    }
};
