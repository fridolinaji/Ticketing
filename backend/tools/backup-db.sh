#!/usr/bin/env bash
#
# ⭐ P0-3 — Backup database ticketing (PostgreSQL).
#
# Yang dijamin script ini:
#  1. Dump **compressed custom format** (pg_dump -Fc) ⇒ bisa dipulihkan
#     per objek & diperkecil.
#  2. ⭐ **Verifikasi**: file wajib ada, tidak nol byte, dan **dapat dibaca**
#     oleh `pg_restore --list` (bukan cuma "file-nya ada").
#  3. Retensi: harian 14 hari + mingguan 8 minggu (file lama dihapus).
#  4. Tidak pernah menulis ke /tmp (tmpfs WSL = RAM, cepat penuh).
#  5. Tidak mencetak password.
#
# Pakai:
#   backend/tools/backup-db.sh              # backup sekali
#   BACKUP_DIR=/mnt/d/backup bash backend/tools/backup-db.sh
#
# Jadwal (cron harian 02:15):
#   15 2 * * * /home/hype_amd/workspace/ticketing-wahana/backend/tools/backup-db.sh >> /home/hype_amd/logs/ticketing-backup.log 2>&1
#
set -euo pipefail

# ── Konfigurasi ────────────────────────────────────────────────────────
BACKEND_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$BACKEND_DIR/.env"

BACKUP_DIR="${BACKUP_DIR:-/home/hype_amd/backups/ticketing}"
KEEP_DAILY="${KEEP_DAILY:-14}"
KEEP_WEEKLY="${KEEP_WEEKLY:-8}"

# ── Ambil kredensial dari .env (tanpa mencetak) ────────────────────────
if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERROR: .env tidak ditemukan di $ENV_FILE" >&2
  exit 1
fi

db_value() {
  local key="$1"
  local val
  val="$(grep -E "^${key}=" "$ENV_FILE" | head -1 | cut -d= -f2- | tr -d '"' | tr -d "'")"
  printf '%s' "$val"
}

DB_HOST="$(db_value DB_HOST)"; DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="$(db_value DB_PORT)"; DB_PORT="${DB_PORT:-5432}"
DB_NAME="$(db_value DB_DATABASE)"; DB_NAME="${DB_NAME:-ticketing}"
DB_USER="$(db_value DB_USERNAME)"; DB_USER="${DB_USER:-postgres}"
DB_PASS="$(db_value DB_PASSWORD)"

export PGPASSWORD="$DB_PASS"

mkdir -p "$BACKUP_DIR"

STAMP="$(date +%Y%m%d-%H%M%S)"
DAY_OF_WEEK="$(date +%u)"
TARGET="$BACKUP_DIR/ticketing-${STAMP}.dump"

echo "[$(date '+%F %T')] Backup DB $DB_NAME@$DB_HOST:$DB_PORT → $TARGET"

# ── Dump ───────────────────────────────────────────────────────────────
if ! pg_dump -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$DB_NAME" \
      --format=custom --compress=6 --no-owner --no-privileges \
      --file="$TARGET"; then
  echo "ERROR: pg_dump gagal" >&2
  rm -f "$TARGET"
  exit 1
fi

# ── ⭐ Verifikasi: ada, tidak nol, dan DAPAT DIBACA ────────────────────
if [[ ! -f "$TARGET" ]]; then
  echo "ERROR: file backup tidak terbentuk: $TARGET" >&2
  exit 1
fi

SIZE_BYTES="$(stat -c %s "$TARGET")"

if [[ "$SIZE_BYTES" -lt 1024 ]]; then
  echo "ERROR: file backup terlalu kecil (${SIZE_BYTES} byte) — dump dianggap gagal" >&2
  exit 1
fi

if ! pg_restore --list "$TARGET" >/dev/null 2>&1; then
  echo "ERROR: file backup TIDAK bisa dibaca pg_restore → file korup" >&2
  exit 1
fi

ENTRIES="$(pg_restore --list "$TARGET" 2>/dev/null | wc -l)"

echo "[$(date '+%F %T')] OK — $((SIZE_BYTES / 1024)) KB, $ENTRIES entri terverifikasi"

# ── Retensi ────────────────────────────────────────────────────────────
DELETED="$(find "$BACKUP_DIR" -maxdepth 1 -name 'ticketing-*.dump' -type f -mtime "+${KEEP_DAILY}" -print -delete | wc -l)"

if [[ "$DELETED" -gt 0 ]]; then
  echo "[$(date '+%F %T')] Retensi: $DELETED file lama (> ${KEEP_DAILY} hari) dihapus"
fi

# Backup mingguan: simpan 1 file per hari Senin (kode 1 = Monday)
if [[ "$DAY_OF_WEEK" == "1" ]]; then
  WEEKLY="$BACKUP_DIR/weekly/ticketing-weekly-$(date +%Y%m%d).dump"
  mkdir -p "$BACKUP_DIR/weekly"
  cp "$TARGET" "$WEEKLY"
  echo "[$(date '+%F %T')] Backup mingguan: $WEEKLY"
fi

find "$BACKUP_DIR/weekly" -maxdepth 1 -name 'ticketing-weekly-*.dump' -type f -mtime "+$((KEEP_WEEKLY * 7))" -delete 2>/dev/null || true

echo "[$(date '+%F %T')] Selesai."
