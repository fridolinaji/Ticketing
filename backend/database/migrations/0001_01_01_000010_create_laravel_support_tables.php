<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * Tabel pendukung Laravel (bukan bagian dari skema bisnis yang di-ACC).
 * Dijalankan SESUDAH seluruh migration modul (butuh FK ke `users`).
 * - password_reset_tokens : fitur reset password Laravel
 * - sessions             : driver session database
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::unprepared(<<<'SQL'
CREATE TABLE password_reset_tokens (
  email      VARCHAR(255) NOT NULL,
  token      VARCHAR(255) NOT NULL,
  created_at TIMESTAMPTZ NULL,
  PRIMARY KEY (email)
)
SQL);

        DB::unprepared(<<<'SQL'
CREATE TABLE sessions (
  id            VARCHAR(255) NOT NULL PRIMARY KEY,
  user_id       BIGINT NULL REFERENCES users(id) ON DELETE CASCADE,
  ip_address    VARCHAR(45) NULL,
  user_agent    TEXT NULL,
  payload       TEXT NOT NULL,
  last_activity INTEGER NOT NULL
)
SQL);

        DB::unprepared('CREATE INDEX sessions_last_activity_index ON sessions (last_activity)');
        DB::unprepared('CREATE INDEX sessions_user_id_index ON sessions (user_id)');
    }

    public function down(): void
    {
        DB::statement('DROP TABLE IF EXISTS "sessions" CASCADE');
        DB::statement('DROP TABLE IF EXISTS "password_reset_tokens" CASCADE');
    }
};
