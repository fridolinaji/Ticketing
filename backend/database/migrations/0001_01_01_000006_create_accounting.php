<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M6 — Akuntansi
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
CREATE TABLE sales (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  terminal_id    BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  cashier_session_id BIGINT,
  invoice_no     VARCHAR(50) NOT NULL,
  sale_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  -- ⭐ AKUNTANSI DIPISAH (existing §6.1)
  sales_total            BIGINT NOT NULL DEFAULT 0,
  rental_deposit_total   BIGINT NOT NULL DEFAULT 0,
  rental_deposit_refund_total BIGINT NOT NULL DEFAULT 0,
  voucher_amount         BIGINT NOT NULL DEFAULT 0,
  tax_value              BIGINT NOT NULL DEFAULT 0,
  service_charge         BIGINT NOT NULL DEFAULT 0,
  void_total             BIGINT NOT NULL DEFAULT 0,
  grand_total_transaction BIGINT NOT NULL DEFAULT 0,
  grand_total_with_rental BIGINT NOT NULL DEFAULT 0,
  grand_total_pending_fund BIGINT NOT NULL DEFAULT 0,
  grand_total_refund     BIGINT NOT NULL DEFAULT 0,
  payment_method         VARCHAR(30),
  idempotency_key        VARCHAR(128),
  created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, invoice_no),
  UNIQUE (merchant_id, idempotency_key)
);

CREATE TABLE sale_items (
  id            BIGSERIAL PRIMARY KEY,
  sale_id       BIGINT NOT NULL REFERENCES sales(id) ON DELETE CASCADE,
  product_id    BIGINT REFERENCES products(id) ON DELETE SET NULL,
  product_name  VARCHAR(150) NOT NULL,           -- ⭐ snapshot
  product_code  VARCHAR(50),                     -- ⭐ snapshot
  quantity      INTEGER NOT NULL DEFAULT 1,
  unit_price    BIGINT NOT NULL,                 -- ⭐ snapshot
  price_type    VARCHAR(20),                     -- ⭐ snapshot (harga musim apa yang dipakai)
  discount      BIGINT NOT NULL DEFAULT 0,
  voucher_id    BIGINT REFERENCES product_vouchers(id) ON DELETE SET NULL,
  subtotal      BIGINT NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE rental_deposits (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  card_id     BIGINT REFERENCES cards(id) ON DELETE SET NULL,
  sale_id     BIGINT REFERENCES sales(id) ON DELETE CASCADE,
  amount      BIGINT NOT NULL,
  status      VARCHAR(20) NOT NULL DEFAULT 'held'
              CHECK (status IN ('held','refunded','forfeited')),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE rental_deposit_refunds (
  id              BIGSERIAL PRIMARY KEY,
  merchant_id     BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  rental_deposit_id BIGINT REFERENCES rental_deposits(id) ON DELETE SET NULL,
  card_id         BIGINT REFERENCES cards(id) ON DELETE SET NULL,
  amount          BIGINT NOT NULL,
  reason          VARCHAR(255),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE voucher_usages (
  id            BIGSERIAL PRIMARY KEY,
  merchant_id   BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  voucher_id    BIGINT NOT NULL REFERENCES product_vouchers(id) ON DELETE CASCADE,
  sale_id       BIGINT REFERENCES sales(id) ON DELETE CASCADE,
  amount        BIGINT NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE cashier_sessions (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id      BIGINT NOT NULL REFERENCES outlets(id) ON DELETE CASCADE,
  terminal_id    BIGINT REFERENCES terminals(id) ON DELETE SET NULL,
  user_id        BIGINT REFERENCES users(id) ON DELETE SET NULL,
  opened_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  closed_at      TIMESTAMPTZ,
  opening_cash   BIGINT NOT NULL DEFAULT 0,
  closing_cash   BIGINT,
  expected_cash  BIGINT,
  difference     BIGINT,
  status         VARCHAR(20) NOT NULL DEFAULT 'open',
  idempotency_key VARCHAR(128),
  UNIQUE (merchant_id, idempotency_key)
);

CREATE TABLE cash_banks (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id   BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  direction   VARCHAR(10) NOT NULL CHECK (direction IN ('in','out')),
  amount      BIGINT NOT NULL,
  description TEXT,
  created_by  BIGINT REFERENCES users(id) ON DELETE SET NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE revenue_shares (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE CASCADE,
  product_id     BIGINT REFERENCES products(id) ON DELETE SET NULL,
  percentage     NUMERIC(5,2) NOT NULL,           -- ⚠️ hanya percentage (bukan uang)
  amount_earned  BIGINT NOT NULL DEFAULT 0,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_sales_outlet_time ON sales (outlet_id, sale_at DESC);

CREATE INDEX ix_sales_merchant_time ON sales (merchant_id, sale_at DESC);

CREATE INDEX ix_sale_items_sale ON sale_items (sale_id);

CREATE INDEX ix_sale_items_product ON sale_items (product_id);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "revenue_shares",
                "cash_banks",
                "cashier_sessions",
                "voucher_usages",
                "rental_deposit_refunds",
                "rental_deposits",
                "sale_items",
                "sales" CASCADE');
    }
};
