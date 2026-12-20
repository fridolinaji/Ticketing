#!/usr/bin/env bash
# =============================================================================
# 05-setup-webserver.sh — nginx/Apache + PHP-FPM + service systemd
# =============================================================================
# Jalankan sebagai root:
#   sudo bash scripts/05-setup-webserver.sh
#
# ⭐ YANG DISIAPKAN:
#   - nginx vhost (default) atau Apache vhost
#   - systemd unit: ticketing-wahana (queue worker)
#   - systemd unit: ticketing-crypto (crypto-service)
#   - cron harian: rotasi log
#
# ⭐ DEFAULT: nginx + PHP-FPM + systemd. Kalau klien pakai Apache, jalankan
#   dengan: WEBSERVER=apache bash scripts/05-setup-webserver.sh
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
TLS_DIR="${TLS_DIR:-/etc/ssl/ticketing}"
WEBSERVER="${WEBSERVER:-nginx}"
PHP_BIN="${PHP_BIN:-$(command -v php || echo /usr/bin/php)}"
SERVER_HOST="${SERVER_HOST:-$(ip -4 addr show scope global 2>/dev/null | grep -oE 'inet [0-9.]+' | awk '{print $2}' | head -1)}"
PHP_VER="$(php -r 'echo PHP_MAJOR_VERSION.".".PHP_MINOR_VERSION;' 2>/dev/null || echo '8.3')"

echo "════════════════════════════════════════════════════════════"
echo "  Setup Web Server — $WEBSERVER"
echo "════════════════════════════════════════════════════════════"

# ── 1. Web server vhost ────────────────────────────────────────────────────
head_ "1. Virtual Host ($WEBSERVER)"
if [ "$WEBSERVER" = "nginx" ]; then
  command -v nginx >/dev/null 2>&1 || die "nginx tidak terinstall — apt install nginx"
  VHOST_SRC="$DEPLOY_ROOT/tls/nginx/ticketing.conf"
  VHOST_DST="/etc/nginx/sites-available/ticketing"
  [ -f "$VHOST_SRC" ] || die "Template tidak ditemukan: $VHOST_SRC"

  # substitusi placeholder
  sed -e "s|__SERVER_HOST__|${SERVER_HOST}|g" \
      -e "s|__SERVER_NAME__|${SERVER_HOST}|g" \
      -e "s|__TLS_DIR__|${TLS_DIR}|g" \
      -e "s|__APP_PATH__|${APP_PATH}|g" \
      -e "s|__PHP_VER__|${PHP_VER}|g" \
      "$VHOST_SRC" > "$VHOST_DST"

  mkdir -p /etc/nginx/sites-enabled
  ln -sf "$VHOST_DST" /etc/nginx/sites-enabled/ticketing
  rm -f /etc/nginx/sites-enabled/default
  ok "vhost nginx: $VHOST_DST (enabled)"

  if nginx -t 2>&1 | sed 's/^/    /'; then
    systemctl reload nginx 2>/dev/null || systemctl restart nginx
    ok "nginx reload"
  else
    die "nginx -t gagal — perbaiki konfigurasi sebelum lanjut"
  fi
else
  command -v apache2 >/dev/null 2>&1 || die "apache2 tidak terinstall"
  VHOST_SRC="$DEPLOY_ROOT/tls/apache/ticketing.conf"
  VHOST_DST="/etc/apache2/sites-available/ticketing.conf"
  [ -f "$VHOST_SRC" ] || die "Template tidak ditemukan: $VHOST_SRC"

  sed -e "s|__SERVER_HOST__|${SERVER_HOST}|g" \
      -e "s|__SERVER_NAME__|${SERVER_HOST}|g" \
      -e "s|__TLS_DIR__|${TLS_DIR}|g" \
      -e "s|__APP_PATH__|${APP_PATH}|g" \
      "$VHOST_SRC" > "$VHOST_DST"

  a2enmod ssl rewrite headers 2>&1 | sed 's/^/    /' || true
  a2ensite ticketing 2>&1 | sed 's/^/    /' || true
  a2dissite 000-default 2>&1 | sed 's/^/    /' || true
  ok "vhost Apache: $VHOST_DST"
  if apache2ctl configtest 2>&1 | sed 's/^/    /'; then
    systemctl reload apache2 2>/dev/null || systemctl restart apache2
    ok "apache2 reload"
  else
    die "apache2ctl configtest gagal"
  fi
fi

# ── 2. systemd: queue worker ───────────────────────────────────────────────
head_ "2. systemd Service — Queue Worker"
cat > /etc/systemd/system/ticketing-wahana-worker.service <<EOF
[Unit]
Description=Ticketing Wahana — Queue Worker
After=network.target postgresql.service

[Service]
Type=simple
User=www-data
Group=www-data
WorkingDirectory=$APP_PATH/backend
ExecStart=$PHP_BIN artisan queue:work --sleep=3 --tries=3 --max-time=3600
Restart=always
RestartSec=10
StandardOutput=append:/var/log/ticketing-wahana-worker.log
StandardError=append:/var/log/ticketing-wahana-worker.log

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable ticketing-wahana-worker.service >/dev/null 2>&1
systemctl restart ticketing-wahana-worker.service 2>/dev/null || true
sleep 2
if systemctl is-active --quiet ticketing-wahana-worker.service; then
  ok "ticketing-wahana-worker: $(systemctl is-active ticketing-wahana-worker.service)"
else
  warn "ticketing-wahana-worker belum active — cek: journalctl -u ticketing-wahana-worker -n 30"
fi

# ── 3. systemd: crypto-service ─────────────────────────────────────────────
head_ "3. systemd Service — Crypto Service"
CRYPTO_KEY_FILE="${CRYPTO_KEY_FILE:-/etc/ticketing/crypto/keys.json}"
CRYPTO_PORT="${CRYPTO_PORT:-8090}"
mkdir -p "$(dirname "$CRYPTO_KEY_FILE")"
chmod 700 "$(dirname "$CRYPTO_KEY_FILE")"

if [ -f "$APP_PATH/crypto-service/public/index.php" ]; then
  cat > /etc/systemd/system/ticketing-crypto.service <<EOF
[Unit]
Description=Ticketing Wahana — Crypto Service (library surface)
After=network.target ticketing-wahana.service

[Service]
Type=simple
User=www-data
Group=www-data
WorkingDirectory=$APP_PATH/crypto-service
Environment=CRYPTO_KEY_FILE=$CRYPTO_KEY_FILE
Environment=CRYPTO_UPSTREAM_BASE_URL=http://127.0.0.1:8080
Environment=CRYPTO_UPSTREAM_TIMEOUT=20
Environment=CRYPTO_PORT=$CRYPTO_PORT
ExecStart=$PHP_BIN -S 127.0.0.1:$CRYPTO_PORT -t public public/index.php
Restart=always
RestartSec=10
StandardOutput=append:/var/log/ticketing-crypto.log
StandardError=append:/var/log/ticketing-crypto.log

[Install]
WantedBy=multi-user.target
EOF
  systemctl daemon-reload
  systemctl enable ticketing-crypto.service >/dev/null 2>&1
  systemctl restart ticketing-crypto.service 2>/dev/null || true
  sleep 2
  if systemctl is-active --quiet ticketing-crypto.service; then
    ok "ticketing-crypto: active (port $CRYPTO_PORT)"
  else
    warn "ticketing-crypto belum active — cek journalctl -u ticketing-crypto -n 30"
  fi
  warn "CRYPTO_KEY_FILE ($CRYPTO_KEY_FILE) belum dibuat — crypto-service butuh kunci master."
  warn "  Lihat crypto-service/README.md bagian 'Material Kunci'."
else
  warn "crypto-service tidak ada di $APP_PATH — dilewati"
fi

# ── 4. Cron rotasi log ─────────────────────────────────────────────────────
head_ "4. Cron Rotasi Log"
cat > /etc/cron.daily/ticketing-logrotate <<'EOF'
#!/bin/sh
# Rotasi log ticketing — mencegah log server penuh
for F in /var/log/ticketing-wahana-worker.log /var/log/ticketing-crypto.log \
         /var/www/ticketing-wahana/backend/storage/logs/*.log; do
  [ -f "$F" ] || continue
  tail -c 10485760 "$F" > "$F.tmp" && mv "$F.tmp" "$F"
done
EOF
chmod +x /etc/cron.daily/ticketing-logrotate
ok "cron rotasi log terpasang"

echo
echo "════════════════════════════════════════════════════════════"
echo "  ${GRN}✅ Setup web server selesai${RST}"
echo "  Lanjut: scripts/06-verify-deployment.sh"
echo "════════════════════════════════════════════════════════════"
