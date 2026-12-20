#!/usr/bin/env bash
# =============================================================================
# 02-setup-database.sh — Buat database + user PostgreSQL, lalu migrate
# =============================================================================
# Jalankan sebagai user postgres (atau root yang punya akses):
#   sudo -u postgres bash scripts/02-setup-database.sh
#
# ⭐ IDEMPOTENT — aman dijalankan ulang. Data yang sudah ada TIDAK dihapus.
# ⭐ Skrip ini HANYA membuat DB/user yang belum ada + menjalankan migration.
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

# ── Config (bisa di-override via environment) ───────────────────────────────
DEPLOY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_PATH="${APP_PATH:-/var/www/ticketing-wahana}"
DB_NAME="${DB_NAME:-ticketing}"
DB_USER="${DB_USER:-ticketing}"
DB_PASS="${DB_PASS:-}"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-5432}"

echo "════════════════════════════════════════════════════════════"
echo "  Setup Database — $DB_NAME"
echo "════════════════════════════════════════════════════════════"

# ── 1. Cek PostgreSQL hidup ─────────────────────────────────────────────────
head_ "1. Cek PostgreSQL"
if ! pg_isready -q 2>/dev/null; then
  die "PostgreSQL tidak berjalan. Jalankan: systemctl start postgresql"
fi
ok "PostgreSQL berjalan"

# ── 2. Generate password kalau belum diisi ──────────────────────────────────
if [ -z "$DB_PASS" ]; then
  # 32 char alnum — cukup kuat, tanpa karakter yang perlu di-escape di .env/URL
  DB_PASS=$(tr -dc 'A-Za-z0-9' </dev/urandom | head -c 32)
  GEN_PASS=1
  info "Password DB dibuat otomatis"
else
  GEN_PASS=0
fi

# ── 3. Buat role + database (kalau belum ada) ──────────────────────────────
head_ "2. Role & Database"
ROLE_EXISTS=$(sudo -u postgres psql -tAc "SELECT 1 FROM pg_roles WHERE rolname='$DB_USER'" 2>/dev/null || echo "")
if [ "$ROLE_EXISTS" = "1" ]; then
  ok "Role '$DB_USER' sudah ada"
  if [ "$GEN_PASS" = "1" ]; then
    info "Update password role '$DB_USER' dengan password baru"
    sudo -u postgres psql -c "ALTER ROLE \"$DB_USER\" WITH LOGIN PASSWORD '$DB_PASS';" >/dev/null
  fi
else
  info "Membuat role '$DB_USER'"
  sudo -u postgres psql -c "CREATE ROLE \"$DB_USER\" WITH LOGIN PASSWORD '$DB_PASS';" >/dev/null
  ok "Role '$DB_USER' dibuat"
fi

DB_EXISTS=$(sudo -u postgres psql -tAc "SELECT 1 FROM pg_database WHERE datname='$DB_NAME'" 2>/dev/null || echo "")
if [ "$DB_EXISTS" = "1" ]; then
  ok "Database '$DB_NAME' sudah ada (data tidak dihapus)"
else
  info "Membuat database '$DB_NAME'"
  sudo -u postgres psql -c "CREATE DATABASE \"$DB_NAME\" OWNER \"$DB_USER\" ENCODING 'UTF8';" >/dev/null
  ok "Database '$DB_NAME' dibuat"
fi

# Grant
sudo -u postgres psql -c "GRANT ALL PRIVILEGES ON DATABASE \"$DB_NAME\" TO \"$DB_USER\";" >/dev/null
sudo -u postgres psql -d "$DB_NAME" -c "GRANT ALL ON SCHEMA public TO \"$DB_USER\";" >/dev/null
sudo -u postgres psql -d "$DB_NAME" -c "ALTER SCHEMA public OWNER TO \"$DB_USER\";" >/dev/null
ok "Grant hak akses untuk '$DB_USER'"

# ── 4. Test koneksi sebagai user aplikasi ──────────────────────────────────
head_ "3. Test Koneksi"
if PGPASSWORD="$DB_PASS" psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$DB_NAME" -c "SELECT 1;" >/dev/null 2>&1; then
  ok "Koneksi sebagai '$DB_USER' berhasil"
else
  die "Koneksi GAGAL — cek pg_hba.conf (user '$DB_USER' harus boleh md5/scram dari $DB_HOST)"
fi

# ── 5. Jalankan migration ───────────────────────────────────────────────────
head_ "4. Migration"
if [ -d "$APP_PATH/backend" ] && [ -f "$APP_PATH/backend/artisan" ]; then
  info "Menjalankan migration dari $APP_PATH/backend"
  cd "$APP_PATH/backend"

  # Pastikan .env ada & DB_CONNECTION benar
  if [ ! -f .env ]; then
    warn ".env belum ada — buat dulu via scripts/03-setup-app.sh (script ini jalan lagi setelahnya)"
  else
    php artisan migrate --force 2>&1 | tail -20 | sed 's/^/    /'
    echo
    php artisan migrate:status 2>&1 | tail -5 | sed 's/^/    /'
    ok "Migration selesai"
  fi
else
  warn "Source app belum ada di $APP_PATH/backend — lewati migration."
  warn "Jalankan scripts/03-setup-app.sh dulu, lalu ULANGI script ini untuk migration."
fi

# ── 6. Tulis kredensial untuk dipakai script berikutnya ─────────────────────
head_ "5. Simpan Kredensial"
CRED_FILE="$DEPLOY_ROOT/.deploy-credentials.env"
cat > "$CRED_FILE" <<EOF
# ⚠️ FILE INI BERISI PASSWORD — jangan di-commit, jangan dikirim ke klien
# dalam bentuk apa pun. Dipakai hanya di server lokal.
DB_NAME=$DB_NAME
DB_USER=$DB_USER
DB_PASS=$DB_PASS
DB_HOST=$DB_HOST
DB_PORT=$DB_PORT
EOF
chmod 600 "$CRED_FILE"
ok "Kredensial disimpan di $CRED_FILE (mode 600)"

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Setup database selesai${RST}"
echo "  DB   : $DB_NAME (host $DB_HOST:$DB_PORT, user $DB_USER)"
echo "  Pass : tersimpan di $CRED_FILE"
echo "  Lanjut: scripts/03-setup-app.sh"
echo "════════════════════════════════════════════════════════════"
