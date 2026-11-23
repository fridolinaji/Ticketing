#!/usr/bin/env bash
#
# ⭐ P0-3 — Restore database dari backup (PIT DRILL).
#
# ⭐ Prinsip: **jangan pernah restore ke DB produksi tanpa verifikasi.**
#   Skrip ini restore ke DB **uji** lebih dulu (wajib), dan hanya ke produksi
#   bila diminta secara eksplisit + diketik konfirmasi.
#
# Pakai:
#   # 1) uji restore (default, aman) — ke DB baru
#   bash backend/tools/restore-db.sh /path/backup/ticketing-20260723-021500.dump
#
#   # 2) restore ke produksi (BERBAHAYA — butuh konfirmasi ketik)
#   bash backend/tools/restore-db.sh /path/backup.dump --prod
#
#   # 3) drill otomatis (restore ke DB uji + cek isi + hapus DB uji)
#   bash backend/tools/restore-db.sh --drill
#
set -euo pipefail

BACKEND_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$BACKEND_DIR/.env"

DUMP_FILE="${1:-}"
TARGET_PROD="${2:-}"
DRILL=false

if [[ "$DUMP_FILE" == "--drill" ]]; then
  DRILL=true
  DUMP_FILE="$(ls -t /home/hype_amd/backups/ticketing/ticketing-*.dump 2>/dev/null | head -1 || true)"
  TARGET_PROD=""
fi

if [[ -z "$DUMP_FILE" || ! -f "$DUMP_FILE" ]]; then
  echo "ERROR: file backup tidak ditemukan: '$DUMP_FILE'" >&2
  echo "Pakai: bash tools/restore-db.sh <file.dump> [--prod]" >&2
  exit 1
fi

db_value() {
  local key="$1"
  grep -E "^${key}=" "$ENV_FILE" | head -1 | cut -d= -f2- | tr -d '"' | tr -d "'"
}

DB_HOST="$(db_value DB_HOST)"; DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="$(db_value DB_PORT)"; DB_PORT="${DB_PORT:-5432}"
DB_NAME="$(db_value DB_DATABASE)"; DB_NAME="${DB_NAME:-ticketing}"
DB_USER="$(db_value DB_USERNAME)"; DB_USER="${DB_USER:-postgres}"
export PGPASSWORD="$(db_value DB_PASSWORD)"

# ── Verifikasi file dump dulu ──────────────────────────────────────────
SIZE_BYTES="$(stat -c %s "$DUMP_FILE")"
ENTRIES="$(pg_restore --list "$DUMP_FILE" 2>/dev/null | wc -l)"

echo "File    : $DUMP_FILE"
echo "Ukuran  : $((SIZE_BYTES / 1024)) KB"
echo "Entri   : $ENTRIES"

if [[ "$ENTRIES" -lt 1 ]]; then
  echo "ERROR: file dump tidak berisi objek apa pun" >&2
  exit 1
fi

# ── Target ─────────────────────────────────────────────────────────────
if [[ "$TARGET_PROD" == "--prod" ]]; then
  echo
  echo "⚠️  AKAN RESTORE KE DATABASE PRODUKSI: $DB_NAME @ $DB_HOST:$DB_PORT"
  echo "⚠️  Data yang ada akan DITIMPA."
  printf "Ketik nama database untuk konfirmasi: "
  read -r CONFIRM

  if [[ "$CONFIRM" != "$DB_NAME" ]]; then
    echo "Konfirmasi tidak cocok — dibatalkan."
    exit 1
  fi

  TARGET_DB="$DB_NAME"
else
  # ⭐ Default: restore ke DB uji terpisah (tidak menyentuh data asli).
  TARGET_DB="ticketing_restore_test"
  echo
  echo "Mode uji → restore ke DB '$TARGET_DB' (data asli TIDAK disentuh)."

  psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d postgres -c "DROP DATABASE IF EXISTS ${TARGET_DB};" >/dev/null 2>&1 || true

  psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d postgres -c "DROP DATABASE IF EXISTS ${TARGET_DB};" >/dev/null 2>&1 || true
  psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d postgres -c "CREATE DATABASE ${TARGET_DB};" >/dev/null
fi

# ── Restore ────────────────────────────────────────────────────────────
echo "Restore ke $TARGET_DB ..."

if ! pg_restore -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$TARGET_DB" \
      --no-owner --no-privileges --exit-on-error "$DUMP_FILE"; then
  echo "ERROR: restore gagal" >&2
  exit 1
fi

# ── Verifikasi hasil: jumlah tabel harus masuk akal ────────────────────
TABLES="$(psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$TARGET_DB" -tAc \
  "SELECT count(*) FROM information_schema.tables WHERE table_schema='public';")"

echo "Restore selesai. Tabel di '$TARGET_DB': $TABLES"

if [[ "$TABLES" -lt 10 ]]; then
  echo "⚠️  Jumlah tabel suspiciously kecil — periksa hasil restore." >&2
  exit 1
fi

echo "✅ Restore terverifikasi."

if [[ "$DRILL" == true ]]; then
  # ⭐ Cek isi (bukan cuma jumlah tabel) lalu bersihkan DB uji.
  ROWS="$(psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$TARGET_DB" -tAc \
    "SELECT coalesce((SELECT count(*) FROM tickets),0) + coalesce((SELECT count(*) FROM sales),0);")"

  echo "Baris (tickets+sales) di DB uji: $ROWS"

  psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d postgres -c "DROP DATABASE IF EXISTS ${TARGET_DB};" >/dev/null 2>&1 || true

  echo "🧹 DB uji dibersihkan."
fi
