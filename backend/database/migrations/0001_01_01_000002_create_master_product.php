<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M2 — Master Produk & Wahana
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
CREATE TABLE product_categories (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  code        VARCHAR(50) NOT NULL,
  name        VARCHAR(150) NOT NULL,
  sort_order  INTEGER NOT NULL DEFAULT 0,
  UNIQUE (merchant_id, code)
);

CREATE TABLE products (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  category_id    BIGINT REFERENCES product_categories(id),
  code           VARCHAR(50) NOT NULL,
  name           VARCHAR(150) NOT NULL,
  product_type   VARCHAR(30) NOT NULL
                 CHECK (product_type IN ('wahana','bundle','wahana_tambahan','event','deposit','ticket','voucher')),
  price          BIGINT NOT NULL DEFAULT 0,       -- harga default (rupiah)
  rental_deposit BIGINT NOT NULL DEFAULT 0,       -- ⭐ sewa — TERPISAH dari sales (§6.1)
  duration_minutes INTEGER,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, code)
);

CREATE TABLE product_sectors (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  product_id     BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
  kode_gate      INTEGER NOT NULL,                -- ⭐ INT (verifikasi bytecode), bukan String
  quota_number   INTEGER NOT NULL DEFAULT 0,      -- kuota master per wahana
  sector_name    VARCHAR(100),
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, kode_gate),
  UNIQUE (product_id, kode_gate)
);

CREATE TABLE product_prices (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  product_id     BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
  price_type     VARCHAR(20) NOT NULL
                 CHECK (price_type IN ('default','weekday','weekend','high_season','special')),
  price          BIGINT NOT NULL,
  effective_from DATE,
  effective_to   DATE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (product_id, price_type, effective_from)
);

CREATE TABLE product_vouchers (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  product_id     BIGINT REFERENCES products(id) ON DELETE SET NULL,
  code           VARCHAR(50) NOT NULL,
  name           VARCHAR(150),
  nominal        BIGINT NOT NULL DEFAULT 0,
  valid_from     DATE, valid_to DATE,
  quota_left     INTEGER,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, code)
);

CREATE TABLE product_stock_configs (
  id           BIGSERIAL PRIMARY KEY,
  merchant_id  BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  product_id   BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
  config_date  DATE NOT NULL,
  stock_quota  INTEGER NOT NULL DEFAULT 0,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (product_id, config_date)
);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "product_stock_configs",
                "product_vouchers",
                "product_prices",
                "product_sectors",
                "products",
                "product_categories" CASCADE');
    }
};
