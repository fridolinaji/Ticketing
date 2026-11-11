<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * M1 — Tenancy & Identitas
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
CREATE TABLE merchants (
  id              BIGSERIAL PRIMARY KEY,
  code            VARCHAR(50)  NOT NULL UNIQUE,
  name            VARCHAR(150) NOT NULL,
  legal_name      VARCHAR(255),
  tax_number      VARCHAR(50),
  address         TEXT,
  phone           VARCHAR(30),
  email           VARCHAR(150),
  logo_url        TEXT,
  invoice_logo_url TEXT,
  active          BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ
);

CREATE TABLE outlet_types (
  id        BIGSERIAL PRIMARY KEY,
  code      VARCHAR(50) NOT NULL UNIQUE,
  name      VARCHAR(100) NOT NULL,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE
);

CREATE TABLE outlets (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_type_id BIGINT REFERENCES outlet_types(id),
  code           VARCHAR(50) NOT NULL,
  name           VARCHAR(150) NOT NULL,
  address        TEXT,
  phone          VARCHAR(30),
  operational_time TIME,
  terminal_idle_setting INTEGER,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, code)
);

CREATE TABLE roles (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  code        VARCHAR(50) NOT NULL,              -- 'superadmin' | 'admin' | 'operator' | 'finance' | 'outlet'
  name        VARCHAR(100) NOT NULL,
  landing_route VARCHAR(100),                    -- ⭐ role -> landing page (Operator->/operator-home)
  is_system   BOOLEAN NOT NULL DEFAULT FALSE,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (merchant_id, code)
);

CREATE TABLE permissions (
  id          BIGSERIAL PRIMARY KEY,
  merchant_id BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  code        VARCHAR(100) NOT NULL,              -- mis. 'floating-money-report' (dari 43 route gated)
  name        VARCHAR(150) NOT NULL,
  module      VARCHAR(50),                       -- Laporan & Audit | Produk | dsb
  UNIQUE (merchant_id, code)
);

CREATE TABLE role_permissions (
  role_id       BIGINT NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
  permission_id BIGINT NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
  PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE users (
  id             BIGSERIAL PRIMARY KEY,
  merchant_id    BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
  outlet_id      BIGINT REFERENCES outlets(id) ON DELETE SET NULL,
  user_type      VARCHAR(20) NOT NULL
                 CHECK (user_type IN ('admin','merchant_user','pos_user','outlet_user')),
  username       VARCHAR(150) NOT NULL,
  email          VARCHAR(150),
  password_hash  VARCHAR(255) NOT NULL,          -- bcrypt/argon, JANGAN MD5/SHA1
  full_name      VARCHAR(150),
  address        TEXT,
  phone          VARCHAR(30),
  role_id        BIGINT REFERENCES roles(id) ON DELETE SET NULL,
  role_name      VARCHAR(30),                    -- ⭐ kontrak wire: Operator | Finance | Outlet | SuperAdmin
  is_active      BOOLEAN NOT NULL DEFAULT TRUE,
  last_login_at  TIMESTAMPTZ,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at     TIMESTAMPTZ,
  UNIQUE (merchant_id, username)
);

CREATE TABLE user_outlets (
  user_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  outlet_id BIGINT NOT NULL REFERENCES outlets(id) ON DELETE CASCADE,
  PRIMARY KEY (user_id, outlet_id)
);

CREATE TABLE user_sessions (
  id            BIGSERIAL PRIMARY KEY,
  user_id       BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  refresh_token_hash VARCHAR(255) NOT NULL UNIQUE,
  imei          VARCHAR(64),
  device_id     VARCHAR(128),
  expires_at    TIMESTAMPTZ NOT NULL,
  revoked_at    TIMESTAMPTZ,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
SQL);
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "user_sessions",
                "user_outlets",
                "users",
                "role_permissions",
                "permissions",
                "roles",
                "outlets",
                "outlet_types",
                "merchants" CASCADE');
    }
};
