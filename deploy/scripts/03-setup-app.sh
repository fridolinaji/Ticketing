#!/usr/bin/env bash
# =============================================================================
# 03-setup-app.sh — Install source Laravel + crypto-service ke server
# =============================================================================
# Jalankan sebagai root (atau user yang owns $APP_PATH):
#   sudo bash scripts/03-setup-app.sh
#
# ⭐ IDEMPOTENT — aman dijalankan ulang.
# ⭐ Aman untuk update: source di-overwrite, .env & storage TIDAK disentuh.
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
warn() { echo "  ${YLW}⚠️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }
head_() { echo; echo "${CYN}=== $1 ===${RST}"; }

DEPLOY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_PATH="${APP_PATH:-/var/www/ticketing-wahana}"
APP_USER="${APP_USER:-www-data}"
PHP_BIN="${PHP_BIN:-$(command -v php || echo /usr/bin/php)}"
COMPOSER_BIN="${COMPOSER_BIN:-$(command -v composer || echo /usr/local/bin/composer)}"

echo "════════════════════════════════════════════════════════════"
echo "  Setup Aplikasi — $APP_PATH"
echo "════════════════════════════════════════════════════════════"

[ -d "$DEPLOY_ROOT/server/backend" ] || die "Source tidak ditemukan: $DEPLOY_ROOT/server/backend"

# ── 1. Copy source ──────────────────────────────────────────────────────────
head_ "1. Salin Source"
mkdir -p "$APP_PATH"
if [ -d "$APP_PATH/backend" ]; then
  BACKUP="$APP_PATH/backend.bak.$(date +%Y%m%d-%H%M%S)"
  warn "Source lama ada → backup dulu ke $(basename "$BACKUP")"
  cp -a "$APP_PATH/backend" "$BACKUP"
  ok "Backup: $BACKUP"
fi
info "Menyalin backend → $APP_PATH/backend"
mkdir -p "$APP_PATH/backend"
# rsync tanpa hapus .env & storage & vendor
if command -v rsync >/dev/null 2>&1; then
  rsync -a --exclude='.env' --exclude='storage/' --exclude='vendor/' \
        "$DEPLOY_ROOT/server/backend/" "$APP_PATH/backend/"
  rsync -a "$DEPLOY_ROOT/server/crypto-service/" "$APP_PATH/crypto-service/"
else
  cp -a "$DEPLOY_ROOT/server/backend/." "$APP_PATH/backend/"
  cp -a "$DEPLOY_ROOT/server/crypto-service/." "$APP_PATH/crypto-service/"
  rm -rf "$APP_PATH/backend/vendor" "$APP_PATH/backend/.env"
fi
ok "Source tersalin"

# ── 2. Permission ───────────────────────────────────────────────────────────
head_ "2. Permission"
chown -R "$APP_USER":"$APP_USER" "$APP_PATH"
# storage harus writable oleh PHP-FPM
mkdir -p "$APP_PATH/backend/storage/framework/{cache/data,sessions,views}" "$APP_PATH/backend/storage/logs" "$APP_PATH/backend/bootstrap/cache"
chmod -R 775 "$APP_PATH/backend/storage" "$APP_PATH/backend/bootstrap/cache"
ok "Permission diset (user: $APP_USER)"

# ── 3. Composer install ─────────────────────────────────────────────────────
head_ "3. Install Dependency (composer)"
cd "$APP_PATH/backend"
if [ ! -d vendor ]; then
  info "Menjalankan composer install --no-dev --optimize-autoloader"
  "$COMPOSER_BIN" install --no-dev --optimize-autoloader --no-interaction 2>&1 | tail -8 | sed 's/^/    /'
  ok "Vendor terinstall"
else
  ok "Vendor sudah ada (lewati)"
fi

# crypto-service
if [ -f "$APP_PATH/crypto-service/composer.json" ]; then
  cd "$APP_PATH/crypto-service"
  if [ ! -d vendor ]; then
    if "$COMPOSER_BIN" install --no-dev --optimize-autoloader --no-interaction 2>&1 | tail -5 | sed 's/^/    /'; then
      ok "Vendor crypto-service terinstall"
    else
      warn "composer install crypto-service gagal — cek composer.json-nya"
    fi
  else
    ok "Vendor crypto-service sudah ada"
  fi
fi

# ── 4. .env ─────────────────────────────────────────────────────────────────
head_ "4. Konfigurasi .env"
cd "$APP_PATH/backend"
if [ ! -f .env ]; then
  cp .env.example .env
  ok ".env dibuat dari .env.example"
else
  ok ".env sudah ada (TIDAK ditimpa — konfigurasi aman)"
fi

# Isi variabel dari env/kredensial
CRED_FILE="$DEPLOY_ROOT/.deploy-credentials.env"
[ -f "$CRED_FILE" ] && . "$CRED_FILE"

set_env() {
  local KEY="$1" VAL="$2"
  if [ -z "$VAL" ]; then return 0; fi
  if grep -qE "^${KEY}=" .env; then
    # pakai delimiter | supaya nilai dengan karakter khusus aman
    sed -i "s|^${KEY}=.*|${KEY}=${VAL}|" .env
  else
    printf '\n%s=%s\n' "$KEY" "$VAL" >> .env
  fi
  info "$KEY diset"
}

set_env DB_CONNECTION pgsql
set_env DB_HOST "${DB_HOST:-127.0.0.1}"
set_env DB_PORT "${DB_PORT:-5432}"
set_env DB_DATABASE "${DB_NAME:-ticketing}"
set_env DB_USERNAME "${DB_USER:-ticketing}"
set_env DB_PASSWORD "${DB_PASS:-}"

# APP_URL & APP_KEY
SERVER_HOST="${SERVER_HOST:-$(hostname -I 2>/dev/null | awk '{print $1}')}"
if [ -n "${APP_URL:-}" ]; then
  set_env APP_URL "$APP_URL"
else
  set_env APP_URL "https://${SERVER_HOST}"
  info "APP_URL=https://${SERVER_HOST} (ubah manual bila ada domain internal)"
fi

if grep -qE '^APP_KEY=.+' .env; then
  ok "APP_KEY sudah ada (tidak di-regenerate)"
else
  "$PHP_BIN" artisan key:generate --force 2>&1 | sed 's/^/    /'
  ok "APP_KEY di-generate"
fi

# Production guard requirement — dicek di ProductionGuard
set_env APP_ENV production
set_env APP_DEBUG false
set_env SESSION_SECURE_COOKIE true
set_env SESSION_HTTP_ONLY true
set_env GATE_REQUIRE_DEVICE_TOKEN true
set_env APP_TIMEZONE Asia/Jakarta

# Token — WAJIB ada untuk production
if [ -n "${INTERNAL_SERVICE_TOKEN:-}" ]; then
  set_env INTERNAL_SERVICE_TOKEN "$INTERNAL_SERVICE_TOKEN"
else
  warn "INTERNAL_SERVICE_TOKEN belum diisi"
  warn "  ⚠️ ProductionGuard akan MENGAKHIRKAN app kalau kosong."
  warn "  Generate: openssl rand -hex 32"
fi
if [ -n "${BRIDGE_TOKEN:-}" ]; then
  set_env BRIDGE_TOKEN "$BRIDGE_TOKEN"
else
  warn "BRIDGE_TOKEN belum diisi (kalau bridge dipakai)"
fi

# TLS
set_env TLS_ENABLED "${TLS_ENABLED:-true}"
set_env TLS_FORCE_HTTPS "${TLS_FORCE_HTTPS:-true}"
set_env TRUSTED_PROXIES "127.0.0.1,::1"

# ⭐⭐⭐ F8.3 — LISENSI (proteksi pembayaran).
# Trusted key file = public key penerbit, milik root, di luar web root.
# ⚠️ TIDAK boleh berisi private key — public key boleh di-share.
TRUSTED_DEST="${LICENSE_TRUSTED_KEYS_PATH:-/etc/ticketing/license/trusted-keys.json}"
TRUSTED_SRC="$DEPLOY_ROOT/tls/license/trusted-keys.json"

if [ -f "$TRUSTED_SRC" ]; then
  mkdir -p "$(dirname "$TRUSTED_DEST")"
  chmod 755 "$(dirname "$TRUSTED_DEST")"
  cp "$TRUSTED_SRC" "$TRUSTED_DEST"
  chmod 644 "$TRUSTED_DEST"
  ok "Trusted key file dipasang: $TRUSTED_DEST"
  if grep -q "BEGIN PRIVATE KEY\|BEGIN RSA PRIVATE" "$TRUSTED_DEST"; then
    die "⛔ Trusted key file berisi PRIVATE KEY — paket deploy salah. Hentikan."
  fi
  set_env LICENSE_TRUSTED_KEYS_PATH "$TRUSTED_DEST"
  set_env LICENSE_ISSUER_KEY_ID "${LICENSE_ISSUER_KEY_ID:-k202601}"
  # ⭐ Private key penerbit TIDAK boleh ada di server klien.
  set_env LICENSE_ISSUER_PRIVATE_KEY_PATH ""
else
  warn "tls/license/trusted-keys.json tidak ada di paket — kode aktivasi tidak bisa diverifikasi."
  warn "  Pasang manual + set LICENSE_TRUSTED_KEYS_PATH di .env"
fi

# ⭐ Lisensi di production WAJIB punya grant bertanda tangan.
# (di production nilainya dipaksa true oleh config/license.php)
set_env LICENSE_REQUIRE_SIGNED_GRANT true
set_env LICENSE_CLOUD_API_URL "${LICENSE_CLOUD_API_URL:-}"
set_env LICENSE_CLOUD_API_KEY "${LICENSE_CLOUD_API_KEY:-}"

# ── 5. Storage link ─────────────────────────────────────────────────────────
head_ "5. Storage & Cache"
"$PHP_BIN" artisan storage:link 2>&1 | sed 's/^/    /' || warn "storage:link gagal (kalau symlink sudah ada, ini aman)"
ok "Storage link"

# ── 6. Migrate ──────────────────────────────────────────────────────────────
head_ "6. Migration"
"$PHP_BIN" artisan migrate --force 2>&1 | tail -25 | sed 's/^/    /'
ok "Migration dijalankan"

# Seed data referensi (idempotent — cek dulu apakah sudah ada data)
echo
info "Menjalankan reference seeder (idempotent)"
"$PHP_BIN" artisan db:seed --class=ReferenceDataSeeder --force 2>&1 | tail -8 | sed 's/^/    /' || warn "ReferenceDataSeeder gagal (boleh dilanjutkan, cek manual)"

# ── 7. Optimize ─────────────────────────────────────────────────────────────
head_ "7. Optimize Cache"
"$PHP_BIN" artisan config:cache 2>&1 | sed 's/^/    /'
"$PHP_BIN" artisan route:cache 2>&1 | sed 's/^/    /' || warn "route:cache gagal (kalau ada closure di route)"
"$PHP_BIN" artisan view:cache 2>&1 | sed 's/^/    /'
ok "Cache di-optimize"

# ⚠️ PENTING: setelah config:cache, perubahan .env TIDAK terbaca tanpa
#    php artisan config:clear / config:cache ulang.
cat <<'EOF'

  ⚠️ CATATAN: config sudah di-cache. Kalau nanti ubah .env di server:
     cd <APP_PATH>/backend && php artisan optimize:clear && php artisan config:cache
EOF

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Setup aplikasi selesai${RST}"
echo "  App  : $APP_PATH/backend"
echo "  Crypto: $APP_PATH/crypto-service"
echo "  Lanjut: scripts/04-setup-tls.sh"
echo "════════════════════════════════════════════════════════════"
